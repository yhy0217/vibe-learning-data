"""Build raw landing rows for shipbob_ingest_invoices from Shipbob Billing API responses.

Structured (typed) tables are populated by SQL that parses RAW_PAYLOAD, not by Python
here — see sql/upsert_invoices_from_raw.sql / upsert_invoice_transactions_from_raw.sql.
Top-level keys are normalized to snake_case before landing so that SQL can address a
field by one name regardless of which casing Shipbob used on a given response.
"""

import json
import re
from datetime import date
from typing import Any, Dict, List, Optional

from dags.value.ingest.shipbob.utils.shipbob_client import (
    _row_invoice_id_value,
    _transaction_row_id,
)

_CAMEL_BOUNDARY = re.compile(r"(?<!^)(?=[A-Z])")


def _snake_case(key: str) -> str:
    return _CAMEL_BOUNDARY.sub("_", key).lower()


def _normalize_keys_shallow(record: Dict[str, Any]) -> Dict[str, Any]:
    """Snake_case the top-level keys of one API record; leave nested values untouched."""
    return {_snake_case(k): v for k, v in record.items()}


def raw_invoice_rows(
    raw_invoices: List[Dict],
    *,
    window_start: str,
    window_end: str,
    inserted_at: str,
) -> "tuple[List[Dict], int]":
    """Returns (rows, n_missing_invoice_id). Rows missing an invoice_id are excluded
    from the return value — the caller decides whether to fail the task."""
    rows = []
    n_missing = 0
    for inv in raw_invoices or []:
        invoice_id = _row_invoice_id_value(inv)
        if invoice_id is None:
            n_missing += 1
            continue
        rows.append(
            {
                "invoice_id": invoice_id,
                "raw_payload": json.dumps(_normalize_keys_shallow(inv), default=str),
                "_inserted_at": inserted_at,
                "_source_window_start": window_start,
                "_source_window_end": window_end,
            }
        )
    return rows, n_missing


def _txn_charge_date(txn: Dict[str, Any]) -> Optional[str]:
    """Charge date on a transaction row (snake_case / camelCase / PascalCase), as a
    validated YYYY-MM-DD string, or None if absent/unparseable. A present-but-falsy
    value (e.g. "") or a non-ISO value is treated the same as missing, rather than
    risking a silent lexicographic mis-comparison against the window bound."""
    if not isinstance(txn, dict):
        return None
    for key in ("charge_date", "chargeDate", "ChargeDate"):
        val = txn.get(key)
        if not val:
            continue
        candidate = str(val)[:10]
        try:
            date.fromisoformat(candidate)
        except ValueError:
            continue
        return candidate
    return None


def raw_transaction_rows(
    raw_transactions: List[Dict],
    invoice_id: str,
    *,
    window_start: str,
    window_end: str,
    inserted_at: str,
) -> "tuple[List[Dict], int, int]":
    """Returns (rows, n_missing_id, n_missing_charge_date). Rows missing a
    transaction_id or a valid charge_date are excluded from the return value — the
    caller decides whether to fail the task. The two counts are kept separate so a
    failure can name which one actually happened, rather than always blaming
    transaction_id.

    The Billing API's from_date lookback is deliberately wider than window_start (see
    BILLING_TXN_QUERY_FROM_DATE_LOOKBACK_DAYS in shipbob_client.py) so that
    older-charge-date lines belonging to an in-window invoice still come back — once
    GET /invoices returns an invoice, all of its lines belong to it, so only rows
    charged after window_end are dropped here (to_date isn't sent on the wire at all).
    That drop is expected on every run, not an error; a missing/invalid charge_date is.
    """
    rows = []
    n_missing_id = 0
    n_missing_charge_date = 0
    for txn in raw_transactions or []:
        transaction_id: Optional[str] = _transaction_row_id(txn) or None
        if not transaction_id:
            n_missing_id += 1
            continue
        charge_date = _txn_charge_date(txn)
        if charge_date is None:
            n_missing_charge_date += 1
            continue
        if charge_date > window_end:
            continue
        rows.append(
            {
                "invoice_id": str(invoice_id),
                "transaction_id": transaction_id,
                "raw_payload": json.dumps(_normalize_keys_shallow(txn), default=str),
                "_inserted_at": inserted_at,
                "_source_window_start": window_start,
                "_source_window_end": window_end,
            }
        )
    return rows, n_missing_id, n_missing_charge_date
