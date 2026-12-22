"""Task callables for shipbob_ingest_inventory_history_events.

POST /2026-07/inventory/history:query only returns events to the brand's own PAT and
only for one building (facility_id) per request, so each brand is fetched with its own
token, building by building. ShipBob keeps a rolling 90 days of history and offers no
way past it, so anything not landed before it ages out is gone.

Brands are fetched in groups, as in orders_tasks.py, so the write does not fan out to
one MERGE per brand.
"""

import logging
import zlib
from contextlib import closing
from datetime import date, datetime, timedelta, timezone
from typing import Dict, List, Optional, Sequence, Set, Tuple

import pandas as pd
from dags.value.ingest.shipbob.utils.brands import BRANDS
from dags.value.ingest.shipbob.utils.credentials import (
    CRED_CONNECTIONS,
    fetch_brands_pat,
)
from dags.value.ingest.shipbob.utils.inventory_history_events_flatteners import (
    facility_ids_from_inventory_levels,
    raw_inventory_history_rows,
)
from dags.value.ingest.shipbob.utils.shipbob_client import (
    BILLING_RETRYABLE_STATUS_CODES,
    SHIPBOB_HOST,
    ShipBobClient,
)
from faireflow.hooks.airflow3 import (
    RemoteAirflowAPICredentialRejectedException,
    RemoteAirflowAPIUnavailableException,
    local_airflow3_hook,
)

from airflow.sdk.exceptions import AirflowFailException, AirflowSkipException
from airflow.utils.state import TaskInstanceState

logger = logging.getLogger(__name__)

SHIPBOB_SCHEMA = "raw_shipbob"
RAW_TABLE = "shipbob_raw_inventory_history_events"

DEFAULT_LOOKBACK_DAYS = 7
RETENTION_DAYS = 90

# Each group is one writer, so this is also the number of concurrent MERGEs into the
# raw table. Higher than orders' 8 because a 90-day backfill holds every event for the
# group's brands in memory before its single write.
N_FETCH_GROUPS = 16

GROUP_LAYOUT_VERSION = f"crc32-n{N_FETCH_GROUPS}"
GROUP_MAP_INDEX_TEMPLATE = f"{GROUP_LAYOUT_VERSION}-{{{{ ti.map_index }}}}"

CONSECUTIVE_FAILURE_ALERT_THRESHOLD = 5

# Pages of 250 per building per window. Sized well above a large brand's full 90 days
# at one building, so hitting it means a runaway cursor rather than real volume.
HISTORY_MAX_PAGES = 2000

# ShipBob omits `next` on the final page even when it contains exactly 250 events.
HISTORY_PAGE_SIZE = 250

# history:query intermittently answers 500 with an empty body for a building that
# succeeds on a later request, so it is retried like a gateway error. Unretried, one
# 500 fails the whole brand group and every building it had already read.
HISTORY_RETRYABLE_STATUS_CODES = BILLING_RETRYABLE_STATUS_CODES | {500}

# US (IL) Midwest Hub 2: receiving orders are received here, then moved to the brand's
# fulfillment center, so a brand's receipt events (InventoryReceived) are here. The
# inventory-level listing names the hub for a brand only while a receiving order is on
# its way, and drops it once the order is received. Read from the listing alone, the
# hub is asked for before its events exist and not after.
HUB_FACILITY_IDS = frozenset({319})


def _nonempty(val) -> Optional[str]:
    s = str(val).strip() if val is not None else ""
    return s or None


def _setting(conf: dict, params: dict, key: str):
    """dag_run.conf wins over DAG params, so a CLI/API trigger can override the form."""
    for src in (conf, params):
        v = src.get(key)
        if _nonempty(v) is not None:
            return v
    return None


