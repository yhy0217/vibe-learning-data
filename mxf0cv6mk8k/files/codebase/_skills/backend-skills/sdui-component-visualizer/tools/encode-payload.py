#!/usr/bin/env -S uv run --quiet --script
# /// script
# requires-python = ">=3.10"
# dependencies = ["grpcio-tools==1.85.0", "protobuf==7.36.2"]
# ///
import base64
import difflib
import gzip
import json
import math
import re
import sys
import tempfile
from collections.abc import Callable
from decimal import Decimal
from importlib import resources
from pathlib import Path
from typing import Any

from google.protobuf import (
    descriptor_pb2,
    descriptor_pool,
    json_format,
    message_factory,
)
from google.protobuf.descriptor import Descriptor, FieldDescriptor
from google.protobuf.message import Message
from grpc_tools import protoc

USAGE = """Usage: encode-payload.py <payload.json>

Normalizes a ViewLayout JSON file against the backend layout protos and prints
base64url(gzip(minified canonical JSON)) for faire-sdui:// payload_gzip.

Output matches what the backend sends clients: snake_case keys, no nulls, every
repeated field present ([] when empty), enums as names, integers as numbers.

Fixes: a single {"view_layout": ...} wrapper is unwrapped; every field key is
rewritten to its snake_case proto name (lowerCamel or other casing accepted);
fields set to null are dropped; missing repeated and map fields are added as
[] and {}; enum numbers become names; numbers written as strings become numbers.
Rejects, with the field path: unknown fields, type mismatches (for example a
string where a message is expected), null list elements or map values, two arms
of one oneof, invalid enum names or numbers, non-integer values on integer
fields, a missing ViewLayout.logging_data. Exit 1 prints nothing on stdout."""

REPO_ROOT = Path(__file__).resolve().parents[4]
ENTRY_PROTO = "indigofair/sdui/core/server_driven_layout_view.proto"
VIEW_LAYOUT = "indigofair.data.ViewLayout"
MAX_LISTED_FIELDS = 12
MAX_INTEGER_DIGITS = 20
INTEGER_TYPES = {
    FieldDescriptor.CPPTYPE_INT32,
    FieldDescriptor.CPPTYPE_INT64,
    FieldDescriptor.CPPTYPE_UINT32,
    FieldDescriptor.CPPTYPE_UINT64,
}
FLOAT_TYPES = {FieldDescriptor.CPPTYPE_FLOAT, FieldDescriptor.CPPTYPE_DOUBLE}
NUMBER = re.compile(r"[+-]?(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?")

KeyName = Callable[[FieldDescriptor], str]


class PayloadError(Exception):
    pass


def compile_view_layout() -> type[Message]:
    roots = sorted(REPO_ROOT.glob("protos/**/src/main/proto"))
    if not roots:
        raise PayloadError(f"no protos/**/src/main/proto directories under {REPO_ROOT}")
    well_known = resources.files("grpc_tools") / "_proto"
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp) / "view_layout.pb"
        args = ["protoc", *(f"-I{root}" for root in roots), f"-I{well_known}"]
        args += ["--include_imports", f"--descriptor_set_out={out}", ENTRY_PROTO]
        if protoc.main(args) != 0:
            raise PayloadError(f"protoc could not compile {ENTRY_PROTO}")
        descriptor_set = descriptor_pb2.FileDescriptorSet.FromString(out.read_bytes())
    pool = descriptor_pool.DescriptorPool()
    for file_proto in descriptor_set.file:
        pool.Add(file_proto)
    return message_factory.GetMessageClass(pool.FindMessageTypeByName(VIEW_LAYOUT))


def snake_name(field: FieldDescriptor) -> str:
    return re.sub(r"(?<!^)([A-Z])", r"_\1", field.name).lower()


def json_name(field: FieldDescriptor) -> str:
    return field.json_name


def folded(key: str) -> str:
    return key.replace("_", "").lower()


