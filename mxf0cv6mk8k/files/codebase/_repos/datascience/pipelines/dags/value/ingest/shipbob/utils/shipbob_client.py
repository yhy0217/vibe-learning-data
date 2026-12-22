# ShipBob API client for the value ingest DAGs (orders + 2025-07 Billing API +
# 2026-07 inventory + receiving). Moved from
# dags/analytics_platform/vendor_metadata/shipbob/shipbob_client.py with only the
# endpoints these DAGs call; that module keeps the Analytics Platform feeds.

import logging
import re
import time
from datetime import datetime, timedelta
from typing import Any, Dict, List, Optional, Sequence, Union
from urllib.parse import parse_qs, urlparse

import requests

DEFAULT_PAGE_LIMIT = 250
# Delay between billing API requests to avoid 429 Too Many Requests
BILLING_RATE_LIMIT_DELAY_SEC = 1.0
BILLING_429_MAX_RETRIES = 3
# Cloudflare 524 / gateway errors: retry with backoff (origin often slow on large queries)
BILLING_RETRYABLE_STATUS_CODES = frozenset({502, 503, 504, 524})
BILLING_TRANSIENT_MAX_RETRIES = 5
BILLING_TRANSIENT_BACKOFF_SEC = 45
# Billing POST bodies can be heavy; avoid client-side read timeout while origin works
BILLING_REQUEST_TIMEOUT_SEC = (30, 300)
# ShipBob POST transactions:query maximum page size
BILLING_TXN_QUERY_PAGE_SIZE_MAX = 1000
# Days before DAG billing window start for POST ``from_date`` (wider than charge_date filter).
BILLING_TXN_QUERY_FROM_DATE_LOOKBACK_DAYS = 90
# Page cap for full-catalog GETs (~281 pages of inventory at 250/page as of 2026-09)
CATALOG_MAX_PAGES = 1000

BillingParams = Union[Dict[str, Any], Sequence[tuple]]

logger = logging.getLogger(__name__)

SHIPBOB_HOST = "https://api.shipbob.com/2025-07"

FAIRE_APPLICATION_NAMES = frozenset(
    {
        "faire",
        "fulfilled by faire",
        "fulfilled by faire (faire)",
    }
)
_FAIRE_CHANNEL_NAME_RE = re.compile(
    r"^(?:faire(?:_.+)?|fulfilled by faire(?:\s*\(faire\))?)$",
    re.IGNORECASE,
)


def is_faire_channel(channel: dict[str, Any]) -> bool:
    """Return whether a ShipBob channel payload identifies a Faire integration.

    Args:
        channel: Channel object from ``GET /2025-07/channel``.

    Returns:
        True when ``application_name`` is a verified Faire integration name or
        ``name`` matches an unambiguous Faire channel pattern.
    """
    app_name = (channel.get("application_name") or "").strip().lower()
    name = (channel.get("name") or "").strip()
    return app_name in FAIRE_APPLICATION_NAMES or bool(
        _FAIRE_CHANNEL_NAME_RE.match(name)
    )


def extract_faire_channel_ids(
    channels: Sequence[dict[str, Any]],
    log: logging.Logger,
) -> list[str]:
    """Return readable Faire channel IDs from a ``GET /channel`` payload.

    Args:
        channels: Channel dicts from ``GET /2025-07/channel``.
        log: Logger for structured diagnostics.

    Returns:
        Channel ID strings for Faire channels carrying the ``orders_read`` scope,
        or an empty list when no readable Faire channel is present.

    Raises:
        ValueError: If any recognized Faire channel has ``scopes`` equal to
            ``None``, preventing a silent partial load.
    """
    null_scope_faire = [
        (ch.get("name"), ch.get("id"))
        for ch in channels
        if ch.get("scopes") is None and is_faire_channel(ch)
    ]
    if null_scope_faire:
        log.warning(
            "Faire channel(s) returned null scopes",
            extra={"channels": null_scope_faire},
        )
        raise ValueError(f"Faire channel(s) returned null scopes: {null_scope_faire}")

    readable = [ch for ch in channels if "orders_read" in (ch.get("scopes") or [])]
    return [str(ch["id"]) for ch in readable if is_faire_channel(ch)]


def _transaction_row_id(item: Dict[str, Any]) -> str:
    """Billing DTOs may use snake_case, camelCase, or PascalCase."""
    for key in ("transaction_id", "transactionId", "TransactionId"):
        tid = item.get(key) if isinstance(item, dict) else None
        if tid is not None and str(tid).strip() != "":
            return str(tid).strip()
    return ""


def _row_invoice_id_value(item: Dict[str, Any]) -> Optional[str]:
    """Invoice id on a transaction row (snake_case / camelCase / PascalCase), normalized as str."""
    if not isinstance(item, dict):
        return None
    for key in ("invoice_id", "invoiceId", "InvoiceId"):
        rid = item.get(key)
        if rid is not None and str(rid).strip() != "":
            return str(rid).strip()
    return None