def resolve_window(
    start=None, end=None, lookback_days=None, *, today: Optional[date] = None
) -> Tuple[str, str]:
    """Return inclusive (from_iso, to_iso) YYYY-MM-DD dates for this run.

    start/end win when set (end defaults to today); otherwise the last
    `lookback_days` days ending today UTC.
    """
    today = today or datetime.now(timezone.utc).date()
    start_s, end_s = _nonempty(start), _nonempty(end)

    if start_s or end_s:
        from_iso = (start_s or end_s)[:10]
        to_iso = (end_s or today.isoformat())[:10]
    else:
        n = DEFAULT_LOOKBACK_DAYS if lookback_days is None else lookback_days
        try:
            n = int(n)
        except (TypeError, ValueError) as e:
            raise ValueError(f"lookback_days must be an integer, got {n!r}.") from e
        if not 1 <= n <= RETENTION_DAYS:
            raise ValueError(
                f"lookback_days must be between 1 and {RETENTION_DAYS}, got {n}."
            )
        from_iso = (today - timedelta(days=n - 1)).isoformat()
        to_iso = today.isoformat()

    try:
        date.fromisoformat(from_iso)
        date.fromisoformat(to_iso)
    except ValueError as e:
        raise ValueError(
            f"Invalid start/end window ({from_iso!r}, {to_iso!r}): must be YYYY-MM-DD."
        ) from e
    if from_iso > to_iso:
        raise ValueError(
            f"Invalid start/end window: start ({from_iso!r}) is after end ({to_iso!r})."
        )
    oldest_served = (today - timedelta(days=RETENTION_DAYS - 1)).isoformat()
    if from_iso < oldest_served:
        logger.warning(
            "Window starts %s, before ShipBob's rolling %s-day retention (%s). "
            "The API clamps rather than rejects, so nothing older will be returned.",
            from_iso,
            RETENTION_DAYS,
            oldest_served,
        )
    return from_iso, to_iso


def _requested_user_ids(conf: dict, params: dict) -> List[str]:
    known_ids = sorted({str(v) for v in BRANDS.values()})
    requested = _setting(conf, params, "user_ids")
    if not requested:
        return known_ids
    if isinstance(requested, str):
        requested = [s.strip() for s in requested.split(",") if s.strip()]
    requested = {str(r).strip() for r in requested}
    unknown = sorted(requested - set(known_ids))
    if unknown:
        raise ValueError(
            f"user_ids not present in BRANDS: {unknown}. Add them to "
            "dags/value/ingest/shipbob/utils/brands.py first."
        )
    return [u for u in known_ids if u in requested]


def known_facilities_by_brand(context) -> Dict[str, List[int]]:
    """Buildings each brand has had events at in the retention window, per our raw table.

    Unioned with the inventory-level listing so a building that drops out of that
    listing (e.g. one being closed out) is still queried while it has recent events.
    Empty on the first run, before the raw table exists.
    """
    from faireflow.hooks.snowflake import SnowflakeHookFaire
    from snowflake.connector.errors import ProgrammingError

    sql = f"""
        with recent as (
            select
                  user_id
                , parse_json(raw_payload) as payload
            from {SHIPBOB_SCHEMA}.{RAW_TABLE}
            where _inserted_at >= dateadd(day, -{RETENTION_DAYS}, current_timestamp())
        )
        select distinct user_id, payload['increment']['facility_id']::number as facility_id
        from recent
        where payload['increment']['facility_id'] is not null
        union
        select distinct user_id, payload['decrement']['facility_id']::number as facility_id
        from recent
        where payload['decrement']['facility_id'] is not null
    """
    hook = SnowflakeHookFaire(snowflake_conn_id="snowflake_default")
    hook.set_session_parameters_from_airflow_context(context)
    try:
        with closing(hook.get_conn()) as connection:
            with closing(connection.cursor()) as cursor:
                cursor.execute(sql)
                records = cursor.fetchall()
    except ProgrammingError as e:
        # 2003: object does not exist or not authorized.
        if getattr(e, "errno", None) == 2003:
            logger.info("%s does not exist yet; no known buildings.", RAW_TABLE)
            return {}
        raise

    known: Dict[str, Set[int]] = {}
    for user_id, facility_id in records:
        known.setdefault(str(user_id), set()).add(int(facility_id))
    return {u: sorted(ids) for u, ids in known.items()}


def stable_brand_groups(
    user_ids: Sequence[str],
    n_groups: int,
    *,
    keep_empty: bool = False,
) -> List[List[str]]:
    """Assign each brand to a fixed group by CRC32 of its user_id.

    Unlike round-robin (`i % n_groups`), adding or removing a brand in brands.py
    keeps existing brands at the same map_index across scheduled runs, so
    per-group consecutive-failure checks track a stable subset of brands. Pass
    `keep_empty=True` on full runs so even an emptied bucket never shifts later
    map_index values (empty groups skip cleanly in load_raw_inventory_history_events).
    """
    if n_groups < 1:
        raise ValueError(f"n_groups must be >= 1, got {n_groups}")
    buckets: List[List[str]] = [[] for _ in range(n_groups)]
    for user_id in user_ids:
        uid = str(user_id)
        bucket = zlib.crc32(uid.encode("utf-8")) % n_groups
        buckets[bucket].append(uid)
    return buckets if keep_empty else [group for group in buckets if group]


