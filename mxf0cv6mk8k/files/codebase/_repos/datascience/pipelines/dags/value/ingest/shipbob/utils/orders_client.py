"""Hardened Shipbob HTTP session for shipbob_ingest_orders.

ShipBobClient paginates GET /order through a bare `session.get` with no timeout and
no 429 handling, so a rate-limited or hung response loses the whole brand's fetch.
The hardening lives here rather than in the client because `ShipBobClient` is shared
with the other value Shipbob pipelines, and this changes the behaviour of a request
path only this pipeline needs changed.

It is applied to the client's `requests.Session` rather than by overriding the
pagination method, so none of the paging logic is duplicated: mounting a retry adapter
and defaulting the timeout covers every request this client instance makes, and only
this instance.
"""

import logging

import requests
from dags.value.ingest.shipbob.utils.shipbob_client import (
    ShipBobClient,
    extract_faire_channel_ids,
)
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

logger = logging.getLogger(__name__)

# (connect, read). GET /order responses are slow enough that a read timeout sized for
# a normal REST API would fail requests that are merely slow rather than hung, and the
# task has no partial progress to resume from. Sized to catch a dead connection only.
ORDERS_REQUEST_TIMEOUT_SEC = (30, 900)

ORDERS_RETRY_TOTAL = 3
# urllib3 sleeps backoff_factor * 2 ** (retry - 1) between attempts. A 429 carrying
# Retry-After overrides this; the factor only governs the gateway errors.
ORDERS_RETRY_BACKOFF_SEC = 5
# 500 included, unlike the sibling billing client: GET /order returns them transiently
# on requests that succeed on retry with identical params. Retrying here costs seconds;
# letting it reach the task retry re-fetches the group's whole brand list.
ORDERS_RETRY_STATUS = (429, 500, 502, 503, 504, 524)


class _DefaultTimeoutSession(requests.Session):
    """Session that applies a default timeout to any request that omits one."""

    def __init__(self, timeout):
        super().__init__()
        self._timeout = timeout

    def request(self, *args, **kwargs):
        kwargs.setdefault("timeout", self._timeout)
        return super().request(*args, **kwargs)


def build_orders_client(*, pat: str, base_url: str) -> ShipBobClient:
    """A ShipBobClient whose session has a default timeout and retries 429s."""
    client = ShipBobClient(pat=pat, base_url=base_url)

    session = _DefaultTimeoutSession(ORDERS_REQUEST_TIMEOUT_SEC)
    session.headers.update(client.session.headers)

    retry = Retry(
        total=ORDERS_RETRY_TOTAL,
        backoff_factor=ORDERS_RETRY_BACKOFF_SEC,
        status_forcelist=ORDERS_RETRY_STATUS,
        allowed_methods=frozenset({"GET"}),
        respect_retry_after_header=True,
        # Let the client's own response.ok check raise, so an exhausted retry surfaces
        # the same MaxRetryError-free HTTPError the unhardened path would have.
        raise_on_status=False,
    )
    adapter = HTTPAdapter(max_retries=retry)
    session.mount("https://", adapter)
    session.mount("http://", adapter)

    client.session = session
    return client


def resolve_faire_channels(client: ShipBobClient) -> list:
    """Resolve readable Faire channel IDs for this PAT and pin them on the client.

    Raises on transport/API errors or when a recognized Faire channel has null
    ``scopes``, unlike ``get_channel_ids`` which swallows transport errors.
    Returns ``[]`` when the PAT has no Faire channel; the caller decides whether
    to skip or fail.
    """
    response = client.session.get(f"{client.base_url}/channel")
    response.raise_for_status()
    data = response.json()
    channels = data.get("items", data) if isinstance(data, dict) else data

    channel_ids = extract_faire_channel_ids(channels, logger)
    client._channel_ids = channel_ids
    return channel_ids
