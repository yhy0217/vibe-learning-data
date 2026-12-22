"""Raw landing rows for the boxes chain of shipbob_ingest_warehouse_receiving_orders.

Typed columns are produced by SQL over RAW_PAYLOAD — see
sql/rebuild_warehouse_receiving_order_boxes_from_raw.sql and
sql/rebuild_warehouse_receiving_order_box_items_from_raw.sql.
"""

import json
from typing import Any, Dict, List, Optional, Tuple

from dags.value.ingest.shipbob.utils.flatteners import _normalize_keys_shallow


def _box_id_value(box: Dict[str, Any]) -> Optional[str]:
    if not isinstance(box, dict):
        return None
    raw = box.get("box_id")
    if raw is None:
        return None
    value = str(raw).strip()
    return value or None


def raw_warehouse_receiving_order_box_rows(
    boxes: List[Dict],
    *,
    user_id: str,
    wro_id: str,
    inserted_at: str,
) -> Tuple[List[Dict], int]:
    """One row per GET /receiving/{id}/boxes record; `box_items` stay nested in
    RAW_PAYLOAD.

    Returns (rows, n_missing_box_id). Rows without a box id are excluded; the caller
    decides whether to fail. BOX_ID is a third of the upsert key, so this count must
    not be ignored.
    """
    rows = []
    n_missing = 0
    for box in boxes or []:
        box_id = _box_id_value(box)
        if box_id is None:
            n_missing += 1
            continue
        rows.append(
            {
                "user_id": str(user_id),
                "wro_id": str(wro_id),
                "box_id": box_id,
                "raw_payload": json.dumps(_normalize_keys_shallow(box), default=str),
                "_inserted_at": inserted_at,
            }
        )
    return rows, n_missing
