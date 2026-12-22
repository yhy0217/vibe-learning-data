"""Shared task callables and operator wiring for Shipbob invoice ingestion.

shipbob_ingest_invoices (daily, rolling 7-day window) builds its task chain from
here. The seam exists so a one-off backfill DAG can reuse the identical chain over a
different window instead of duplicating the ingest — the 2025-06..2026-09 history
backfill did exactly that. A caller supplies the window it resolves and the as-of
date the reconciliation check clamps to; everything below that is shared.

See docs/how-to/backfill-a-shipbob-invoice-window.md for the backfill recipe.
"""

from datetime import date, datetime, timedelta, timezone
from pathlib import Path

import pandas as pd
from dags.value.ingest.shipbob.utils.credentials import fetch_brands_pat
from dags.value.ingest.shipbob.utils.flatteners import (
    raw_invoice_rows,
    raw_transaction_rows,
)
from dags.value.ingest.shipbob.utils.shipbob_client import (
    SHIPBOB_HOST,
    ShipBobClient,
    _row_invoice_id_value,
)
from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.upsert import (
    SnowflakeUpsertTableFromPandasDataFrameOperator,
    SnowflakeUpsertTableOperator,
)
from include.config.constants import HEAVYWEIGHT_QUEUE

from airflow.providers.standard.operators.python import PythonOperator
from airflow.sdk import get_current_context
from airflow.sdk.exceptions import AirflowSkipException

SHIPBOB_SCHEMA = "raw_shipbob"
LOOKBACK_DAYS = 7
DAG_DIR = Path(__file__).resolve().parents[1]
CONTRACT_DIR = DAG_DIR / "checks"
SQL_DIR = DAG_DIR / "sql"

RUN_TS_KWARGS = {"run_ts": "{{ ts }}"}


def build_default_args(*, retry_delay: timedelta) -> dict:
    return {
        "depends_on_past": False,
        "department": "Finance",
        "pillar": "Value",
        "pod": "Fulfillment",
        "owner": "derek.dai",
        "on_failure_callback": SlackNotifier(
            channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]
        ),
        "retries": 2,
        "retry_delay": retry_delay,
        "queue": HEAVYWEIGHT_QUEUE,
    }


def _nonempty(val):
    s = str(val).strip() if val is not None else ""
    return s or None


def _resolve_window(start_kw: str, end_kw: str, **context) -> tuple[str, str]:
    """Return (from_iso, to_iso), both validated YYYY-MM-DD dates.

    Precedence is dag_run.conf, then DAG params, then the templated kwargs the DAG
    passed in (the rolling default for the daily DAG, the run's data interval for the
    backfill DAG). If none of those resolve, fall back to a 7-day window ending
    yesterday UTC.

    Validating here (rather than passing conf/params through as-is) means every
    downstream consumer — the Shipbob API calls and the reconciliation check SQL —
    only ever sees a well-formed date, closing off malformed dag_run.conf values as
    a SQL-injection vector before they reach any query text.
    """
    dag_run = context.get("dag_run")
    conf = (getattr(dag_run, "conf", None) or {}) if dag_run else {}
    params = context.get("params") or {}
    start = (
        _nonempty(conf.get("start"))
        or _nonempty(params.get("start"))
        or _nonempty(start_kw)
    )
    end = (
        _nonempty(conf.get("end")) or _nonempty(params.get("end")) or _nonempty(end_kw)
    )
    today_utc = datetime.now(timezone.utc).date()

    yesterday_utc = today_utc - timedelta(days=1)

    if start and end:
        from_iso, to_iso = start[:10], end[:10]
    elif start:
        # Ends yesterday, not today, for the same reason the no-args default does:
        # invoices aren't reliably complete until ~6h after generation.
        from_iso, to_iso = start[:10], yesterday_utc.isoformat()
    elif end:
        from_iso, to_iso = end[:10], end[:10]
    else:
        from_day = yesterday_utc - timedelta(days=LOOKBACK_DAYS - 1)
        from_iso, to_iso = from_day.isoformat(), yesterday_utc.isoformat()

    try:
        date.fromisoformat(from_iso)
        date.fromisoformat(to_iso)
    except ValueError as e:
        raise ValueError(
            f"Invalid start/end window ({from_iso!r}, {to_iso!r}): must be YYYY-MM-DD."
        ) from e
    if from_iso > to_iso:
        raise ValueError(
            f"Invalid start/end window: from_iso ({from_iso!r}) is after to_iso "
            f"({to_iso!r})."
        )
    return from_iso, to_iso