def _row_matches_invoice_post(item: Dict[str, Any], invoice_id_str: str) -> bool:
    """Keep only rows for this invoice if the API returns extras."""
    rid = _row_invoice_id_value(item)
    if rid is None:
        return False
    return rid == str(invoice_id_str).strip()


def _search_transactions_from_date_z(
    from_date_iso: str,
    lookback_days: int = BILLING_TXN_QUERY_FROM_DATE_LOOKBACK_DAYS,
) -> str:
    """
    ShipBob POST ``transactions:query`` expects ``from_date`` as ISO-8601 UTC with Z
    (e.g. ``2025-06-01T15:29:00.000Z``). We use start-of-day UTC after ``lookback_days``
    before the DAG window start so lines keyed off older activity still return; the DAG
    filters by ``charge_date``.
    """
    try:
        d = datetime.strptime(str(from_date_iso)[:10], "%Y-%m-%d").date()
        d = d - timedelta(days=lookback_days)
        return f"{d.isoformat()}T00:00:00.000Z"
    except ValueError:
        return f"{str(from_date_iso)[:10]}T00:00:00.000Z"


def _billing_txn_list_from_json(data: Any) -> List[Dict]:
    """Normalize transaction arrays from billing GET/POST JSON."""
    if isinstance(data, list):
        return [x for x in data if isinstance(x, dict)]
    if not isinstance(data, dict):
        return []
    raw = (
        data.get("items")
        or data.get("Items")
        or data.get("transactions")
        or data.get("Transactions")
        or data.get("data")
        or data.get("results")
        or []
    )
    if not isinstance(raw, list):
        return []
    return [x for x in raw if isinstance(x, dict)]


def _txn_pagination_token_value(value: Optional[str]) -> str:
    """String for logs: empty if unset; full token if short; else head…tail + len."""
    if value is None:
        return ""
    if not isinstance(value, str):
        return ""
    s = value.strip()
    if not s:
        return ""
    if len(s) <= 96:
        return s
    return f"{s[:48]}...{s[-24:]} [len={len(s)}]"


def _log_transactions_query_pagination(
    *,
    invoice_id_str: str,
    page: int,
    data: dict,
    cursor_sent: Optional[str],
) -> None:
    nxt = _extract_txn_query_next_cursor(data)
    final = _extract_txn_query_last_cursor(data)
    logger.debug(
        "POST transactions:query pagination invoice=%s page=%s cursor=%r next=%r final=%r",
        invoice_id_str,
        page,
        _txn_pagination_token_value(cursor_sent),
        _txn_pagination_token_value(nxt),
        _txn_pagination_token_value(final),
    )


def _extract_txn_query_next_cursor(data: Any) -> Optional[str]:
    """Next page token from POST ``transactions:query`` JSON (top-level or nested pagination)."""
    if not isinstance(data, dict):
        return None
    for key in (
        "next",
        "Next",
        "next_cursor",
        "nextCursor",
        "next_page_token",
        "nextPageToken",
        "continuation_token",
        "continuationToken",
    ):
        v = data.get(key)
        if isinstance(v, str) and v.strip():
            return v.strip()
    pag = data.get("pagination") or data.get("Pagination")
    if isinstance(pag, dict):
        for key in ("next", "Next", "cursor", "Cursor", "next_cursor", "nextCursor"):
            v = pag.get(key)
            if isinstance(v, str) and v.strip():
                return v.strip()
    return None


def _extract_txn_query_last_cursor(data: Any) -> Optional[str]:
    """Last-page token from POST ``transactions:query`` (compare to ``next`` to detect final page)."""
    if not isinstance(data, dict):
        return None
    for key in ("last", "Last"):
        v = data.get(key)
        if isinstance(v, str) and v.strip():
            return v.strip()
    pag = data.get("pagination") or data.get("Pagination")
    if isinstance(pag, dict):
        for key in ("last", "Last"):
            v = pag.get(key)
            if isinstance(v, str) and v.strip():
                return v.strip()
    return None


def _txn_query_next_page_cursor(
    data: dict,
    *,
    cursor_sent: Optional[str],
    invoice_id_str: str,
    log_page: int,
) -> tuple[Optional[str], bool]:
    """
    ShipBob returns ``next`` and ``last`` tokens; when ``next == last``, the current response is
    typically the **penultimate** page (i.e. there is usually one more page to fetch). The next
    request sends the same JSON body and passes ``next`` as the ``Cursor`` query parameter; when
    present, it overrides other filters per API.

    Returns ``(cursor_for_next_request, should_continue)``.
    """
    nxt = _extract_txn_query_next_cursor(data)
    lst = _extract_txn_query_last_cursor(data)

    if not nxt:
        logger.debug(
            "POST transactions:query pagination_decision invoice=%s page=%s action=stop reason=no_parsed_next",
            invoice_id_str,
            log_page,
        )
        return None, False

    if nxt == cursor_sent:
        logger.warning(
            "POST transactions:query pagination_decision invoice=%s page=%s action=stop "
            "reason=parsed_next_repeats_request_cursor next=%r",
            invoice_id_str,
            log_page,
            _txn_pagination_token_value(nxt),
        )
        return None, False

    logger.debug(
        "POST transactions:query pagination_decision invoice=%s page=%s action=continue "
        "reason=use_parsed_next_as_cursor next=%r last=%r next_eq_last=%s",
        invoice_id_str,
        log_page,
        _txn_pagination_token_value(nxt),
        _txn_pagination_token_value(lst),
        bool(lst and nxt == lst),
    )
    return nxt, True


