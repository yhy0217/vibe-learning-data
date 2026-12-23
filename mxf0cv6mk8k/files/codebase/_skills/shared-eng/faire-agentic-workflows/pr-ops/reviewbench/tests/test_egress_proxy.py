import ssl
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from egress_proxy import server_name  # noqa: E402


def _client_hello(host: str | None) -> bytes:
    """Return the handshake message of a real ClientHello, without the record header."""
    incoming, outgoing = ssl.MemoryBIO(), ssl.MemoryBIO()
    context = ssl.create_default_context()
    context.check_hostname = host is not None
    tls = context.wrap_bio(incoming, outgoing, server_hostname=host)
    try:
        tls.do_handshake()
    except ssl.SSLWantReadError:
        pass
    record = outgoing.read()
    assert record[0] == 0x16
    return record[5 : 5 + struct.unpack_from("!H", record, 3)[0]]


def test_server_name_reads_sni() -> None:
    assert server_name(_client_hello("api2.cursor.sh")) == "api2.cursor.sh"


def test_server_name_is_empty_without_sni() -> None:
    assert server_name(_client_hello(None)) == ""


def test_server_name_is_empty_for_truncated_hello() -> None:
    assert server_name(_client_hello("api2.cursor.sh")[:50]) == ""
