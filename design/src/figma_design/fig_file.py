"""Reads and writes a file of the Figma command "Save local copy": a zip with the canvas in the kiwi format."""

import io
import json
import struct
import zipfile
import zlib
from dataclasses import dataclass
from pathlib import Path

import zstandard

from figma_design.kiwi import Definition, Value, decode, encode, read_schema

CANVAS: str = "canvas.fig"
META: str = "meta.json"
HEADER: bytes = b"fig-kiwi"
ZSTD_MAGIC: bytes = b"\x28\xb5\x2f\xfd"


class FigFileError(Exception):
    """The file is not a Figma file that this tool can read."""


@dataclass
class FigFile:
    version: bytes
    schema_data: bytes
    schema: list[Definition]
    message: dict[str, Value]
    # The other members of the zip, e.g. the thumbnail and the images, by their names.
    others: dict[str, bytes]


def _unpack(chunk: bytes) -> bytes:
    if chunk[:4] == ZSTD_MAGIC:
        return zstandard.ZstdDecompressor().decompressobj().decompress(chunk)
    return zlib.decompress(chunk, -15)


def read_fig(path: Path) -> FigFile:
    """Reads the file. The schema of the canvas comes from the file itself."""
    try:
        archive: zipfile.ZipFile = zipfile.ZipFile(path)
    except (OSError, zipfile.BadZipFile) as error:
        raise FigFileError(f"{path} is not a Figma file (Save local copy): {error}") from error
    with archive:
        names: list[str] = archive.namelist()
        if CANVAS not in names:
            raise FigFileError(f"{path} has no {CANVAS}")
        data: bytes = archive.read(CANVAS)
        others: dict[str, bytes] = {name: archive.read(name) for name in names if name != CANVAS}
    if data[:8] != HEADER:
        raise FigFileError(f"{path}: the canvas does not start with {HEADER!r}")
    version: bytes = data[8:12]
    chunks: list[bytes] = []
    position: int = 12
    while position < len(data):
        (length,) = struct.unpack("<I", data[position:position + 4])
        chunks.append(_unpack(chunk=data[position + 4:position + 4 + length]))
        position += 4 + length
    if len(chunks) < 2:
        raise FigFileError(f"{path}: the canvas has no schema or no content")
    schema: list[Definition] = read_schema(data=chunks[0])
    message: dict[str, Value] = decode(definitions=schema, data=chunks[1], root="Message")
    return FigFile(version=version, schema_data=chunks[0], schema=schema, message=message, others=others)


def write_fig(path: Path, fig: FigFile, file_name: str) -> None:
    """Writes the file. `file_name` is the name that Figma shows after an import."""
    packer = zlib.compressobj(9, zlib.DEFLATED, -15)
    schema_chunk: bytes = packer.compress(fig.schema_data) + packer.flush()
    content_chunk: bytes = zstandard.ZstdCompressor(level=10).compress(
        encode(definitions=fig.schema, message=fig.message, root="Message"),
    )
    canvas: bytes = (
        HEADER + fig.version
        + struct.pack("<I", len(schema_chunk)) + schema_chunk
        + struct.pack("<I", len(content_chunk)) + content_chunk
    )
    others: dict[str, bytes] = dict(fig.others)
    if META in others:
        meta: object = json.loads(others[META])
        if isinstance(meta, dict):
            meta["file_name"] = file_name
            others[META] = json.dumps(meta).encode("utf-8")
    buffer: io.BytesIO = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_STORED) as archive:
        archive.writestr(CANVAS, canvas)
        for name, content in others.items():
            archive.writestr(name, content)
    path.write_bytes(buffer.getvalue())