def json_type(value: Any) -> str:
    if isinstance(value, bool):
        return "boolean"
    if isinstance(value, (int, float)):
        return "number"
    if isinstance(value, str):
        return f"string {json.dumps(value[:40])}"
    if isinstance(value, list):
        return "array"
    return "object"


def unwrap(payload: Any) -> Any:
    if isinstance(payload, dict) and len(payload) == 1:
        ((key, inner),) = payload.items()
        if folded(key) == "viewlayout" and isinstance(inner, dict):
            print(f"fixed: unwrapped {key!r}", file=sys.stderr)
            return inner
    return payload


def is_map(field: FieldDescriptor) -> bool:
    return field.message_type is not None and field.message_type.GetOptions().map_entry


class Normalizer:
    def __init__(self, key_name: KeyName) -> None:
        self.key_name = key_name
        self.dropped_nulls = 0
        self.filled_lists = 0
        self.converted_values = 0

    def report(self) -> None:
        for count, fix in (
            (self.dropped_nulls, "dropped null field(s)"),
            (self.filled_lists, "added missing repeated/map field(s) as []/{}"),
            (self.converted_values, "converted number/enum value(s) to proto JSON"),
        ):
            if count:
                print(f"fixed: {fix}: {count}", file=sys.stderr)

    def message(self, message: Descriptor, value: Any, path: str) -> Any:
        if message.full_name.startswith("google.protobuf."):
            return value
        if not isinstance(value, dict):
            raise PayloadError(
                f"{path}: expected object ({message.name}), got {json_type(value)}"
            )
        fields: dict[str, list[FieldDescriptor]] = {}
        for field in message.fields:
            fields.setdefault(folded(field.name), []).append(field)
        normalized: dict[str, Any] = {}
        for key, child in value.items():
            child_path = f"{path}.{key}"
            matches = fields.get(folded(key), [])
            if len(matches) != 1:
                raise PayloadError(
                    f"{child_path}: {message.name} has no field {key!r} "
                    f"(fields: {listed_fields(message, key)})"
                )
            if child is None:
                self.dropped_nulls += 1
                continue
            field = matches[0]
            if self.key_name(field) in normalized:
                raise PayloadError(
                    f"{child_path}: {snake_name(field)} is set more than once"
                )
            normalized[self.key_name(field)] = self.field(field, child, child_path)
        for field in message.fields:
            if field.is_repeated and self.key_name(field) not in normalized:
                self.filled_lists += 1
                normalized[self.key_name(field)] = {} if is_map(field) else []
        return normalized

    def field(self, field: FieldDescriptor, value: Any, path: str) -> Any:
        if is_map(field):
            if not isinstance(value, dict):
                raise PayloadError(
                    f"{path}: expected object (map), got {json_type(value)}"
                )
            value_field = field.message_type.fields_by_name["value"]
            return {
                key: self.single(value_field, item, f"{path}[{key!r}]")
                for key, item in value.items()
            }
        if field.is_repeated:
            if not isinstance(value, list):
                raise PayloadError(f"{path}: expected array, got {json_type(value)}")
            return [
                self.single(field, item, f"{path}[{index}]")
                for index, item in enumerate(value)
            ]
        return self.single(field, value, path)

    def single(self, field: FieldDescriptor, value: Any, path: str) -> Any:
        if value is None:
            raise PayloadError(f"{path}: null is not allowed here")
        if field.message_type is not None:
            return self.message(field.message_type, value, path)
        converted = self.scalar(field, value, path)
        if converted is not value:
            self.converted_values += 1
        return converted

    def scalar(self, field: FieldDescriptor, value: Any, path: str) -> Any:
        is_enum = field.cpp_type == FieldDescriptor.CPPTYPE_ENUM
        if not is_enum and field.cpp_type not in INTEGER_TYPES | FLOAT_TYPES:
            return value
        if isinstance(value, bool) or not isinstance(value, (int, float, str)):
            expected = f"{field.enum_type.name} name" if is_enum else "number"
            raise PayloadError(f"{path}: expected {expected}, got {json_type(value)}")
        if isinstance(value, float) and not math.isfinite(value):
            raise PayloadError(f"{path}: {value!r} is not a JSON number")
        if field.cpp_type in FLOAT_TYPES and isinstance(value, int):
            if abs(value) > sys.float_info.max:
                raise PayloadError(f"{path}: integer is too large for a float field")
        if is_enum:
            if isinstance(value, str) and not NUMBER.fullmatch(value):
                return value
            number = integer(value, path)
            enum_value = field.enum_type.values_by_number.get(number)
            if enum_value is None:
                raise PayloadError(
                    f"{path}: {value!r} is not a {field.enum_type.name} number"
                )
            return enum_value.name
        if field.cpp_type in INTEGER_TYPES:
            return integer(value, path)
        if isinstance(value, str):
            if not NUMBER.fullmatch(value) or not math.isfinite(float(value)):
                raise PayloadError(f"{path}: {value!r} is not a JSON number")
            return float(value)
        return value


