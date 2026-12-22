"""Raw landing rows and building discovery for shipbob_ingest_inventory_history_events.

Typed columns are produced by SQL over RAW_PAYLOAD — see
sql/rebuild_inventory_history_events_from_raw.sql.
"""

import json
from typing import Any, Dict, Iterable, List, Optional, Set, Tuple

from dags.value.ingest.shipbob.utils.flatteners import _normalize_keys_shallow


def _event_id_value(event: Dict[str, Any]) -> Optional[str]:
    if not isinstance(event, dict):
        return None
    raw = event.get("inventory_audit_event_id")
    if raw is None:
        return None
    value = str(raw).strip()
    return value or None


def raw_inventory_history_rows(
    events: List[Dict],
    *,
    user_id: str,
    inserted_at: str,
) -> Tuple[List[Dict], int]:
    """One row per inventory_audit_event_id; the full event stays in RAW_PAYLOAD.

    Returns (rows, n_missing_event_id). A transfer between buildings is returned by
    both buildings' queries under the same event id, so rows are deduplicated here:
    the upsert's MERGE cannot take two source rows for one key.
    """
    by_id: Dict[str, Dict] = {}
    n_missing = 0
    for event in events or []:
        event_id = _event_id_value(event)
        if event_id is None:
            n_missing += 1
            continue
        by_id[event_id] = {
            "user_id": str(user_id),
            "inventory_audit_event_id": event_id,
            "raw_payload": json.dumps(_normalize_keys_shallow(event), default=str),
            "_inserted_at": inserted_at,
        }
    return list(by_id.values()), n_missing


def facility_ids_from_inventory_levels(items: Iterable[Dict]) -> Set[int]:
    """Building ids from GET /2026-07/inventory-level/locations items.

    The endpoint keeps listing a building at zero on-hand after an item sells through,
    so it covers buildings the brand has shipped from recently, not only ones it
    currently stocks. The receiving hub is the exception: it is listed only while a
    receiving order is on its way (see HUB_FACILITY_IDS in the tasks module).
    """
    ids: Set[int] = set()
    for item in items or []:
        if not isinstance(item, dict):
            continue
        for location in item.get("locations") or []:
            if not isinstance(location, dict):
                continue
            location_id = location.get("location_id")
            if location_id is None:
                continue
            try:
                ids.add(int(location_id))
            except (TypeError, ValueError):
                continue
    return ids