def resolve_brand_groups(run_ts="", **context) -> List[dict]:
    """Resolve the window and brands once, prove every brand has a PAT, and split them
    into fetch groups — the mapped kwargs for load_raw_inventory_history_events.

    The window is resolved here, not per group, so every group covers the same dates
    even when the run straddles midnight UTC.

    Settings come from dag_run.conf, else DAG params:
      - lookback_days: days ending today UTC (default 7, max 90). 90 is a full backfill.
      - start / end: explicit inclusive YYYY-MM-DD window; overrides lookback_days.
      - user_ids: comma-separated subset of brands, e.g. to re-run a failed group.
    """
    dag_run = context.get("dag_run")
    conf = (getattr(dag_run, "conf", None) or {}) if dag_run else {}
    params = context.get("params") or {}

    from_iso, to_iso = resolve_window(
        start=_setting(conf, params, "start"),
        end=_setting(conf, params, "end"),
        lookback_days=_setting(conf, params, "lookback_days"),
    )
    user_ids = _requested_user_ids(conf, params)

    brands_pats = fetch_brands_pat()
    missing = [u for u in user_ids if not brands_pats.get(u)]
    if missing:
        raise ValueError(
            f"{len(missing)} of {len(user_ids)} brand(s) have no Shipbob PAT in any of "
            f"{CRED_CONNECTIONS}: {missing}. Add the credential, or pass user_ids to "
            "restrict this run to brands that have one."
        )

    known = known_facilities_by_brand(context)
    is_filtered = _setting(conf, params, "user_ids") is not None
    groups = stable_brand_groups(user_ids, N_FETCH_GROUPS, keep_empty=not is_filtered)
    logger.info(
        "Resolved %s brand(s) into %s fetch group(s) for %s..%s",
        len(user_ids),
        len(groups),
        from_iso,
        to_iso,
    )
    return [
        {
            "user_ids": group,
            "from_iso": from_iso,
            "to_iso": to_iso,
            "run_ts": run_ts,
            "known_facilities": {u: known[u] for u in group if u in known},
        }
        for group in groups
    ]


def assert_any_brand_group_loaded(load_task_id: str, **context) -> None:
    """Gate the contract and rebuilds on at least one brand group landing rows.

    Runs once every group has finished. A group skips when it finds no buildings or no
    events, so an all-skipped fan-out would otherwise end green with nothing loaded —
    which is also what a mis-scoped PAT looks like.
    """
    ti = context["ti"]
    loaded = ti.get_ti_count(
        dag_id=ti.dag_id,
        task_ids=[load_task_id],
        run_ids=[ti.run_id],
        states=[TaskInstanceState.SUCCESS],
    )
    if not loaded:
        raise AirflowFailException(
            f"No {load_task_id} group succeeded: every group failed or skipped. "
            "Check the group logs, the Shipbob credentials and the window."
        )


def _consecutive_failure_streaks(
    window_run_ids: Sequence[str],
    failed_by_run: Dict[str, Set[int]],
) -> Dict[int, int]:
    """Return consecutive failed-run counts ending at window_run_ids[0] per group."""
    if not window_run_ids:
        return {}
    currently_failed = failed_by_run.get(window_run_ids[0], set())
    streaks: Dict[int, int] = {}
    for map_index in sorted(currently_failed):
        streak = 0
        for run_id in window_run_ids:
            if map_index in failed_by_run.get(run_id, set()):
                streak += 1
            else:
                break
        streaks[map_index] = streak
    return streaks