def integer(value: int | float | str, path: str) -> int:
    if isinstance(value, int):
        return value
    if isinstance(value, str) and not NUMBER.fullmatch(value):
        raise PayloadError(f"{path}: {value!r} is not an integer")
    number = Decimal(value)
    if number.adjusted() > MAX_INTEGER_DIGITS or number != number.to_integral_value():
        raise PayloadError(f"{path}: {value!r} is not an integer")
    return int(number)


def listed_fields(message: Descriptor, key: str) -> str:
    names = sorted(snake_name(field) for field in message.fields)
    wanted = re.sub(r"(?<!^)([A-Z])", r"_\1", key).lower()
    close = difflib.get_close_matches(wanted, names, n=MAX_LISTED_FIELDS, cutoff=0.6)
    ordered = close + [name for name in names if name not in close]
    hidden = len(ordered) - MAX_LISTED_FIELDS
    listed = ", ".join(ordered[:MAX_LISTED_FIELDS])
    return f"{listed}, … {hidden} more" if hidden > 0 else listed


def canonicalize(payload: Any, view_layout: type[Message]) -> Any:
    payload = unwrap(payload)
    normalizer = Normalizer(snake_name)
    canonical = normalizer.message(view_layout.DESCRIPTOR, payload, "ViewLayout")
    normalizer.report()
    if "logging_data" not in canonical:
        raise PayloadError(
            "ViewLayout.logging_data: missing; mobile clients render nothing without it"
        )
    proto_json = Normalizer(json_name).message(
        view_layout.DESCRIPTOR, canonical, "ViewLayout"
    )
    try:
        json_format.ParseDict(proto_json, view_layout())
    except json_format.ParseError as error:
        detail = str(error).split("\n")[0].rstrip(".")
        raise PayloadError(
            re.sub(r"(Failed to parse \w+ field: )+", "", detail)
        ) from error
    return canonical


def encode(canonical: Any) -> str:
    try:
        minified = json.dumps(canonical, separators=(",", ":"), allow_nan=False)
    except ValueError as error:
        raise PayloadError(str(error)) from error
    encoded = (
        base64.urlsafe_b64encode(
            gzip.compress(minified.encode("utf-8"), compresslevel=9, mtime=0)
        )
        .rstrip(b"=")
        .decode("ascii")
    )
    padding = "=" * (-len(encoded) % 4)
    if (
        json.loads(gzip.decompress(base64.urlsafe_b64decode(encoded + padding)))
        != canonical
    ):
        raise PayloadError("roundtrip produced different JSON")
    return encoded


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print(USAGE, file=sys.stderr)
        return 1
    payload_path = Path(argv[1])
    try:
        payload = json.loads(payload_path.read_text())
        encoded = encode(canonicalize(payload, compile_view_layout()))
    except (OSError, json.JSONDecodeError, PayloadError) as error:
        print(
            f"Error: {payload_path} is not a valid ViewLayout: {error}", file=sys.stderr
        )
        return 1
    print(encoded, end="")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