class ShipBobClient:
    """Client for interacting with the ShipBob REST API."""

    def __init__(self, pat: str, base_url: str):
        """
        Initialize the ShipBob client.

        Args:
            pat: Personal Access Token for authentication
            base_url: API base URL (production or sandbox)
        """
        self.pat = pat
        self.base_url = base_url.rstrip("/")
        self.session = requests.Session()
        self.session.headers.update(
            {
                "Authorization": f"Bearer {pat}",
                "Content-Type": "application/json",
            }
        )
        self._channel_ids: List[str] = []
        _billing_root = (
            self.base_url[: -len("/2025-07")]
            if self.base_url.endswith("/2025-07")
            else self.base_url
        )
        self.billing_base = f"{_billing_root}/2025-07"
        self.inventory_base = f"{_billing_root}/2026-07"
        # Receiving (WRO + boxes) is served from the same version as inventory. The
        # listing used to be pinned to 2026-01 and the boxes to 2025-07; the payloads are
        # identical across the three, so both now follow the inventory version.
        self.receiving_base = self.inventory_base

    def _billing_get(
        self, url: str, params: Optional[BillingParams] = None
    ) -> requests.Response:
        """GET for billing API with 429 and transient gateway/timeout retries."""
        response: Optional[requests.Response] = None
        for transient_round in range(BILLING_TRANSIENT_MAX_RETRIES + 1):
            transient_exc: Optional[BaseException] = None
            for attempt in range(BILLING_429_MAX_RETRIES + 1):
                try:
                    response = self.session.get(
                        url, params=params, timeout=BILLING_REQUEST_TIMEOUT_SEC
                    )
                except requests.RequestException as e:
                    transient_exc = e
                    logger.warning(
                        "ShipBob billing GET request exception; attempt=%s/%s transient_round=%s/%s url=%s params=%r err=%r",
                        attempt + 1,
                        BILLING_429_MAX_RETRIES + 1,
                        transient_round,
                        BILLING_TRANSIENT_MAX_RETRIES,
                        url,
                        params,
                        e,
                    )
                    break
                if response.status_code == 429:
                    if attempt < BILLING_429_MAX_RETRIES:
                        retry_after = int(response.headers.get("Retry-After", 60))
                        logger.warning(
                            "ShipBob 429 Too Many Requests; sleeping %ss before retry %s/%s",
                            retry_after,
                            attempt + 1,
                            BILLING_429_MAX_RETRIES,
                        )
                        time.sleep(retry_after)
                        continue
                    logger.error(
                        "ShipBob billing API error: 429 - %s", response.text[:500]
                    )
                    response.raise_for_status()
                break
            if transient_exc is not None:
                if transient_round >= BILLING_TRANSIENT_MAX_RETRIES:
                    raise transient_exc
                backoff = min(
                    180, BILLING_TRANSIENT_BACKOFF_SEC * (transient_round + 1)
                )
                logger.warning(
                    "ShipBob billing GET exception; sleeping %ss before retry %s/%s",
                    backoff,
                    transient_round + 1,
                    BILLING_TRANSIENT_MAX_RETRIES,
                )
                time.sleep(backoff)
                continue
            assert response is not None  # noqa: S101
            if response.status_code not in BILLING_RETRYABLE_STATUS_CODES:
                break
            if transient_round >= BILLING_TRANSIENT_MAX_RETRIES:
                break
            backoff = min(180, BILLING_TRANSIENT_BACKOFF_SEC * (transient_round + 1))
            logger.warning(
                "ShipBob billing GET HTTP %s; sleeping %ss before retry %s/%s",
                response.status_code,
                backoff,
                transient_round + 1,
                BILLING_TRANSIENT_MAX_RETRIES,
            )
            time.sleep(backoff)
        assert response is not None  # noqa: S101
        time.sleep(BILLING_RATE_LIMIT_DELAY_SEC)
        return response

    def _billing_post(
        self,
        url: str,
        json_body: Optional[Dict] = None,
        params: Optional[BillingParams] = None,
        *,
        retry_statuses: frozenset[int] = BILLING_RETRYABLE_STATUS_CODES,
    ) -> requests.Response:
        """POST for billing API (e.g. transactions:query) with 429 / transient retries.

        ``retry_statuses`` are retried with backoff; any other non-429 status is
        returned to the caller on the first response.
        """
        response: Optional[requests.Response] = None
        for transient_round in range(BILLING_TRANSIENT_MAX_RETRIES + 1):
            transient_exc: Optional[BaseException] = None
            for attempt in range(BILLING_429_MAX_RETRIES + 1):
                try:
                    response = self.session.post(
                        url,
                        json=json_body if json_body is not None else {},
                        params=params,
                        headers={"Content-Type": "application/json"},
                        timeout=BILLING_REQUEST_TIMEOUT_SEC,
                    )
                except requests.RequestException as e:
                    transient_exc = e
                    logger.warning(
                        "ShipBob billing POST request exception; attempt=%s/%s transient_round=%s/%s url=%s params=%r err=%r",
                        attempt + 1,
                        BILLING_429_MAX_RETRIES + 1,
                        transient_round,
                        BILLING_TRANSIENT_MAX_RETRIES,
                        url,
                        params,
                        e,
                    )
                    break
                if response.status_code == 429:
                    if attempt < BILLING_429_MAX_RETRIES:
                        retry_after = int(response.headers.get("Retry-After", 60))
                        logger.warning(
                            "ShipBob 429 Too Many Requests; sleeping %ss before retry %s/%s",
                            retry_after,
                            attempt + 1,
                            BILLING_429_MAX_RETRIES,
                        )
                        time.sleep(retry_after)
                        continue
                    logger.error(
                        "ShipBob billing API error: 429 - %s", response.text[:500]
                    )
                    response.raise_for_status()
                break
            if transient_exc is not None:
                if transient_round >= BILLING_TRANSIENT_MAX_RETRIES:
                    raise transient_exc
                backoff = min(
                    180, BILLING_TRANSIENT_BACKOFF_SEC * (transient_round + 1)
                )
                logger.warning(
                    "ShipBob billing POST exception; sleeping %ss before retry %s/%s",
                    backoff,
                    transient_round + 1,
                    BILLING_TRANSIENT_MAX_RETRIES,
                )
                time.sleep(backoff)
                continue
            assert response is not None  # noqa: S101
            if response.status_code not in retry_statuses:
                break
            if transient_round >= BILLING_TRANSIENT_MAX_RETRIES:
                break
            backoff = min(180, BILLING_TRANSIENT_BACKOFF_SEC * (transient_round + 1))
            logger.warning(
                "ShipBob billing POST HTTP %s; sleeping %ss before retry %s/%s",
                response.status_code,
                backoff,
                transient_round + 1,
                BILLING_TRANSIENT_MAX_RETRIES,
            )
            time.sleep(backoff)
        assert response is not None  # noqa: S101
        time.sleep(BILLING_RATE_LIMIT_DELAY_SEC)
        return response

    def get_channel_ids(self) -> List[str]:
        """
        Fetch all Faire channel IDs that have 'orders_read' scope.

        Brands may have multiple Faire channels (e.g. a legacy Faire_<uuid> channel
        and a newer Fulfilled By Faire channel). Returning all of them ensures
        get_orders() queries each one and doesn't silently miss orders scoped to a
        non-first channel.

        Returns an empty list when no readable Faire channel is found instead of
        falling back to another sales channel.

        Returns:
            List of channel ID strings; empty list when none match or on
            request/format error.

        Raises:
            ValueError: If any recognized Faire channel has ``scopes`` equal to
                ``None``.
        """
        if self._channel_ids:
            return self._channel_ids

        try:
            url = f"{self.base_url}/channel"
            response = self.session.get(url)
            response.raise_for_status()

            data = response.json()
            # Response can be an object with 'items' array or just an array
            channels = data.get("items", data) if isinstance(data, dict) else data

            faire_channel_ids = extract_faire_channel_ids(channels, logger)

            if faire_channel_ids:
                self._channel_ids = faire_channel_ids
                logger.info(
                    "Using %s Faire channel(s): %s",
                    len(self._channel_ids),
                    self._channel_ids,
                )
                return self._channel_ids

            logger.info("No readable Faire channels found")
            return []

        except requests.RequestException as e:
            logger.warning("Failed to fetch channel IDs: %s. Proceeding without.", e)
            return []
        except (KeyError, IndexError, TypeError) as e:
            logger.warning(
                "Unexpected channel response format: %s. Proceeding without channel ID.",
                e,
            )
            return []

    def _fetch_orders_for_channel(
        self,
        channel_id: str,
        start_date_iso: str,
        end_date_iso: str,
        limit: int,
        use_last_update: bool,
    ) -> List[Dict]:
        """Fetch all paginated orders for a single channel ID."""
        orders = []
        page = 1
        url = f"{self.base_url}/order"
        headers = {"shipbob_channel_id": channel_id}

        while True:
            if use_last_update:
                params = {
                    "LastUpdateStartDate": start_date_iso,
                    "LastUpdateEndDate": end_date_iso,
                    "Limit": limit,
                    "Page": page,
                }
            else:
                params = {
                    "StartDate": start_date_iso,
                    "EndDate": end_date_iso,
                    "Limit": limit,
                    "Page": page,
                }

            logger.info("Fetching orders channel=%s page=%s...", channel_id, page)
            response = self.session.get(url, params=params, headers=headers)

            if not response.ok:
                logger.error(
                    "ShipBob API error: %s - %s",
                    response.status_code,
                    response.text[:500],
                )
                response.raise_for_status()

            batch = response.json()
            if isinstance(batch, dict):
                batch = batch.get("items", batch.get("orders", []))

            if not batch:
                logger.info("channel=%s page=%s empty, stopping", channel_id, page)
                break

            orders.extend(batch)
            logger.info(
                "channel=%s page=%s fetched %s orders (total: %s)",
                channel_id,
                page,
                len(batch),
                len(orders),
            )

            if len(batch) < limit:
                break

            page += 1

        return orders

    def get_orders(
        self,
        start_date_iso: str,
        end_date_iso: str,
        limit: int = DEFAULT_PAGE_LIMIT,
        use_last_update: bool = False,
    ) -> List[Dict]:
        """
        Fetch all orders in the specified date range across all Faire channels.

        Queries each channel ID in self._channel_ids separately (brands may have
        multiple Faire channels) and deduplicates by order ID before returning.
        If the same order appears in more than one channel, the last-seen copy wins.

        Args:
            start_date_iso: Start date in ISO 8601 format
            end_date_iso: End date in ISO 8601 format
            limit: Records per page (max 250)
            use_last_update: If True, filter by LastUpdateStartDate/LastUpdateEndDate
                instead of StartDate/EndDate. Use this to capture recently
                shipped/fulfilled orders regardless of when they were created.

        Returns:
            Deduplicated list of order JSON objects

        Raises:
            requests.HTTPError: If the API returns a non-200 status
        """
        if not self._channel_ids:
            logger.warning("get_orders called before get_channel_ids(); no channel set")

        all_orders: List[Dict] = []
        for channel_id in self._channel_ids:
            channel_orders = self._fetch_orders_for_channel(
                channel_id, start_date_iso, end_date_iso, limit, use_last_update
            )
            logger.info(
                "channel=%s returned %s orders", channel_id, len(channel_orders)
            )
            all_orders.extend(channel_orders)

        # If the same order appears in multiple channels, keep the last-seen copy
        # (latest channel response wins). Orders without an id are passed through as-is.
        order_by_id: Dict[str, Dict] = {}
        no_id_orders: List[Dict] = []
        for order in all_orders:
            oid = order.get("id")
            if oid is not None:
                order_by_id[str(oid)] = order
            else:
                no_id_orders.append(order)
        deduped = list(order_by_id.values()) + no_id_orders

        if len(self._channel_ids) > 1:
            logger.info(
                "Deduped %s -> %s orders across %s channels",
                len(all_orders),
                len(deduped),
                len(self._channel_ids),
            )

        return deduped

    # -------------------------------------------------------------------------
    # 2025-07 Billing API (no channel_id; uses billing_read scope)
    # -------------------------------------------------------------------------

    def get_invoices(
        self,
        from_date_iso: str,
        to_date_iso: str,
        invoice_types: Optional[List[str]] = None,
        page_size: int = 100,
    ) -> List[Dict]:
        """
        Fetch all invoices in the specified date range with cursor pagination.

        Args:
            from_date_iso: Start date in ISO 8601 format (e.g. YYYY-MM-DD)
            to_date_iso: End date in ISO 8601 format
            invoice_types: Optional list of invoice types to filter by
            page_size: Records per page (1-1000)

        Returns:
            List of invoice JSON objects
        """
        all_invoices = []
        cursor = None
        cursors_seen: set[str] = set()

        while True:
            url = f"{self.billing_base}/invoices"
            # OpenAPI: InvoiceTypes is an array — use repeated query keys
            req_params: List[tuple] = [
                ("FromDate", from_date_iso),
                ("ToDate", to_date_iso),
                ("PageSize", page_size),
            ]
            if cursor is not None:
                req_params.append(("Cursor", cursor))
            if invoice_types:
                for t in invoice_types:
                    req_params.append(("InvoiceTypes", t))

            cur_log = (
                (cursor[:20] + "...") if cursor and len(cursor) > 20 else (cursor or "")
            )
            logger.info("Fetching invoices cursor=%s", cur_log or "(start)")
            response = self._billing_get(url, params=req_params)

            if not response.ok:
                error_msg = f"ShipBob billing API error: {response.status_code} - {response.text[:500]}"
                logger.error(error_msg)
                response.raise_for_status()

            data = response.json()
            items = data.get("items") or data.get("invoices") or []
            if not isinstance(items, list):
                items = []
            if not items and not all_invoices:
                logger.info(
                    "No invoices for FromDate=%s ToDate=%s", from_date_iso, to_date_iso
                )
                break
            all_invoices.extend(items)
            logger.info(
                f"Invoices page: fetched {len(items)} (total: {len(all_invoices)})"
            )

            next_cursor = data.get("next") or data.get("Next")
            if not isinstance(next_cursor, str):
                next_cursor = None
            if not next_cursor:
                break
            if next_cursor == cursor or next_cursor in cursors_seen:
                logger.warning(
                    "Stopping invoice pagination due to non-advancing cursor: %s",
                    (
                        (next_cursor[:20] + "...")
                        if len(next_cursor) > 20
                        else next_cursor
                    ),
                )
                break
            if cursor is not None:
                cursors_seen.add(cursor)
            cursor = next_cursor

        return all_invoices

    def _post_transactions_query_invoice(
        self,
        invoice_id_str: str,
        from_date_iso: str,
        to_date_iso: Optional[str] = None,
        page_size: int = BILLING_TXN_QUERY_PAGE_SIZE_MAX,
    ) -> List[Dict]:
        """
        POST /transactions:query — ShipBob expects **snake_case** JSON, e.g.::

            {"invoice_ids": ["9112648"], "from_date": "2025-06-01T00:00:00.000Z"}

        Pagination: every request sends the same JSON body (``invoice_ids``, ``from_date``,
        ``page_size``, ``sort_order``). The **next-page token** goes on the query string as
        ``Cursor`` (PascalCase), not JSON ``cursor`` — matches ShipBob's API explorer. Intermittent
        5xx with ``Cursor`` has been observed regardless of whether optional body fields are
        included or omitted (likely server-side or token lifecycle, not this client's body shape).
        When ``next == last``, the invoice is complete. Rows are appended per page without dedupe.
        ``to_date_iso`` is unused; the DAG filters by charge_date.
        """
        _ = to_date_iso
        url = f"{self.billing_base}/transactions:query"
        ps = max(1, min(int(page_size), BILLING_TXN_QUERY_PAGE_SIZE_MAX))
        from_z = _search_transactions_from_date_z(from_date_iso)
        base_body: Dict[str, Any] = {
            "invoice_ids": [str(invoice_id_str).strip()],
            "from_date": from_z,
            "page_size": ps,
            "sort_order": "Ascending",
        }
        out: List[Dict] = []
        cursor: Optional[str] = None
        pages = 0
        cursors_sent: set[str] = set()
        max_pages = 500
        consecutive_no_invoice_match_pages = 0

        while True:
            pages += 1
            sent_cursor = cursor
            if pages > max_pages:
                logger.error(
                    "Invoice %s POST transactions:query: stopped after %s pages (cap)",
                    invoice_id_str,
                    max_pages,
                )
                break

            if cursor is not None:
                if cursor in cursors_sent:
                    logger.warning(
                        "Invoice %s POST transactions:query: cursor reuse; stopping",
                        invoice_id_str,
                    )
                    break
                cursors_sent.add(cursor)

            body = dict(base_body)
            # ``Cursor`` on the query string (not JSON ``cursor``). Optional body fields do not
            # appear to determine success vs 5xx when paginating (same failures with all vs none).
            query_params: Optional[Dict[str, str]] = (
                {"Cursor": cursor} if cursor else None
            )
            response = self._billing_post(url, json_body=body, params=query_params)
            if not response.ok:
                logger.error(
                    "ShipBob billing POST error: %s - %s",
                    response.status_code,
                    response.text[:500],
                )
                response.raise_for_status()

            data = response.json()
            if not isinstance(data, dict):
                data = {}
            items = _billing_txn_list_from_json(data)
            _log_transactions_query_pagination(
                invoice_id_str=invoice_id_str,
                page=pages,
                data=data,
                cursor_sent=sent_cursor,
            )
            if not items:
                logger.debug(
                    "POST transactions:query invoice=%s page=%s empty page; done",
                    invoice_id_str,
                    pages,
                )
                break

            # Do not compare "page fingerprints" across requests: ShipBob rows may share
            # transaction_id or use fields we do not key on, so two different pages can look
            # identical and wrongly stop pagination. Continue/stop is driven by next/last + cursor.

            matching = [
                it for it in items if _row_matches_invoice_post(it, invoice_id_str)
            ]
            if items and not matching:
                consecutive_no_invoice_match_pages += 1
                logger.warning(
                    "POST transactions:query invoice=%s page=%s: API returned %s rows but none "
                    "match invoice_id %s (invoice_ids filter ignored?); advancing cursor",
                    invoice_id_str,
                    pages,
                    len(items),
                    invoice_id_str,
                )
                if consecutive_no_invoice_match_pages >= 50:
                    logger.error(
                        "Invoice %s POST: %s pages with no rows for this invoice; giving up",
                        invoice_id_str,
                        consecutive_no_invoice_match_pages,
                    )
                    break
                next_cursor, cont = _txn_query_next_page_cursor(
                    data,
                    cursor_sent=sent_cursor,
                    invoice_id_str=invoice_id_str,
                    log_page=pages,
                )
                if cont:
                    cursor = next_cursor
                    continue
                break
            consecutive_no_invoice_match_pages = 0

            for it in matching:
                out.append(it)

            logger.debug(
                "POST transactions:query invoice=%s page=%s raw_items=%s matched_invoice=%s cumulative=%s",
                invoice_id_str,
                pages,
                len(items),
                len(matching),
                len(out),
            )

            next_cursor, cont = _txn_query_next_page_cursor(
                data,
                cursor_sent=sent_cursor,
                invoice_id_str=invoice_id_str,
                log_page=pages,
            )
            if not cont:
                break
            cursor = next_cursor

        return out

    def get_transactions_by_invoice_id(
        self,
        invoice_id: str,
        page_size: int = BILLING_TXN_QUERY_PAGE_SIZE_MAX,
        *,
        from_date_iso: Optional[str] = None,
        to_date_iso: Optional[str] = None,
    ) -> List[Dict]:
        """
        Lines for one invoice via POST ``/transactions:query`` only, using snake_case
        ``invoice_ids`` + ``from_date`` (UTC Z) + ``sort_order`` + ``page_size`` (default max
        ``BILLING_TXN_QUERY_PAGE_SIZE_MAX``). Each page after the first sends the prior response's
        ``next`` token as the ``Cursor`` query parameter.

        ``to_date_iso`` is not sent on the wire; the DAG still filters by ``charge_date``
        through ``to_iso``.
        """
        invoice_id_str = str(invoice_id)
        if not from_date_iso:
            logger.warning(
                "Invoice %s: missing from_date_iso; cannot call transactions:query",
                invoice_id_str,
            )
            return []
        ps = max(1, min(int(page_size), BILLING_TXN_QUERY_PAGE_SIZE_MAX))
        rows = self._post_transactions_query_invoice(
            invoice_id_str,
            from_date_iso,
            to_date_iso,
            page_size=ps,
        )
        logger.info(
            "Invoice %s: POST transactions:query finished with %s rows",
            invoice_id_str,
            len(rows),
        )
        return rows

    # -------------------------------------------------------------------------
    # 2026-07 Inventory API (inventory_read scope; account PAT)
    # -------------------------------------------------------------------------

    def _cursor_from_inventory_history_next(
        self, next_url: Optional[str]
    ) -> Optional[str]:
        if not next_url or not isinstance(next_url, str):
            return None
        parsed = urlparse(next_url.strip())
        cursor_vals = parse_qs(parsed.query).get("cursor")
        if cursor_vals and cursor_vals[0]:
            return str(cursor_vals[0]).strip()
        return None

    def _get_catalog_paged(self, url: str, label: str, page_size: int) -> List[Dict]:
        """Cursor-page a 2026-07 catalog endpoint to exhaustion.

        ``cursor`` is undocumented but is the only working pager: it comes back
        inside the response ``next`` URL. Raises if the page cap is hit, because a
        silently truncated catalog is indistinguishable from a shrinking one.
        """
        all_items: List[Dict] = []
        cursor: Optional[str] = None
        pages = 0
        ps = max(1, min(int(page_size), 250))

        while True:
            pages += 1
            if pages > CATALOG_MAX_PAGES:
                raise RuntimeError(
                    f"{label}: hit the {CATALOG_MAX_PAGES}-page cap with "
                    f"{len(all_items)} item(s) and a non-empty cursor. Refusing to "
                    "land a partial catalog; raise CATALOG_MAX_PAGES."
                )

            req_params: List[tuple] = [("PageSize", ps)]
            if cursor is not None:
                req_params.append(("cursor", cursor))

            response = self._billing_get(url, params=req_params)
            if not response.ok:
                logger.error(
                    "ShipBob %s error: %s - %s",
                    label,
                    response.status_code,
                    response.text[:500],
                )
                response.raise_for_status()

            data = response.json()
            items = self._inventory_paged_items_from_json(data)
            next_url = data.get("next") if isinstance(data, dict) else None
            next_cursor = self._cursor_from_inventory_history_next(next_url)
            has_more = bool(next_cursor) and next_cursor != cursor

            if not items:
                # Empty items with a live cursor is a cut-short walk, not the end.
                if has_more:
                    raise RuntimeError(
                        f"{label}: page {pages} returned no items but still offered a "
                        f"next cursor after {len(all_items)} item(s). Refusing to land "
                        "a partial catalog."
                    )
                break

            all_items.extend(items)
            if not has_more:
                break
            cursor = next_cursor

        logger.info(
            "%s finished with %s item(s) over %s page(s)", label, len(all_items), pages
        )
        return all_items

    def get_all_inventories(self, page_size: int = 250) -> List[Dict]:
        """
        GET /2026-07/inventory — full inventory catalog. PAT must have inventory_read.

        The account-level PAT spans every brand on the account; per-brand PATs return
        only their own items.
        """
        return self._get_catalog_paged(
            f"{self.inventory_base}/inventory", "inventory", page_size
        )

    def get_products(self, page_size: int = 250) -> List[Dict]:
        """
        GET /2026-07/product — product catalog, variants nested per product.

        Sole source of ``packaging_requirement`` (is-fragile) and ``dimension.source``.
        """
        return self._get_catalog_paged(
            f"{self.inventory_base}/product", "product", page_size
        )

    def _inventory_paged_items_from_json(self, data: Any) -> List[Dict]:
        if isinstance(data, list):
            return [x for x in data if isinstance(x, dict)]
        if not isinstance(data, dict):
            return []
        raw = data.get("items") or []
        if not isinstance(raw, list):
            return []
        return [x for x in raw if isinstance(x, dict)]

    def _get_inventory_level_locations_paged(
        self,
        page_size: int = 250,
        is_active: bool = True,
        max_pages: int = 500,
    ) -> List[Dict]:
        """GET /2026-07/inventory-level/locations with cursor pagination."""
        url = f"{self.inventory_base}/inventory-level/locations"
        all_items: List[Dict] = []
        cursor: Optional[str] = None
        pages = 0
        ps = max(1, min(int(page_size), 1000))

        while True:
            pages += 1
            if pages > max_pages:
                logger.error(
                    "inventory-level/locations stopped after %s pages (cap)", max_pages
                )
                break

            req_params: List[tuple] = [("IsActive", is_active), ("PageSize", ps)]
            if cursor is not None:
                req_params.append(("cursor", cursor))

            logger.info(
                "inventory-level/locations page=%s cursor=%r",
                pages,
                cursor,
            )
            response = self._billing_get(url, params=req_params)
            if not response.ok:
                logger.error(
                    "ShipBob inventory-level/locations error: %s - %s",
                    response.status_code,
                    response.text[:500],
                )
                response.raise_for_status()

            data = response.json()
            items = self._inventory_paged_items_from_json(data)
            if not items:
                break
            all_items.extend(items)

            next_url = data.get("next") if isinstance(data, dict) else None
            next_cursor = self._cursor_from_inventory_history_next(next_url)
            if not next_cursor or next_cursor == cursor:
                break
            cursor = next_cursor

        logger.info(
            "inventory-level/locations finished with %s inventory item(s)",
            len(all_items),
        )
        return all_items

    def get_inventory_levels_by_fc(
        self, page_size: int = 250, is_active: bool = True
    ) -> List[Dict]:
        """
        Inventory levels grouped by fulfillment center (per-brand PAT).

        GET /2026-07/inventory-level/locations. PAT must have inventory_read scope.
        """
        return self._get_inventory_level_locations_paged(
            page_size=page_size,
            is_active=is_active,
        )

    # -------------------------------------------------------------------------
    # 2026-07 Receiving / WRO API (no channel_id; uses receiving_read scope)
    # -------------------------------------------------------------------------

    def get_wros(self, page_limit: int = 100) -> List[Dict]:
        """
        Fetch all Warehouse Receiving Orders (WROs) for this PAT token.

        Uses GET /2026-07/receiving with Page/Limit pagination.
        Reuses _billing_get for its 429 and transient-error retry logic.

        A 401/403 raises rather than returning what was fetched so far. Both mean the
        PAT itself is bad (expired, or missing receiving_read), and a brand whose
        credential has died must fail its load rather than land as "no WROs".

        Args:
            page_limit: WROs per page (max 100 per ShipBob docs)

        Returns:
            List of raw WRO dicts from the API
        """
        url = f"{self.receiving_base}/receiving"
        all_wros: List[Dict] = []
        page = 1

        while True:
            params = {"Page": page, "Limit": page_limit}
            logger.info("Fetching WROs page %s (limit=%s)...", page, page_limit)
            response = self._billing_get(url, params=params)

            if response.status_code in (401, 403):
                logger.error(
                    "WRO fetch: HTTP %s — PAT rejected or lacks receiving_read scope.",
                    response.status_code,
                )
                response.raise_for_status()

            if not response.ok:
                logger.error(
                    "WRO fetch: HTTP %s — %s", response.status_code, response.text[:500]
                )
                response.raise_for_status()

            wros = response.json()
            if not wros:
                logger.info("WRO fetch: empty page at page %s, stopping.", page)
                break

            all_wros.extend(wros)
            logger.info(
                "WRO fetch: page %s returned %s WROs (total so far: %s)",
                page,
                len(wros),
                len(all_wros),
            )

            if len(wros) < page_limit:
                break

            page += 1

        logger.info("WRO fetch complete. Total WROs: %s", len(all_wros))
        return all_wros

    def get_wro_boxes(self, wro_id: int) -> List[Dict]:
        """
        Fetch all boxes for a single Warehouse Receiving Order.

        Uses GET /2026-07/receiving/{id}/boxes.
        Reuses _billing_get for its 429 and transient-error retry logic.

        A 404 returns [] — the WRO is gone or belongs to another account, and a
        caller walking a list of ids wants to continue. A 401/403 raises, for the same
        reason as get_wros: it is the credential, not this WRO, that is broken.

        Args:
            wro_id: The numeric WRO ID

        Returns:
            List of box dicts from the API (empty list on 404)
        """
        url = f"{self.receiving_base}/receiving/{wro_id}/boxes"
        logger.info("Fetching boxes for WRO %s...", wro_id)
        response = self._billing_get(url)

        if response.status_code in (401, 403):
            logger.error(
                "WRO boxes fetch for WRO %s: HTTP %s — PAT rejected or lacks "
                "receiving_read scope.",
                wro_id,
                response.status_code,
            )
            response.raise_for_status()
        if response.status_code == 404:
            logger.warning(
                "WRO boxes fetch for WRO %s: 404 Not Found — skipping.", wro_id
            )
            return []

        if not response.ok:
            logger.error(
                "WRO boxes fetch for WRO %s: HTTP %s — %s",
                wro_id,
                response.status_code,
                response.text[:500],
            )
            response.raise_for_status()

        data = response.json()
        if not isinstance(data, list):
            data = []
        logger.info("WRO boxes fetch for WRO %s: returned %s boxes.", wro_id, len(data))
        return data