def assert_no_consecutive_group_failures(
    load_task_id: str,
    resolve_task_id: str = "resolve_brand_groups",
    threshold: int = CONSECUTIVE_FAILURE_ALERT_THRESHOLD,
    **context,
) -> None:
    """Fail (and alert) once when a brand group first hits `threshold` consecutive
    failed scheduled runs.

    Per-group Slack alerts on `load_raw_inventory_history_events` are disabled because
    ShipBob 500s happen intermittently and self-heal on the next hourly run.
    """
    if threshold < 1:
        raise ValueError(f"threshold must be >= 1, got {threshold}")

    dag_run = context.get("dag_run")
    raw_run_type = getattr(dag_run, "run_type", None) if dag_run is not None else None
    run_type = str(getattr(raw_run_type, "value", raw_run_type) or "").lower()
    if run_type and run_type != "scheduled":
        logger.info(
            "Skipping consecutive group failure check for %s run.",
            run_type,
        )
        return

    ti = context["ti"]
    failed_count = ti.get_ti_count(
        dag_id=ti.dag_id,
        task_ids=[load_task_id],
        run_ids=[ti.run_id],
        states=[TaskInstanceState.FAILED],
    )
    if not failed_count:
        return

    # Fetch one run past `threshold` so we can distinguish a brand-new threshold
    # crossing (streak == threshold) from an ongoing incident (streak > threshold).
    window_size = threshold + 1
    run_after_lte = getattr(dag_run, "run_after", None) if dag_run is not None else None
    try:
        hook = local_airflow3_hook()
        recent_runs = hook.list_dag_runs(
            dag_id=ti.dag_id,
            run_types=["scheduled"],
            order_by=("-run_after", "-dag_run_id"),
            run_after_lte=run_after_lte,
            limit=window_size + 1,
            fetch_all=False,
        )

        window_run_ids: List[str] = [ti.run_id]
        for run in recent_runs:
            run_id = run.get("dag_run_id") or run.get("run_id")
            if run_id and run_id != ti.run_id:
                window_run_ids.append(run_id)
            if len(window_run_ids) >= window_size:
                break

        failed_tis = hook.batch_list_task_instances(
            dag_id=ti.dag_id,
            dag_run_ids=window_run_ids,
            task_ids=[load_task_id, ti.task_id],
            state="failed",
        )
    except RemoteAirflowAPICredentialRejectedException:
        raise
    except RemoteAirflowAPIUnavailableException:
        logger.warning(
            "Airflow REST API unavailable while checking consecutive failures for %s; "
            "skipping alert check for this run.",
            ti.run_id,
            exc_info=True,
        )
        return

    expected_prefix = f"{GROUP_LAYOUT_VERSION}-"
    failed_by_run: Dict[str, Set[int]] = {rid: set() for rid in window_run_ids}
    prior_run_ids = set(window_run_ids[1:])
    prior_check_failed = False
    for record in failed_tis:
        run_id = record.get("dag_run_id") or record.get("run_id")
        if record.get("task_id") == ti.task_id:
            if run_id in prior_run_ids:
                prior_check_failed = True
            continue
        map_index = record.get("map_index")
        rendered_map_index = record.get("rendered_map_index")
        if (
            run_id in failed_by_run
            and isinstance(map_index, int)
            and map_index >= 0
            and rendered_map_index == f"{expected_prefix}{map_index}"
        ):
            failed_by_run[run_id].add(map_index)

    streaks = _consecutive_failure_streaks(window_run_ids, failed_by_run)
    alert_groups = {
        idx: count
        for idx, count in streaks.items()
        if count == threshold or (count > threshold and not prior_check_failed)
    }
    if not alert_groups:
        logger.warning(
            "%s group(s) failed in %s (%s); no group needs alerting at the "
            "%s-consecutive-run threshold.",
            failed_count,
            ti.run_id,
            ", ".join(
                f"group {idx}: {cnt}/{threshold}"
                + (" (already alerted)" if cnt > threshold else "")
                for idx, cnt in streaks.items()
            )
            or "no matching layout failures returned by API",
            threshold,
        )
        return

    resolved_groups = ti.xcom_pull(task_ids=resolve_task_id) or []
    details = []
    for map_index in sorted(alert_groups):
        brands = (
            resolved_groups[map_index].get("user_ids")
            if isinstance(resolved_groups, list)
            and map_index < len(resolved_groups)
            and isinstance(resolved_groups[map_index], dict)
            else None
        )
        brand_note = f" (brands: {', '.join(brands)})" if brands else ""
        details.append(f"group {map_index}{brand_note}")

    failed_window = window_run_ids[:threshold]
    raise AirflowFailException(
        f"{len(alert_groups)} {load_task_id} brand group(s) failed {threshold}+ "
        f"consecutive scheduled runs ({', '.join(failed_window)}): "
        f"{'; '.join(details)}."
    )


