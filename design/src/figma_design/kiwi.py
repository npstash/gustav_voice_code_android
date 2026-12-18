"""Reads and writes the kiwi binary format of the Figma file. The schema comes with each file."""

import struct
from dataclasses import dataclass
from enum import Enum

# A decoded value: the kiwi types map to these Python types. A message and a struct are a dict.
Value = bool | int | float | str | bytes | list["Value"] | dict[str, "Value"]

BUILTIN_TYPES: list[str] = ["bool", "byte", "int", "uint", "float", "string", "int64", "uint64"]


class Kind(Enum):
    ENUM = 0
    STRUCT = 1
    MESSAGE = 2


@dataclass(frozen=True)
class Field:
    name: str
    # A negative number is a built-in type: BUILTIN_TYPES[~type_id]. Else the index of a definition.
    type_id: int
    is_array: bool
    value: int


@dataclass(frozen=True)
class Definition:
    name: str
    kind: Kind
    fields: list[Field]


class KiwiError(Exception):
    """The data does not follow the schema."""


class _Reader:
    def __init__(self, data: bytes) -> None:
        self.data: bytes = data
        self.position: int = 0

    def byte(self) -> int:
        if self.position >= len(self.data):
            raise KiwiError("the data ends too early")
        value: int = self.data[self.position]
        self.position += 1
        return value

    def var_uint(self) -> int:
        shift: int = 0
        value: int = 0
        while True:
            current: int = self.byte()
            value |= (current & 127) << shift
            shift += 7
            if not current & 128:
                return value

    def var_int(self) -> int:
        value: int = self.var_uint()
        return (value >> 1) ^ -(value & 1)

    def string(self) -> str:
        end: int = self.data.index(0, self.position)
        value: str = self.data[self.position:end].decode("utf-8")
        self.position = end + 1
        return value

    def float32(self) -> float:
        first: int = self.byte()
        if first == 0:
            return 0.0
        bits: int = first | self.byte() << 8 | self.byte() << 16 | self.byte() << 24
        bits = ((bits << 23) | (bits >> 9)) & 0xFFFFFFFF
        result: float = struct.unpack("<f", struct.pack("<I", bits))[0]
        return result

    def raw(self, count: int) -> bytes:
        value: bytes = self.data[self.position:self.position + count]
        self.position += count
        return value


class _Writer:
    def __init__(self) -> None:
        self.data: bytearray = bytearray()

    def var_uint(self, value: int) -> None:
        while True:
            current: int = value & 127
            value >>= 7
            if value:
                self.data.append(current | 128)
            else:
                self.data.append(current)
                return

    def var_int(self, value: int) -> None:
        self.var_uint(value=(value << 1) ^ -1 if value < 0 else value << 1)

    def float32(self, value: float) -> None:
        bits: int = struct.unpack("<I", struct.pack("<f", value))[0]
        bits = ((bits >> 23) | (bits << 9)) & 0xFFFFFFFF
        if bits & 255 == 0:
            self.data.append(0)
            return
        self.data += struct.pack("<I", bits)

    def string(self, value: str) -> None:
        self.data += value.encode("utf-8") + b"\0"


def read_schema(data: bytes) -> list[Definition]:
    """Decodes a binary kiwi schema."""
    reader: _Reader = _Reader(data=data)
    definitions: list[Definition] = []
    for _ in range(reader.var_uint()):
        name: str = reader.string()
        kind: Kind = Kind(reader.byte())
        fields: list[Field] = []
        for _ in range(reader.var_uint()):
            field_name: str = reader.string()
            type_id: int = reader.var_int()
            is_array: bool = bool(reader.byte())
            fields.append(Field(name=field_name, type_id=type_id, is_array=is_array, value=reader.var_uint()))
        definitions.append(Definition(name=name, kind=kind, fields=fields))
    return definitions


def _index(definitions: list[Definition], root: str) -> int:
    for position, definition in enumerate(definitions):
        if definition.name == root:
            return position
    raise KiwiError(f"the schema has no type {root}")


