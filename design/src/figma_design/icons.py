"""The icons of the design file: the path of each icon, and its form as a vector network of Figma.

The paths are from the Material icons (Apache 2.0), in a square of VIEWPORT units.
"""

import math
import re
import struct
from dataclasses import dataclass

VIEWPORT: float = 24.0
NON_ZERO: int = 1

ICONS: dict[str, str] = {
    "mic": "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z"
           "M17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z",
    "voice": "M3,9v6h4l5,5L12,4L7,9L3,9zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02z"
             "M14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z",
    "plug": "M16.01,7L16,3h-2v4h-4V3H8v4h-0.01C7,6.99 6,7.99 6,8.99v5.49L9.5,18v3h5v-3l3.5,-3.51v-5.5c0,-1 -1,-2 -1.99,-1.99z",
    "bluetooth": "M17.71,7.71L12,2h-1v7.59L6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 11,14.41V22h1l5.71,-5.71 -4.3,-4.29 4.3,-4.29z"
                 "M13,5.83l1.88,1.88L13,9.59V5.83zM14.88,16.29L13,18.17v-3.76l1.88,1.88z",
    "exclamation": "M10,3h4v12h-4zM14,19c0,1.1 -0.9,2 -2,2s-2,-0.9 -2,-2 0.9,-2 2,-2 2,0.9 2,2z",
    "chats": "M21,6h-2v9H6v2c0,0.55 0.45,1 1,1h11l4,4V7c0,-0.55 -0.45,-1 -1,-1zM17,12V3c0,-0.55 -0.45,-1 -1,-1H3c-0.55,0 -1,0.45 -1,1"
             "v14l4,-4h10c0.55,0 1,-0.45 1,-1z",
    "menu": "M3,18h18v-2L3,16v2zM3,13h18v-2L3,11v2zM3,6v2h18L21,6L3,6z",
    "close": "M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z",
    "send": "M2.01,21L23,12 2.01,3 2,10l15,2 -15,2z",
    "copy": "M16,1L4,1c-1.1,0 -2,0.9 -2,2v14h2L4,3h12L16,1zM19,5L8,5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h11c1.1,0 2,-0.9 2,-2L21,7"
            "c0,-1.1 -0.9,-2 -2,-2zM19,21L8,21L8,7h11v14z",
    "replay": "M12,5V1L7,6l5,5V7c3.31,0 6,2.69 6,6s-2.69,6 -6,6 -6,-2.69 -6,-6H4c0,4.42 3.58,8 8,8s8,-3.58 8,-8 -3.58,-8 -8,-8z",
    "list": "M3,13h2v-2L3,11v2zM3,17h2v-2L3,15v2zM3,9h2L5,7L3,7v2zM7,13h14v-2L7,11v2zM7,17h14v-2L7,15v2zM7,7v2h14L21,7L7,7z",
    "person": "M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z",
    "exit": "M10.09,15.59L11.5,17l5,-5 -5,-5 -1.41,1.41L12.67,11H3v2h9.67l-2.58,2.59zM19,3H5c-1.11,0 -2,0.9 -2,2v4h2V5h14v14H5v-4H3v4"
            "c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2z",
    "settings": "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61"
                "l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81"
                "c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33"
                "c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12"
                "s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96"
                "c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54"
                "c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61"
                "L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z",
}

Point = tuple[float, float]


@dataclass(frozen=True)
class Segment:
    """A cubic curve from `start` to `end`. A line has its control points at its ends."""

    start: Point
    first: Point
    second: Point
    end: Point


@dataclass(frozen=True)
class VectorNetwork:
    """The blob of a vector layer, and the place and the size of its form in the square of the icon."""

    blob: bytes
    offset: Point
    size: Point