def fetch_facility_history(
    client: ShipBobClient, facility_id: int, from_iso: str, to_iso: str
) -> List[Dict]:
    """Every event at one building in [from_iso, to_iso], following the cursor to the end.

    Raises rather than returning a partial history: a truncated pull would look the
    same as a quiet week, and the missing events age out of ShipBob for good.
    """
    url = f"{client.inventory_base}/inventory/history:query"
    body = {
        "facility_id": int(facility_id),
        "start_date": f"{from_iso}T00:00:00.000Z",
        "end_date": f"{to_iso}T23:59:59.999Z",
    }
    events: List[Dict] = []
    cursor: Optional[str] = None
    for _ in range(HISTORY_MAX_PAGES):
        response = client._billing_post(
            url,
            json_body=body,
            params={"cursor": cursor} if cursor else None,
            retry_statuses=HISTORY_RETRYABLE_STATUS_CODES,
        )
        if not response.ok:
            logger.error(
                "inventory/history:query facility=%s HTTP %s - %s",
                facility_id,
                response.status_code,
                response.text[:500],
            )
            response.raise_for_status()
        data = response.json() or {}
        items = [x for x in (data.get("data") or []) if isinstance(x, dict)]
        events.extend(items)

        raw_next = data.get("next")
        next_cursor = client._cursor_from_inventory_history_next(raw_next)
        if not next_cursor:
            if isinstance(raw_next, str) and raw_next.strip():
                raise RuntimeError(
                    f"inventory/history:query facility={facility_id} returned a next "
                    f"link without a cursor ({raw_next!r}) after {len(events)} "
                    "event(s). Refusing to land a partial history."
                )
            if len(items) >= HISTORY_PAGE_SIZE:
                logger.info(
                    "inventory/history:query facility=%s ended on a full page "
                    "(%s items, %s total event(s)) with no next cursor.",
                    facility_id,
                    len(items),
                    len(events),
                )
            return events
        if next_cursor == cursor:
            raise RuntimeError(
                f"inventory/history:query facility={facility_id} returned the same "
                f"cursor twice after {len(events)} event(s). Refusing to land a "
                "partial history."
            )
        cursor = next_cursor
    raise RuntimeError(
        f"inventory/history:query facility={facility_id} hit the {HISTORY_MAX_PAGES}-"
        f"page cap with {len(events)} event(s) and a live cursor. Refusing to land a "
        "partial history; raise HISTORY_MAX_PAGES or narrow the window."
    )


def load_raw_inventory_history_events_group(
    user_ids: List[str] = (),
    from_iso: str = "",
    to_iso: str = "",
    run_ts: str = "",
    known_facilities: Optional[Dict[str, List[int]]] = None,
) -> pd.DataFrame:
    """Fetch one group of brands' events at every building they use, as raw rows.

    A brand with no buildings at all is skipped and logged: it has no inventory at
    ShipBob, so there is nothing to be stale about. Every other brand is also read at
    the hub (HUB_FACILITY_IDS). Any API failure fails the group.
    """
    brands_pats = fetch_brands_pat()
    known_facilities = known_facilities or {}

    all_rows: List[dict] = []
    n_missing_total = 0
    no_buildings: List[str] = []
    for user_id in user_ids:
        token = brands_pats.get(user_id) or brands_pats.get(str(user_id))
        if token is None:
            raise ValueError(
                f"User ID {user_id} not found in any of the Shipbob connections."
            )
        client = ShipBobClient(pat=token, base_url=SHIPBOB_HOST)
        # Active and inactive items are listed separately; a building holding only
        # inactive items still has history to land.
        facility_ids = (
            facility_ids_from_inventory_levels(client.get_inventory_levels_by_fc())
            | facility_ids_from_inventory_levels(
                client.get_inventory_levels_by_fc(is_active=False)
            )
            | set(known_facilities.get(str(user_id), []))
        )
        if not facility_ids:
            no_buildings.append(str(user_id))
            continue
        facility_ids |= HUB_FACILITY_IDS

        events: List[Dict] = []
        for facility_id in sorted(facility_ids):
            events.extend(fetch_facility_history(client, facility_id, from_iso, to_iso))
        rows, n_missing = raw_inventory_history_rows(
            events, user_id=str(user_id), inserted_at=run_ts
        )
        logger.info(
            "Brand %s: %s event(s) across building(s) %s",
            user_id,
            len(rows),
            sorted(facility_ids),
        )
        all_rows.extend(rows)
        n_missing_total += n_missing

    if no_buildings:
        logger.warning(
            "%s of %s brand(s) in this group have no ShipBob building and were "
            "skipped: %s.",
            len(no_buildings),
            len(user_ids),
            no_buildings,
        )
    if n_missing_total:
        raise RuntimeError(
            f"{n_missing_total} inventory history event(s) arrived without an "
            "inventory_audit_event_id — failing rather than silently dropping them. "
            "It is the upsert key. Investigate before rerunning."
        )
    if not all_rows:
        raise AirflowSkipException(
            f"No inventory history events for {from_iso}..{to_iso} in this brand group."
        )
    return pd.DataFrame(all_rows)
