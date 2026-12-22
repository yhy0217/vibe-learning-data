"""Airflow callables for the compared-column tasks of one table.

``build_compare_columns`` talks to Snowflake and produces the XCom payload;
``report_schema_drift`` reads that payload and fails the task on drift. All
decisions are made in ``compare_columns``; this module only does I/O.
"""

from __future__ import annotations

import logging
from collections.abc import Mapping, Sequence
from typing import Any

from dags.shipping_service_migration.utils.compare_columns import (
    missing_key_columns,
    parse_describe_rows,
    resolve_compare_columns,
    schema_drift_message,
)
from faireflow.hooks.snowflake import SnowflakeHookFaire

from airflow.sdk.exceptions import AirflowFailException

logger = logging.getLogger("airflow.task")

BUILD_COLUMNS_TASK_ID = "build_compare_columns"


def column_task_id(table_name: str) -> str:
    """Full task id of ``build_compare_columns`` inside the table's TaskGroup.

    Used for ``ti.xcom_pull(task_ids=...)`` in the fill SQL and the drift check.

    Example:
        column_task_id("shipment_trackers") -> "shipment_trackers.build_compare_columns"
    """
    return f"{table_name}.{BUILD_COLUMNS_TASK_ID}"


def _describe(
    hook: SnowflakeHookFaire, database: str, schema: str, table_name: str
) -> dict[str, str]:
    """Run ``DESCRIBE TABLE`` on one replica's table and return ``{column: type}``.

    The qualified name is passed as a bound parameter to ``IDENTIFIER(...)``, never
    pasted into the SQL text. ``DESCRIBE TABLE`` only reads this table's metadata,
    so it is fast.

    Example:
        _describe(hook, "analytics", "production", "shipment_trackers")
        runs:    describe table identifier(%s)
                 with ("analytics.production.shipment_trackers",)
        returns: {"TOKEN": "VARCHAR(16777216)", "ID": "NUMBER(38,0)", ...}
    """
    qualified_name = f"{database}.{schema}.{table_name}"
    return parse_describe_rows(
        hook.get_records("describe table identifier(%s)", parameters=(qualified_name,))
    )


def build_compare_columns(
    *,
    table_name: str,
    database: str,
    source_schema: str,
    target_schema: str,
    exclude_columns: list[str],
    global_excludes: list[str],
    casts: Mapping[str, str],
    type_casts: Mapping[str, str],
    key_columns: Sequence[str] = (),
    **_context: Any,
) -> dict[str, Any]:
    """PythonOperator callable: work out what to compare for one table.

    Describes the source and target tables, resolves the compared columns (see
    ``resolve_compare_columns``), logs a warning for stale ``exclude_columns``
    entries and for compared columns whose declared types differ with no cast, and
    returns the payload that Airflow stores as this task's XCom. The fill SQL
    pulls ``source_row_expr`` / ``target_row_expr`` from it, and
    ``report_schema_drift`` reads the drift lists.

    Args:
        table_name, database: table and Snowflake database (``analytics`` or
            ``staging_analytics``).
        source_schema, target_schema: ``production`` (MySQL) and ``shipping`` (CRDB).
        exclude_columns, casts: the table's entry from ``tables_config.yaml`` (see
            ``tables_config``).
        type_casts: ``DEFAULT_TYPE_CASTS``.
        key_columns: the table's ``join_key`` and ``time_column``; both replicas
            must have each.
        global_excludes: ``GLOBAL_EXCLUDE_COLUMNS``.

    Raises:
        AirflowFailException: the configuration cannot work, so a retry would fail
            the same way: a key column is missing on a replica, no column is
            compared, a cast is unsafe, or CREATED_AT, UPDATED_AT or VERSION exists
            on both replicas but is excluded. Errors from ``DESCRIBE TABLE`` itself
            are not converted and stay retryable.

    Example:
        build_compare_columns(
            table_name="shipment_trackers", database="analytics",
            source_schema="production", target_schema="shipping",
            exclude_columns=[], global_excludes=["_FIVETRAN_DELETED", "_FIVETRAN_SYNCED"],
            casts={}, type_casts={"TIMESTAMP_TZ": "timestamp_ntz"})
        ->  {"compared": ["CREATED_AT", "ID", "STATUS", "UPDATED_AT", "VERSION"],
             "only_on_source": [], "only_on_target": [],
             "unused_excludes": [], "type_differences": [],
             "source_row_expr": "object_construct(...) over src",
             "target_row_expr": "object_construct(...) over tgt"}
    """
    hook = SnowflakeHookFaire(snowflake_conn_id="snowflake_default", database=database)
    source_types = _describe(hook, database, source_schema, table_name)
    target_types = _describe(hook, database, target_schema, table_name)
    missing = missing_key_columns(source_types, target_types, key_columns)
    if missing["source"] or missing["target"]:
        raise AirflowFailException(
            f"{table_name}: key columns missing (join_key / time_column in "
            f"tables_config.yaml): on source {missing['source']}, "
            f"on target {missing['target']}"
        )
    try:
        resolution = resolve_compare_columns(
            source_types,
            target_types,
            exclude_columns=exclude_columns,
            global_excludes=global_excludes,
            casts=casts,
            type_casts=type_casts,
        )
    except ValueError as error:
        raise AirflowFailException(f"{table_name}: {error}") from error
    if resolution.unused_excludes:
        logger.warning(
            "%s: exclude_columns match no column on either replica: %s",
            table_name,
            ", ".join(resolution.unused_excludes),
        )
    if resolution.type_differences:
        logger.warning(
            "%s: compared columns with differing declared types and no cast "
            "reconciling them (a wrong cast mismatches every row; add a casts entry "
            "in tables_config.yaml if the values are equal): %s",
            table_name,
            "; ".join(resolution.type_differences),
        )
    return resolution.to_xcom()


def report_schema_drift(*, table_name: str, **context: Any) -> None:
    """PythonOperator callable behind the ``check_schema_drift`` task.

    Reads ``build_compare_columns``'s XCom and fails the task on column drift: a
    non-excluded column on only one replica. The DAG's failure callback then posts the
    Slack alert. The task sits between ``build_compare_columns`` and
    ``insert_mismatch_data``, so drift stops the table's row comparison (and, on the
    backfill DAGs, its drift CSV) until the schemas match or the YAML is updated.
    ``retries=0``, so the alert is not resent on retry.

    Raises:
        AirflowFailException: with the ``schema_drift_message`` text.

    Example:
        XCom has only_on_target == ["NEW_CRDB_COLUMN"]
        -> AirflowFailException("shipment_trackers: columns not compared (only on
           target (CRDB): NEW_CRDB_COLUMN). Sync the schemas or update the table in
           tables_config.yaml.")
        XCom has no drift -> returns None; the task succeeds.
    """
    resolution = context["ti"].xcom_pull(task_ids=column_task_id(table_name))
    message = schema_drift_message(table_name, resolution)
    if message is not None:
        raise AirflowFailException(message)
