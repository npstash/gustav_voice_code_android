"""Measures the audio round trip of the app.

The program joins the room of a test user as a second participant. It plays short clicks into the room.
The app plays them on its audio device, and its microphone sends them back. The program finds each
click in the audio of the app and prints the time between the two.

Use: `run.sh roundtrip --vault NAME --system NAME ROOM URL [--clicks N] [--verbose]`. ROOM is the room of the
test user, URL is the `wss://` address of the LiveKit server. The system of the vault holds the key and the secret
of the LiveKit server as `api_key` and `api_secret`. The app must be connected, with the microphone on.
"""

import argparse
import asyncio
import datetime
import statistics
import time
from dataclasses import dataclass

import numpy as np
import numpy.typing as npt
from livekit import api, rtc
from maya_creds import CredentialStoreFactory

RATE: int = 48000
FRAME: int = RATE // 100
IDENTITY: str = "roundtrip.probe"
MICROPHONE_TRACK: str = "microphone"
CLICK_HZ: int = 1500
CLICK_FRAMES: int = 6
CLICK_LEVEL: int = 26000
TRACK_WAIT_S: float = 15.0
START_SILENCE_FRAMES: int = 200
GAP_FRAMES: int = 220
GAP_SPREAD_FRAMES: int = 60
SEARCH_START_S: float = 0.03
SEARCH_END_S: float = 1.8
NOISE_TIME_S: float = 0.6
NOISE_FACTOR: int = 3
LEVEL_MIN: int = 250
VERBOSE_LEVEL: int = 120

Samples = npt.NDArray[np.int16]


@dataclass(frozen=True)
class Arguments:
    vault: str
    system: str
    room: str
    url: str
    clicks: int
    verbose: bool


@dataclass(frozen=True)
class Heard:
    """The largest level of one audio frame of the app, and the time at which it came."""

    at: float
    level: int


def parse_arguments() -> Arguments:
    parser = argparse.ArgumentParser(description="Measures the audio round trip of the app.")
    parser.add_argument("--vault", type=str, required=True, help="the name of the vault")
    parser.add_argument("--system", type=str, required=True, help="the exact name of the system of the LiveKit server")
    parser.add_argument("room", type=str, help="the room of the test user")
    parser.add_argument("url", type=str, help="the wss:// address of the LiveKit server")
    parser.add_argument("--clicks", type=int, default=20, help="the number of clicks")
    parser.add_argument("--verbose", action="store_true", help="print the levels after each click")
    values = parser.parse_args()
    return Arguments(
        vault=str(values.vault),
        system=str(values.system),
        room=str(values.room),
        url=str(values.url),
        clicks=int(values.clicks),
        verbose=bool(values.verbose),
    )


def make_token(vault: str, system: str, room: str) -> str:
    store = CredentialStoreFactory.default()
    with store.preload() as preload:
        preload.read(vault=vault, system=system, key="api_key")
        preload.read(vault=vault, system=system, key="api_secret")
    grants = api.VideoGrants(room_join=True, room=room, can_publish=True, can_subscribe=True, can_publish_data=False)
    token = api.AccessToken(
        api_key=store.get_secret(vault=vault, system=system, key="api_key"),
        api_secret=store.get_secret(vault=vault, system=system, key="api_secret"),
    )
    return (
        token.with_identity(identity=IDENTITY)
        .with_ttl(ttl=datetime.timedelta(minutes=5))
        .with_grants(grants=grants)
        .to_jwt()
    )


def make_click() -> Samples:
    times = np.arange(FRAME * CLICK_FRAMES) / RATE
    wave = np.sin(2 * np.pi * CLICK_HZ * times) * np.hanning(len(times)) * CLICK_LEVEL
    return wave.astype(np.int16)


async def read_levels(track: rtc.Track, heard: list[Heard]) -> None:
    async for event in rtc.AudioStream(track=track, sample_rate=RATE, num_channels=1):
        samples = np.frombuffer(event.frame.data, dtype=np.int16).astype(np.int32)
        heard.append(Heard(at=time.monotonic(), level=int(np.abs(samples).max())))


