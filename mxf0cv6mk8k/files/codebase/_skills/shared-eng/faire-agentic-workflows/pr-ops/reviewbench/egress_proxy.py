#!/usr/bin/env python3
"""
egress_proxy.py — HTTPS forward proxy that allows only the listed hosts.

ReviewBench lets a reviewer reach only its model API. The pull requests and
their review comments are public, so a reviewer with open network access can
read the answers. run.sh starts this proxy as the only way out of an internal
Docker network, like the benchmark's own forward proxy.

It has two entrances:
- An HTTP CONNECT proxy, for clients that read HTTPS_PROXY.
- A TLS pass-through on port 443, for clients that ignore HTTPS_PROXY (Node's
  HTTP/2 client, which the Cursor SDK bridge uses). The reviewer resolves the
  allowed hosts to this proxy, and the proxy connects to the host named in the
  TLS ClientHello (SNI). TLS stays end to end.

Environment:
    RB_EGRESS_ALLOW  Comma-separated hosts that the reviewer may reach on port 443.
    RB_EGRESS_PORT   Port of the CONNECT proxy. Default: 3128.

Logs one JSON line per request to stdout: {"host", "port", "allowed", "via"}.
"""

from __future__ import annotations

import asyncio
import json
import os
import struct

_ALLOWED = {
    h.strip().lower()
    for h in os.environ.get("RB_EGRESS_ALLOW", "").split(",")
    if h.strip()
}


async def _pipe(reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> None:
    try:
        while data := await reader.read(65536):
            writer.write(data)
            await writer.drain()
    except (OSError, asyncio.IncompleteReadError):
        pass
    finally:
        writer.close()


def _log(host: str, port: str, allowed: bool, via: str) -> None:
    print(
        json.dumps({"host": host, "port": port, "allowed": allowed, "via": via}),
        flush=True,
    )


async def _handle_connect(
    reader: asyncio.StreamReader, writer: asyncio.StreamWriter
) -> None:
    request = await reader.readline()
    while (await reader.readline()).strip():
        pass
    method, _, rest = request.decode("latin-1").partition(" ")
    host, _, port = rest.partition(" ")[0].rpartition(":")
    allowed = method == "CONNECT" and port == "443" and host.lower() in _ALLOWED
    _log(host or rest.strip(), port, allowed, "connect")
    if not allowed:
        writer.write(b"HTTP/1.1 403 Forbidden\r\n\r\n")
        writer.close()
        return
    try:
        up_reader, up_writer = await asyncio.open_connection(host, 443)
    except OSError:
        writer.write(b"HTTP/1.1 502 Bad Gateway\r\n\r\n")
        writer.close()
        return
    writer.write(b"HTTP/1.1 200 Connection Established\r\n\r\n")
    await writer.drain()
    await asyncio.gather(_pipe(reader, up_writer), _pipe(up_reader, writer))


def server_name(client_hello: bytes) -> str:
    """Return the SNI host name of a TLS ClientHello handshake message, or ""."""
    try:
        # type(1) length(3) version(2) random(32)
        i = 38
        i += 1 + client_hello[i]  # session id
        i += 2 + struct.unpack_from("!H", client_hello, i)[0]  # cipher suites
        i += 1 + client_hello[i]  # compression methods
        end = i + 2 + struct.unpack_from("!H", client_hello, i)[0]
        i += 2
        while i + 4 <= end:
            ext_type, ext_len = struct.unpack_from("!HH", client_hello, i)
            i += 4
            if ext_type == 0:  # server_name: list length(2) type(1) length(2) name
                name_len = struct.unpack_from("!H", client_hello, i + 3)[0]
                return client_hello[i + 5 : i + 5 + name_len].decode("ascii")
            i += ext_len
    except (IndexError, struct.error, UnicodeDecodeError):
        pass
    return ""


async def _handle_tls(
    reader: asyncio.StreamReader, writer: asyncio.StreamWriter
) -> None:
    try:
        header = await reader.readexactly(5)
        record = await reader.readexactly(struct.unpack_from("!H", header, 3)[0])
    except asyncio.IncompleteReadError:
        writer.close()
        return
    host = server_name(record) if header[0] == 0x16 else ""
    allowed = host.lower() in _ALLOWED
    _log(host, "443", allowed, "tls")
    if not allowed:
        writer.close()
        return
    try:
        up_reader, up_writer = await asyncio.open_connection(host, 443)
    except OSError:
        writer.close()
        return
    up_writer.write(header + record)
    await asyncio.gather(_pipe(reader, up_writer), _pipe(up_reader, writer))


async def main() -> None:
    port = int(os.environ.get("RB_EGRESS_PORT", "3128"))
    connect = await asyncio.start_server(_handle_connect, "0.0.0.0", port)  # nosec B104
    tls = await asyncio.start_server(_handle_tls, "0.0.0.0", 443)  # nosec B104
    async with connect, tls:
        await asyncio.gather(connect.serve_forever(), tls.serve_forever())


if __name__ == "__main__":
    asyncio.run(main())
