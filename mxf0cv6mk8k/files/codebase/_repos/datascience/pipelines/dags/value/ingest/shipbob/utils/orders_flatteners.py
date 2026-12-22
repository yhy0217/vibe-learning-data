"""Raw landing rows for shipbob_ingest_orders.

Typed columns are produced by SQL over RAW_PAYLOAD — see
sql/rebuild_orders_from_raw.sql, sql/rebuild_shipments_from_raw.sql and
sql/rebuild_shipment_line_items_from_raw.sql.
"""

import json
from typing import Any, Dict, List, Optional, Tuple

from dags.value.ingest.shipbob.utils.flatteners import _normalize_keys_shallow


def _order_id_value(order: Dict[str, Any]) -> Optional[str]:
    if not isinstance(order, dict):
        return None
    raw = order.get("id")
    if raw is None:
        return None
    value = str(raw).strip()
    return value or None


def raw_order_rows(
    orders: List[Dict],
    *,
    user_id: str,
    inserted_at: str,
) -> Tuple[List[Dict], int]:
    """One row per GET /2025-07/order record; shipments stay nested in RAW_PAYLOAD.

    Returns (rows, n_missing_order_id). Rows without an order_id are excluded; the
    caller decides whether to fail. ShipBobClient.get_orders passes id-less orders
    through rather than dropping them, and ORDER_ID is half the upsert key, so this
    count must not be ignored.
    """
    rows = []
    n_missing = 0
    for order in orders or []:
        order_id = _order_id_value(order)
        if order_id is None:
            n_missing += 1
            continue
        rows.append(
            {
                "user_id": str(user_id),
                "order_id": order_id,
                "raw_payload": json.dumps(_normalize_keys_shallow(order), default=str),
                "_inserted_at": inserted_at,
            }
        )
    return rows, n_missing


def brand_groups(user_ids: List[str], n_groups: int) -> List[List[str]]:
    """Split brands into at most n_groups round-robin batches.

    Round-robin rather than contiguous chunks: brand order is effectively arbitrary
    but brand size is very uneven, so contiguous chunks risk landing several large
    brands in one group and gating the whole run on it.
    """
    if n_groups < 1:
        raise ValueError(f"n_groups must be >= 1, got {n_groups}")
    groups: List[List[str]] = [[] for _ in range(min(n_groups, len(user_ids) or 1))]
    for i, user_id in enumerate(user_ids):
        groups[i % len(groups)].append(user_id)
    return [g for g in groups if g]