def decode(definitions: list[Definition], data: bytes, root: str) -> dict[str, Value]:
    """Decodes a message of the type `root`."""
    reader: _Reader = _Reader(data=data)

    def value(type_id: int, is_array: bool) -> Value:
        if is_array:
            count: int = reader.var_uint()
            if type_id == -2:
                return reader.raw(count=count)
            return [value(type_id=type_id, is_array=False) for _ in range(count)]
        if type_id < 0:
            builtin: str = BUILTIN_TYPES[~type_id]
            if builtin in ("bool",):
                return bool(reader.byte())
            if builtin == "byte":
                return reader.byte()
            if builtin in ("int", "int64"):
                return reader.var_int()
            if builtin in ("uint", "uint64"):
                return reader.var_uint()
            if builtin == "float":
                return reader.float32()
            return reader.string()
        return compound(index=type_id)

    def compound(index: int) -> Value:
        definition: Definition = definitions[index]
        if definition.kind == Kind.ENUM:
            number: int = reader.var_uint()
            for field in definition.fields:
                if field.value == number:
                    return field.name
            raise KiwiError(f"the enum {definition.name} has no value {number}")
        if definition.kind == Kind.STRUCT:
            return {field.name: value(type_id=field.type_id, is_array=field.is_array) for field in definition.fields}
        by_id: dict[int, Field] = {field.value: field for field in definition.fields}
        result: dict[str, Value] = {}
        while True:
            field_id: int = reader.var_uint()
            if field_id == 0:
                return result
            known: Field | None = by_id.get(field_id)
            if known is None:
                raise KiwiError(f"the message {definition.name} has no field {field_id}")
            result[known.name] = value(type_id=known.type_id, is_array=known.is_array)

    message: Value = compound(index=_index(definitions=definitions, root=root))
    if not isinstance(message, dict):
        raise KiwiError(f"the type {root} is not a message")
    return message


def encode(definitions: list[Definition], message: dict[str, Value], root: str) -> bytes:
    """Encodes a message of the type `root`."""
    writer: _Writer = _Writer()

    def value(type_id: int, is_array: bool, item: Value, path: str) -> None:
        if is_array:
            if type_id == -2:
                if not isinstance(item, bytes):
                    raise KiwiError(f"{path} is not bytes")
                writer.var_uint(value=len(item))
                writer.data += item
                return
            if not isinstance(item, list):
                raise KiwiError(f"{path} is not a list")
            writer.var_uint(value=len(item))
            for element in item:
                value(type_id=type_id, is_array=False, item=element, path=path)
            return
        if type_id < 0:
            builtin: str = BUILTIN_TYPES[~type_id]
            if builtin == "string":
                if not isinstance(item, str):
                    raise KiwiError(f"{path} is not a string")
                writer.string(value=item)
            elif builtin == "float":
                if not isinstance(item, (int, float)):
                    raise KiwiError(f"{path} is not a number")
                writer.float32(value=float(item))
            else:
                if not isinstance(item, (bool, int)):
                    raise KiwiError(f"{path} is not an integer")
                if builtin in ("bool", "byte"):
                    writer.data.append(int(item))
                elif builtin in ("int", "int64"):
                    writer.var_int(value=int(item))
                else:
                    writer.var_uint(value=int(item))
            return
        compound(index=type_id, item=item, path=path)

    def compound(index: int, item: Value, path: str) -> None:
        definition: Definition = definitions[index]
        if definition.kind == Kind.ENUM:
            for field in definition.fields:
                if field.name == item:
                    writer.var_uint(value=field.value)
                    return
            raise KiwiError(f"{path}: the enum {definition.name} has no value {item!r}")
        if not isinstance(item, dict):
            raise KiwiError(f"{path} is not an object")
        if definition.kind == Kind.STRUCT:
            for field in definition.fields:
                if field.name not in item:
                    raise KiwiError(f"{path} has no field {field.name}")
                value(type_id=field.type_id, is_array=field.is_array, item=item[field.name], path=f"{path}.{field.name}")
            return
        by_name: dict[str, Field] = {field.name: field for field in definition.fields}
        for name, element in item.items():
            field_of_name: Field | None = by_name.get(name)
            if field_of_name is None:
                raise KiwiError(f"{path}: the message {definition.name} has no field {name}")
            writer.var_uint(value=field_of_name.value)
            value(type_id=field_of_name.type_id, is_array=field_of_name.is_array, item=element, path=f"{path}.{name}")
        writer.var_uint(value=0)

    compound(index=_index(definitions=definitions, root=root), item=message, path=root)
    return bytes(writer.data)