async def feed(source: rtc.AudioSource, samples: Samples) -> None:
    frame = rtc.AudioFrame(data=samples.tobytes(), sample_rate=RATE, num_channels=1, samples_per_channel=len(samples))
    await source.capture_frame(frame=frame)


async def play_clicks(source: rtc.AudioSource, clicks: int) -> list[float]:
    """Plays the clicks with silence between them. Gives the time at which each click leaves the queue."""
    click = make_click()
    silence: Samples = np.zeros(FRAME, dtype=np.int16)
    sent: list[float] = []
    for _ in range(START_SILENCE_FRAMES):
        await feed(source=source, samples=silence)
    for number in range(clicks):
        await asyncio.sleep(0)
        sent.append(time.monotonic() + source.queued_duration)
        for start in range(0, len(click), FRAME):
            await feed(source=source, samples=click[start : start + FRAME])
        for _ in range(GAP_FRAMES + (number * 37) % GAP_SPREAD_FRAMES):
            await feed(source=source, samples=silence)
    return sent


def find_return(heard: list[Heard], sent_at: float) -> float | None:
    """Gives the time in ms from the click to its first frame above the noise, or None without a return."""
    noise = [item.level for item in heard if sent_at - NOISE_TIME_S < item.at < sent_at + SEARCH_START_S]
    limit = max((max(noise) if noise else 0) * NOISE_FACTOR, LEVEL_MIN)
    for item in heard:
        if sent_at + SEARCH_START_S < item.at < sent_at + SEARCH_END_S and item.level > limit:
            return (item.at - sent_at) * 1000
    return None


def print_levels(heard: list[Heard], sent: list[float]) -> None:
    for number, sent_at in enumerate(sent):
        levels = [
            (round((item.at - sent_at) * 1000), item.level)
            for item in heard
            if -0.1 < item.at - sent_at < 2.2 and item.level > VERBOSE_LEVEL
        ]
        print(number, levels[:14])
    gaps = sorted(later.at - earlier.at for earlier, later in zip(heard, heard[1:]))
    print("frames", len(heard), "largest gaps ms", [round(gap * 1000) for gap in gaps[-5:]])


def print_result(heard: list[Heard], sent: list[float]) -> None:
    found = sorted(time_ms for time_ms in (find_return(heard=heard, sent_at=at) for at in sent) if time_ms is not None)
    levels = [item.level for item in heard]
    print(
        "clicks", len(sent), "found", len(found),
        "floor", statistics.median(levels) if levels else None,
        "max", max(levels) if levels else None,
    )
    if found:
        print(f"round trip ms: median {statistics.median(found):.0f}  min {found[0]:.0f}  max {found[-1]:.0f}")
        print([round(time_ms) for time_ms in found])


async def measure(arguments: Arguments) -> None:
    room = rtc.Room()
    heard: list[Heard] = []
    readers: list[asyncio.Task[None]] = []
    subscribed = asyncio.Event()

    def on_track(track: rtc.Track, publication: rtc.RemoteTrackPublication, participant: rtc.RemoteParticipant) -> None:
        if publication.name == MICROPHONE_TRACK:
            subscribed.set()
            readers.append(asyncio.create_task(read_levels(track=track, heard=heard)))

    room.on("track_subscribed", on_track)
    token = make_token(vault=arguments.vault, system=arguments.system, room=arguments.room)
    await room.connect(url=arguments.url, token=token)
    try:
        source = rtc.AudioSource(sample_rate=RATE, num_channels=1, queue_size_ms=100)
        track = rtc.LocalAudioTrack.create_audio_track(name="probe", source=source)
        options = rtc.TrackPublishOptions(source=rtc.TrackSource.SOURCE_MICROPHONE, dtx=False)
        await room.local_participant.publish_track(track=track, options=options)
        await asyncio.wait_for(subscribed.wait(), timeout=TRACK_WAIT_S)
        sent = await play_clicks(source=source, clicks=arguments.clicks)
        if arguments.verbose:
            print_levels(heard=heard, sent=sent)
        print_result(heard=heard, sent=sent)
    finally:
        for reader in readers:
            reader.cancel()
        await room.disconnect()


if __name__ == "__main__":
    asyncio.run(measure(arguments=parse_arguments()))
