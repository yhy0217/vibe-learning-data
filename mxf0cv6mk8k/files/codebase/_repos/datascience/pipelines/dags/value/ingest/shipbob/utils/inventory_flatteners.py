"""Raw landing rows for shipbob_ingest_inventory.

Typed columns are produced by SQL over RAW_PAYLOAD — see
sql/rebuild_inventory_from_raw.sql and sql/rebuild_product_variants_from_raw.sql.
"""

import json
from typing import Any, Dict, List, Optional, Tuple

from dags.value.ingest.shipbob.utils.flatteners import _normalize_keys_shallow


def _id_value(record: Dict[str, Any], key: str) -> Optional[str]:
    if not isinstance(record, dict):
        return None
    raw = record.get(key)
    if raw is None:
        return None
    value = str(raw).strip()
    return value or None


def _raw_rows(
    records: List[Dict],
    *,
    id_key: str,
    id_column: str,
    inserted_at: str,
) -> Tuple[List[Dict], int]:
    """Returns (rows, n_missing_id). Rows without an id are excluded; the caller
    decides whether to fail."""
    rows = []
    n_missing = 0
    for record in records or []:
        record_id = _id_value(record, id_key)
        if record_id is None:
            n_missing += 1
            continue
        rows.append(
            {
                id_column: record_id,
                "raw_payload": json.dumps(_normalize_keys_shallow(record), default=str),
                "_inserted_at": inserted_at,
            }
        )
    return rows, n_missing


def raw_inventory_rows(
    items: List[Dict], *, inserted_at: str
) -> Tuple[List[Dict], int]:
    """One row per GET /2026-07/inventory item."""
    return _raw_rows(
        items, id_key="inventory_id", id_column="inventory_id", inserted_at=inserted_at
    )


def raw_product_rows(
    products: List[Dict], *, inserted_at: str
) -> Tuple[List[Dict], int]:
    """One row per GET /2026-07/product record; variants stay nested in RAW_PAYLOAD."""
    return _raw_rows(
        products, id_key="id", id_column="product_id", inserted_at=inserted_at
    )
