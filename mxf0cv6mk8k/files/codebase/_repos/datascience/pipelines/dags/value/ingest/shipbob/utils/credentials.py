"""Per-brand ShipBob PATs for the value ingest DAGs.

Moved from dags/analytics_platform/vendor_metadata/shipbob/utils.py: the credential
loading only. The tokens are too long for a single Airflow connection, so they are
split across several and recombined here.
"""

from __future__ import annotations

from airflow.hooks.base import BaseHook

CRED_CONNECTIONS = [
    "shipbob_default_1",
    "shipbob_default_2",
    "shipbob_default_3",
    "shipbob_default_4",
]

_brands_pat_cache: dict[str, str] | None = None


def fetch_brands_pat() -> dict[str, str]:
    """ShipBob PATs keyed by brand user id (plus the account ``default``), merged
    across CRED_CONNECTIONS with later connections winning; cached per process."""
    global _brands_pat_cache
    if _brands_pat_cache is not None:
        return _brands_pat_cache

    final_pats: dict[str, str] = {}
    for conn_id in CRED_CONNECTIONS:
        shipbob_conn = BaseHook.get_connection(conn_id).extra_dejson or {}
        final_pats.update(shipbob_conn)

    _brands_pat_cache = final_pats
    return final_pats