def _from_raw_sql(filename: str, *, as_of_sql: str = "'{{ ds }}'::date") -> str:
    """Read sql/<filename>, substituting the resolved schema name and as-of date.

    Done in Python rather than via an operator `params=` override so this doesn't
    collide with whatever params the Upsert operator injects for its own create_sql
    templating (e.g. `params.table`).

    `as_of_sql` is a SQL expression, never user input — each DAG passes one of two
    literals defined in its own module — so it is safe to interpolate into query text.
    """
    with open(SQL_DIR / filename) as f:
        return (
            f.read()
            .replace("__SCHEMA__", SHIPBOB_SCHEMA)
            .replace("__AS_OF__", as_of_sql)
        )


def _client() -> ShipBobClient:
    token = fetch_brands_pat().get("default")
    if not token:
        raise ValueError(
            "No Shipbob credentials: set connection extra['default'] to PAT."
        )
    return ShipBobClient(pat=token, base_url=SHIPBOB_HOST)


def fetch_invoices(start="", end="", **context) -> dict:
    """Fetch the invoice list once per run. Both raw-load tasks read this same
    snapshot via XCom instead of each independently calling get_invoices() — otherwise
    the two branches could derive from different API snapshots if the invoice list
    changes between calls.

    Validates every invoice has a recognized ID here, once, rather than in each
    downstream branch: that way a malformed invoice fails the whole run atomically
    instead of load_raw_invoices hard-failing while load_raw_invoice_transactions
    silently skips it and lands the rest, leaving the two tables out of sync.
    """
    from_iso, to_iso = _resolve_window(start, end, **context)
    invoices = _client().get_invoices(from_iso, to_iso)
    n_missing = sum(1 for inv in invoices if _row_invoice_id_value(inv) is None)
    if n_missing:
        raise RuntimeError(
            f"{n_missing} invoice(s) arrived without a recognized invoice_id — failing "
            "rather than silently dropping them. Investigate before rerunning."
        )
    return {"from_iso": from_iso, "to_iso": to_iso, "invoices": invoices}


def load_raw_invoices(run_ts=""):
    # df_callable is invoked as df_callable(**df_callable_kwargs) with no Airflow
    # context merged in, so the running task's context is fetched explicitly here.
    snapshot = get_current_context()["ti"].xcom_pull(task_ids="fetch_invoices")
    from_iso, to_iso, invoices = (
        snapshot["from_iso"],
        snapshot["to_iso"],
        snapshot["invoices"],
    )
    # fetch_invoices already validated every invoice has a recognized ID.
    rows, _ = raw_invoice_rows(
        invoices, window_start=from_iso, window_end=to_iso, inserted_at=run_ts
    )
    if not rows:
        raise AirflowSkipException("No invoices found for this date range.")
    return pd.DataFrame(rows)


def load_raw_invoice_transactions(run_ts=""):
    snapshot = get_current_context()["ti"].xcom_pull(task_ids="fetch_invoices")
    from_iso, to_iso, invoices = (
        snapshot["from_iso"],
        snapshot["to_iso"],
        snapshot["invoices"],
    )
    client = _client()
    # fetch_invoices already validated every invoice has a recognized ID.
    invoice_ids = [_row_invoice_id_value(inv) for inv in invoices]
    if not invoice_ids:
        raise AirflowSkipException(
            "No invoices in this date range; skipping transaction load."
        )

    all_rows = []
    n_missing_id = 0
    n_missing_charge_date = 0
    for iid in invoice_ids:
        txns = client.get_transactions_by_invoice_id(
            iid, from_date_iso=from_iso, to_date_iso=to_iso
        )
        rows, missing_id, missing_charge_date = raw_transaction_rows(
            txns, iid, window_start=from_iso, window_end=to_iso, inserted_at=run_ts
        )
        all_rows.extend(rows)
        n_missing_id += missing_id
        n_missing_charge_date += missing_charge_date

    if n_missing_id or n_missing_charge_date:
        raise RuntimeError(
            f"{n_missing_id} transaction(s) missing a transaction_id and "
            f"{n_missing_charge_date} with a missing/unparseable charge_date — "
            "failing rather than manufacturing or silently dropping either. "
            "Investigate before rerunning."
        )
    if not all_rows:
        raise AirflowSkipException("No transactions found for this date range.")
    return pd.DataFrame(all_rows)


