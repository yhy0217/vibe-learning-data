"""Raw landing rows for shipbob_ingest_warehouse_receiving_orders.

Typed columns are produced by SQL over RAW_PAYLOAD — see
sql/rebuild_warehouse_receiving_orders_from_raw.sql,
sql/rebuild_warehouse_receiving_order_items_from_raw.sql and
sql/rebuild_warehouse_receiving_order_status_history_from_raw.sql.
"""

import json
from typing import Any, Dict, List, Optional, Tuple

from dags.value.ingest.shipbob.utils.flatteners import _normalize_keys_shallow


def _wro_id_value(wro: Dict[str, Any]) -> Optional[str]:
    if not isinstance(wro, dict):
        return None
    raw = wro.get("id")
    if raw is None:
        return None
    value = str(raw).strip()
    return value or None


def raw_warehouse_receiving_order_rows(
    wros: List[Dict],
    *,
    user_id: str,
    inserted_at: str,
) -> Tuple[List[Dict], int]:
    """One row per GET /receiving record; items and status history stay nested in
    RAW_PAYLOAD.

    Returns (rows, n_missing_wro_id). Rows without an id are excluded; the caller
    decides whether to fail. WRO_ID is half the upsert key, so this count must not be
    ignored.
    """
    rows = []
    n_missing = 0
    for wro in wros or []:
        wro_id = _wro_id_value(wro)
        if wro_id is None:
            n_missing += 1
            continue
        rows.append(
            {
                "user_id": str(user_id),
                "wro_id": wro_id,
                "raw_payload": json.dumps(_normalize_keys_shallow(wro), default=str),
                "_inserted_at": inserted_at,
            }
        )
    return rows, n_missing