_NUMBER_COUNT: dict[str, int] = {"M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "S": 4, "Z": 0}


def loops_of(path: str) -> list[list[Segment]]:
    """The closed loops of an SVG path. It can have the commands of `_NUMBER_COUNT`, not an arc or a quadratic curve."""
    unknown: set[str] = set(re.findall(r"[A-Za-z]", path)) - set("MLHVCSZmlhvcsz")
    if unknown:
        raise ValueError(f"the path has the unknown command(s) {', '.join(sorted(unknown))}")
    loops: list[list[Segment]] = []
    current: list[Segment] = []
    point: Point = (0.0, 0.0)
    first: Point = point
    previous: str = ""
    for letter, text in re.findall(r"([MLHVCSZmlhvcsz])([^MLHVCSZmlhvcsz]*)", path):
        numbers: list[float] = [float(number) for number in re.findall(r"-?\d*\.?\d+", text)]
        command: str = letter.upper()
        count: int = _NUMBER_COUNT[command]
        if command == "Z":
            if point != first:
                current.append(Segment(start=point, first=point, second=first, end=first))
            loops.append(current)
            current = []
            point = first
            continue
        for index in range(0, len(numbers), count):
            values: list[float] = numbers[index:index + count]
            base: Point = point if letter.islower() else (0.0, 0.0)
            if command == "H":
                target: Point = (base[0] + values[0], point[1])
            elif command == "V":
                target = (point[0], base[1] + values[0])
            else:
                target = (base[0] + values[-2], base[1] + values[-1])
            if command == "M" and index == 0:
                point = target
                first = target
                continue
            before: Point = point
            after: Point = target
            if command == "C":
                before = (base[0] + values[0], base[1] + values[1])
                after = (base[0] + values[2], base[1] + values[3])
            elif command == "S":
                last: Point = current[-1].second if current and previous in ("C", "S") else point
                before = (2 * point[0] - last[0], 2 * point[1] - last[1])
                after = (base[0] + values[0], base[1] + values[1])
            current.append(Segment(start=point, first=before, second=after, end=target))
            previous = command
            # A rounding error of the relative steps must not open the loop.
            point = first if math.dist(target, first) < 0.02 and len(current) > 1 else target
            if point != target:
                current[-1] = Segment(start=current[-1].start, first=before, second=after, end=point)
    return loops


def _bounds(loops: list[list[Segment]]) -> tuple[Point, Point]:
    points: list[Point] = []
    for segment in (segment for loop in loops for segment in loop):
        for step in range(17):
            t: float = step / 16
            weights: tuple[float, float, float, float] = ((1 - t) ** 3, 3 * t * (1 - t) ** 2, 3 * t * t * (1 - t), t ** 3)
            corners: tuple[Point, Point, Point, Point] = (segment.start, segment.first, segment.second, segment.end)
            points.append((sum(w * c[0] for w, c in zip(weights, corners)), sum(w * c[1] for w, c in zip(weights, corners))))
    low: Point = (min(x for x, _ in points), min(y for _, y in points))
    high: Point = (max(x for x, _ in points), max(y for _, y in points))
    return low, high


def vector_network(name: str) -> VectorNetwork:
    """The blob has the vertices, the segments with their tangents, and one region with each loop of the path."""
    loops: list[list[Segment]] = loops_of(path=ICONS[name])
    (left, top), (right, bottom) = _bounds(loops=loops)
    vertices: bytes = b""
    segments: bytes = b""
    region: bytes = struct.pack("<II", NON_ZERO, len(loops))
    count: int = 0
    for loop in loops:
        for index, segment in enumerate(loop):
            vertices += struct.pack("<Iff", 0, segment.start[0] - left, segment.start[1] - top)
            segments += struct.pack(
                "<IIffIff", 0, count + index, segment.first[0] - segment.start[0], segment.first[1] - segment.start[1],
                count + (index + 1) % len(loop), segment.second[0] - segment.end[0], segment.second[1] - segment.end[1],
            )
        region += struct.pack(f"<I{len(loop)}I", len(loop), *range(count, count + len(loop)))
        count += len(loop)
    header: bytes = struct.pack("<III", count, count, 1)
    return VectorNetwork(blob=header + vertices + segments + region, offset=(left, top), size=(right - left, bottom - top))