def build_invoice_ingest_tasks(*, window_kwargs: dict, as_of_sql: str) -> None:
    """Wire the full fetch -> raw -> structured -> check chain into the active DAG.

    `window_kwargs` supplies the templated start/end that `_resolve_window` falls back
    to; `as_of_sql` is the date expression the reconciliation check clamps to.
    """
    fetch_invoices_task = PythonOperator(  # noqa: AIR001
        task_id="fetch_invoices",
        python_callable=fetch_invoices,
        op_kwargs=window_kwargs,
    )

    load_raw_invoices_task = SnowflakeUpsertTableFromPandasDataFrameOperator(
        task_id="load_raw_invoices",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_raw_invoices",
        create_sql="sql/create_raw_invoices.sql",
        id_cols=["invoice_id"],
        df_callable=load_raw_invoices,
        df_callable_kwargs=RUN_TS_KWARGS,
    )

    contract_raw_invoices = SnowflakeTableContractOperator(
        task_id="contract_raw_invoices",
        contract_file_location=f"{CONTRACT_DIR}/raw_invoices_contract.yaml",
    )

    upsert_invoices = SnowflakeUpsertTableOperator(
        task_id="upsert_invoices",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_invoices",
        create_sql="sql/create_invoices.sql",
        sql=_from_raw_sql("upsert_invoices_from_raw.sql"),
        id_cols=["invoice_id"],
        alter_target_table_schema=True,
    )

    contract_invoices = SnowflakeTableContractOperator(
        task_id="contract_invoices",
        contract_file_location=f"{CONTRACT_DIR}/invoices_contract.yaml",
    )

    load_raw_invoice_transactions_task = (
        SnowflakeUpsertTableFromPandasDataFrameOperator(
            task_id="load_raw_invoice_transactions",
            schema_name=SHIPBOB_SCHEMA,
            table_name="shipbob_raw_invoice_transactions",
            create_sql="sql/create_raw_invoice_transactions.sql",
            id_cols=["invoice_id", "transaction_id"],
            df_callable=load_raw_invoice_transactions,
            df_callable_kwargs=RUN_TS_KWARGS,
        )
    )

    contract_raw_invoice_transactions = SnowflakeTableContractOperator(
        task_id="contract_raw_invoice_transactions",
        contract_file_location=f"{CONTRACT_DIR}/raw_invoice_transactions_contract.yaml",
    )

    upsert_invoice_transactions = SnowflakeUpsertTableOperator(
        task_id="upsert_invoice_transactions",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_invoice_transactions",
        create_sql="sql/create_invoice_transactions.sql",
        sql=_from_raw_sql("upsert_invoice_transactions_from_raw.sql"),
        id_cols=["invoice_id", "transaction_id"],
        alter_target_table_schema=True,
    )

    contract_invoice_transactions = SnowflakeTableContractOperator(
        task_id="contract_invoice_transactions",
        contract_file_location=f"{CONTRACT_DIR}/invoice_transactions_contract.yaml",
    )

    check_invoice_amounts = SnowflakeSQLCheckOperator(
        task_id="invoices__amount_matches_transactions",
        sql=_from_raw_sql(
            "checks/invoices__amount_matches_transactions.sql", as_of_sql=as_of_sql
        ),
    )

    check_transaction_id_unique = SnowflakeSQLCheckOperator(
        task_id="transactions__transaction_id_is_unique",
        sql=_from_raw_sql("checks/transactions__transaction_id_is_unique.sql"),
    )

    check_transaction_id_not_null = SnowflakeSQLCheckOperator(
        task_id="transactions__transaction_id_not_null",
        sql=_from_raw_sql("checks/transactions__transaction_id_not_null.sql"),
    )

    (
        fetch_invoices_task
        >> load_raw_invoices_task
        >> contract_raw_invoices
        >> upsert_invoices
        >> contract_invoices
    )
    (
        fetch_invoices_task
        >> load_raw_invoice_transactions_task
        >> contract_raw_invoice_transactions
        >> upsert_invoice_transactions
        >> contract_invoice_transactions
    )
    [contract_invoices, contract_invoice_transactions] >> check_invoice_amounts
    contract_invoice_transactions >> check_transaction_id_unique
    contract_invoice_transactions >> check_transaction_id_not_null
