"""Build shipping service migration validation DAGs.

Four thin DAG modules call ``build_shipping_migration_validation_dag`` so schedule,
ownership, and TaskGroup wiring live in one place.
"""

import re
from datetime import datetime
from pathlib import Path
from typing import Optional, Sequence, Union

from dags.shipping_service_migration.utils.compare_column_tasks import (
    BUILD_COLUMNS_TASK_ID,
    build_compare_columns,
    column_task_id,
    report_schema_drift,
)
from dags.shipping_service_migration.utils.drift_export_tables import (
    DRIFT_CSV_PREFIX,
    DRIFT_IDS_TABLE,
    MISMATCH_SCHEMA,
    SET_EXPORT_TIMESTAMP_TASK_ID,
    STALE_SOURCE,
    csv_object_key,
    csv_unload_operator_options,
    drift_export,
    drift_s3_destination,
    export_timestamp,
    filename_ts_to_ds,
    mismatch_table_name,
    render_current_run_fill_sql,
    render_unload_sql,
    require_audit_schema,
    require_audit_table,
    require_export_table,
    require_hour_offset,
)
from dags.shipping_service_migration.utils.fill_template import template_replacements
from dags.shipping_service_migration.utils.tables_config import (
    DEFAULT_TYPE_CASTS,
    GLOBAL_EXCLUDE_COLUMNS,
    TABLES,
)
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.s3 import SnowflakeSQLToS3Operator
from faireflow.operators.snowflake.table.amend import SnowflakeAmendTableOperator
from faireflow.notifiers.slack import SlackNotifier
from faireflow.utils.dag import faire_dag

from airflow.providers.standard.operators.python import (
    PythonOperator,
    ShortCircuitOperator,
)
from airflow.sdk import DAG, TaskGroup

# Weekly Monday 00:00 UTC. Used by both backfill DAG modules.
BACKFILL_SCHEDULE_INTERVAL = "0 0 * * 1"

SCHEMA_NAME = "etl"
AUDIT_PREFIX = "shipping"
OWNER = "darius.rezaei"
ALERT_CHANNEL = "#pod-value-platform-alerts"
SOURCE_SCHEMA = "production"
TARGET_SCHEMA = "shipping"

shipping_dag = faire_dag.with_defaults(
    default_task_department="Engineering",
    default_task_pillar="Value",
    default_task_pod="Shipping",
)

# Timestamp overrides are interpolated into SQL. Production has
# dag_run_conf_overrides_params on, so trigger conf can set these strings.
# end_override is on every DAG. start_override is 4h-only (weekly backfill
# bakes the scan start).
_SQL_TIMESTAMP_RE = re.compile(
    r"^\d{4}-\d{2}-\d{2}"
    r"(?:[ T]\d{2}:\d{2}(?::\d{2}(?:\.\d{1,6})?)?(?:Z|[+-]\d{2}:?\d{2})?)?$"
)


def sql_ts(value: object) -> str:
    """Return an ISO timestamp, or '' if unset, for substitution into SQL.

    Raises ValueError on anything else so a quote-breakout conf value fails
    DAG rendering instead of changing fill SQL, fill_condition, or the
    snapshot predicate. Used for ``end_override`` and, on the 4h DAG,
    ``start_override``.
    """
    text = "" if value is None else str(value).strip()
    if text in ("", "None"):
        return ""
    if not _SQL_TIMESTAMP_RE.fullmatch(text):
        raise ValueError(
            f"Invalid timestamp override {text!r}: expected ISO date/time "
            "(YYYY-MM-DD[ HH:MM[:SS]]). Rejected before substitution into SQL."
        )
    return text.replace("T", " ")


_DAG_DIR = Path(__file__).resolve().parent.parent
_TABLE_NAME_PLACEHOLDER = "__TABLE_NAME__"
_DELAY_HOURS_PLACEHOLDER = "__DELAY_HOURS__"
_OVERLAP_HOURS_PLACEHOLDER = "__OVERLAP_HOURS__"
_SCHEMA_PLACEHOLDER = "__SCHEMA_NAME__"
_DATA_MISMATCH_TABLE_PLACEHOLDER = "__DATA_MISMATCH_TABLE__"
_ROW_COUNTS_TABLE_PLACEHOLDER = "__ROW_COUNTS_TABLE__"
_DS_EXPR_PLACEHOLDER = "__DS_EXPR__"
_WINDOW_START_EXPR_PLACEHOLDER = "__WINDOW_START_EXPR__"
_INCLUDE_NULL_TIME_PLACEHOLDER = "__INCLUDE_NULL_TIME__"
_SOURCE_ROW_EXPR_PLACEHOLDER = "__SOURCE_ROW_EXPR__"
_TARGET_ROW_EXPR_PLACEHOLDER = "__TARGET_ROW_EXPR__"
WINDOW_START_JINJA = "{{ params.start_override | sql_ts or data_interval_start }}"
WINDOW_END_JINJA = "{{ params.end_override | sql_ts or data_interval_end }}"
# Compact yyyyMMddHHmmss from set_export_timestamp. Same value as the
# Backfila object-key stamp. Double-quoted task_ids so this can sit inside
# SQL single-quoted literals.
EXPORT_TIMESTAMP_JINJA = (
    '{{ ti.xcom_pull(task_ids="' + SET_EXPORT_TIMESTAMP_TASK_ID + '") }}'
)
# ISO form of the filename stamp for TIMESTAMP_NTZ ds (second precision).
BACKFILL_DS_JINJA = (
    '{{ ti.xcom_pull(task_ids="'
    + SET_EXPORT_TIMESTAMP_TASK_ID
    + '") | filename_ts_to_ds }}'
)
# Baked weekly backfill lower bound (not conf-overridable). Chosen so a
# scheduled Monday run compares every row with a non-null updated_at.
BACKFILL_SCAN_START = sql_ts("2000-01-01")


def row_expr_jinja(table_name: str, key: str) -> str:
    """Jinja pulling a compared-column expression from build_compare_columns."""
    return (
        '{{ ti.xcom_pull(task_ids="'
        + column_task_id(table_name)
        + '")["'
        + key
        + '"] }}'
    )


def _baked_table_name(table_name: str) -> str:
    return require_export_table(table_name)


def _sql_with_baked_table(
    relative_sql_path: str,
    table_name: str,
    extra: dict[str, str] | None = None,
) -> str:
    """Read DAG SQL and bake parse-time identifiers into it.

    Production has ``dag_run_conf_overrides_params`` on, so Jinja ``params.*``
    would take Trigger DAG conf over the factory values. Do not Jinja2-render
    the file — that would eat ``sql_ts`` / ``filename_ts_to_ds`` / data_interval
    templates.
    """
    replacements = {_TABLE_NAME_PLACEHOLDER: _baked_table_name(table_name)}
    if extra:
        replacements.update(extra)
    sql = (_DAG_DIR / relative_sql_path).read_text()
    for token, value in replacements.items():
        if token not in sql:
            raise RuntimeError(f"expected {token} in {relative_sql_path}")
        sql = sql.replace(token, value)
    return sql


def _mismatch_ds_expr(*, is_backfill: bool) -> str:
    """Jinja for this run's mismatch ``ds``.

    4h DAGs write ``ds = start``. Weekly backfill writes the CSV filename
    stamp so a rerun cannot replace an in-flight Backfila file's amend slice.
    Row-count and the zero-tolerance check use the same expression.
    """
    return BACKFILL_DS_JINJA if is_backfill else WINDOW_START_JINJA


def _mismatch_window_tokens(*, is_backfill: bool) -> dict[str, str]:
    """Parse-time ds column and updated_at lower bound for fill SQL.

    4h DAGs keep ``[start - delay - overlap, end - delay)`` and write
    ``ds = start``. Weekly backfill full-scans from ``BACKFILL_SCAN_START``
    and writes ``ds`` as the CSV filename stamp (UTC now, second precision).
    Only the weekly backfill also compares rows whose driving window column
    is NULL; a NULL timestamp never falls inside a 4h window, and re-alerting
    on the same rows every 4h would be noise.
    """
    return {
        _DS_EXPR_PLACEHOLDER: _mismatch_ds_expr(is_backfill=is_backfill),
        _WINDOW_START_EXPR_PLACEHOLDER: (
            BACKFILL_SCAN_START if is_backfill else WINDOW_START_JINJA
        ),
        _INCLUDE_NULL_TIME_PLACEHOLDER: "TRUE" if is_backfill else "FALSE",
    }


def _mismatch_fill_condition(table_name: str, *, is_backfill: bool = False) -> str:
    """Amend predicate: this run's ds (Jinja) and this TaskGroup's table (baked)."""
    baked = _baked_table_name(table_name)
    ds_expr = _mismatch_ds_expr(is_backfill=is_backfill)
    return f"ds = '{ds_expr}' and table_name = '{baked}'"


def _fill_sql_replacements(
    table: dict,
    *,
    lag_replacements: dict[str, str],
    is_backfill: bool,
) -> dict[str, str]:
    """Parse-time tokens for one table's fill SQL.

    ``full_scan`` tables (no usable time column, e.g. static reference data)
    compare the whole table every run, so only ``ds`` is baked. Every other
    table also gets the window, delay and overlap tokens. Every table gets the
    compared-column expressions, which are Jinja resolved from the table's
    ``build_compare_columns`` XCom at run time. A table on the generic fill SQL also
    gets its join key, window column and the code-owned ``stale_db`` fragments.
    """
    window_tokens = _mismatch_window_tokens(is_backfill=is_backfill)
    row_expressions = {
        _SOURCE_ROW_EXPR_PLACEHOLDER: row_expr_jinja(table["name"], "source_row_expr"),
        _TARGET_ROW_EXPR_PLACEHOLDER: row_expr_jinja(table["name"], "target_row_expr"),
    }
    if table.get("full_scan"):
        return {
            _DS_EXPR_PLACEHOLDER: window_tokens[_DS_EXPR_PLACEHOLDER],
            **row_expressions,
        }
    return {
        **lag_replacements,
        **window_tokens,
        **row_expressions,
        **template_replacements(table),
    }


def _lag_sql_replacements(delay_hours: int, overlap_hours: int) -> dict[str, str]:
    return {
        _DELAY_HOURS_PLACEHOLDER: require_hour_offset(delay_hours, kind="delay_hours"),
        _OVERLAP_HOURS_PLACEHOLDER: require_hour_offset(
            overlap_hours, kind="overlap_hours"
        ),
    }


def _selected_tables(
    tables_param: Optional[Union[str, Sequence[str]]],
) -> Optional[set]:
    """Return None to run all tables; otherwise the set of selected names."""
    if tables_param is None or tables_param == "" or tables_param == []:
        return None
    if isinstance(tables_param, str):
        names = [t.strip() for t in tables_param.split(",") if t.strip()]
        return set(names) if names else None
    return set(tables_param)


def _should_run_table(table_name: str, **context) -> bool:
    """Gate for adhoc runs: skip this table unless params.tables selects it.

    Scheduled runs always validate every entry in ``TABLES``. ``params.tables``
    only applies to manual / dataset / backfill-style runs so a sticky or
    mis-set param cannot silently drop tables from the schedule.
    """
    dag_run = context.get("dag_run")
    if dag_run is not None and getattr(dag_run, "run_type", None) == "scheduled":
        return True

    selected = _selected_tables(context["params"].get("tables"))
    if selected is None:
        return True
    return table_name in selected


def build_shipping_migration_validation_dag(
    *,
    env: str,
    database: str,
    is_backfill: bool,
    start_date: datetime,
    schedule: str | None,
    tags: list,
    catchup: bool = False,
    alert_on_failure: bool = False,
) -> DAG:
    name_prefix = (
        f"backfill_{env}_{AUDIT_PREFIX}" if is_backfill else f"{env}_{AUDIT_PREFIX}"
    )
    dag_id = f"{name_prefix}_data_mismatch"
    data_mismatch_table = f"{name_prefix}_data_mismatches"
    mismatch_row_counts_table = f"{name_prefix}_data_mismatch_row_counts"
    # Same 4h lag buffer as the scheduled DAG so weekly CSVs omit rows
    # still in flight to Snowflake. Backfill overlap stays 0 (full scan).
    delay_hours = 4
    overlap_hours = 0 if is_backfill else 8
    audit_schema = require_audit_schema(SCHEMA_NAME)
    audit_mismatch_table = require_audit_table(data_mismatch_table)
    audit_row_counts_table = require_audit_table(mismatch_row_counts_table)
    lag_replacements = _lag_sql_replacements(delay_hours, overlap_hours)
    on_failure_callback = (
        SlackNotifier(channels=[ALERT_CHANNEL]) if alert_on_failure else None
    )

    @shipping_dag(
        dag_id=dag_id,
        default_task_owner=OWNER,
        start_date=start_date,
        schedule=schedule,
        max_active_runs=1,
        catchup=catchup,
        default_task_retries=2,
        default_task_on_failure_callback=on_failure_callback,
        # Optional manual-run overrides. When unset, the run's data_interval is
        # used. Weekly backfill scan start is baked BACKFILL_SCAN_START — it
        # is not a param. end_override still sets the as-of upper bound.
        # ``ds`` is the CSV filename stamp from set_export_timestamp, not the
        # interval end. ``tables`` limits which TaskGroups run on
        # non-scheduled runs only (None / "" = all tables); scheduled runs
        # always run every table. Table names, audit identifiers, lag hours,
        # and the backfill scan start are baked into SQL at parse time. They
        # are not params: production has dag_run_conf_overrides_params on.
        params=(
            {
                "end_override": None,
                "tables": None,
            }
            if is_backfill
            else {
                "start_override": None,
                "end_override": None,
                "tables": None,
            }
        ),
        user_defined_filters={
            "sql_ts": sql_ts,
            "filename_ts_to_ds": filename_ts_to_ds,
        },
        tags=tags,
    )
    def migration_validation_dag():
        set_export_timestamp = None
        s3_bucket = None
        storage_integration = None
        timestamp_template = None
        if is_backfill:
            set_export_timestamp = PythonOperator(
                task_id=SET_EXPORT_TIMESTAMP_TASK_ID,
                python_callable=export_timestamp,
            )
            s3_bucket, storage_integration = drift_s3_destination(env)
            timestamp_template = EXPORT_TIMESTAMP_JINJA

        for table in TABLES:
            table_name = table["name"]
            with TaskGroup(group_id=table_name) as _:
                should_run = ShortCircuitOperator(
                    task_id="should_run",
                    python_callable=_should_run_table,
                    op_kwargs={"table_name": table_name},
                )

                build_columns = PythonOperator(
                    task_id=BUILD_COLUMNS_TASK_ID,
                    python_callable=build_compare_columns,
                    op_kwargs={
                        "table_name": table_name,
                        "database": database,
                        "source_schema": SOURCE_SCHEMA,
                        "target_schema": TARGET_SCHEMA,
                        "key_columns": [
                            column
                            for column in (table["join_key"], table["time_column"])
                            if column
                        ],
                        "exclude_columns": table["exclude_columns"],
                        "global_excludes": list(GLOBAL_EXCLUDE_COLUMNS),
                        "casts": table["casts"],
                        "type_casts": DEFAULT_TYPE_CASTS,
                    },
                )

                # The schema vet: a one-sided column fails this task (Slack via the
                # failure callback) before the row comparison, as does a required
                # column excluded (raised in build_columns). Blocking is
                # deliberate: row-level checks and the drift CSVs only run on a
                # vetted schema. To unblock a table, sync the schemas or exclude
                # the column (with a reason) in tables_config.yaml.
                check_schema_drift = PythonOperator(
                    task_id="check_schema_drift",
                    python_callable=report_schema_drift,
                    op_kwargs={"table_name": table_name},
                    retries=0,
                )

                insert_mismatch_data = SnowflakeAmendTableOperator(
                    task_id="insert_mismatch_data",
                    database=database,
                    schema_name=SCHEMA_NAME,
                    table_name=data_mismatch_table,
                    fill_condition=_mismatch_fill_condition(
                        table_name, is_backfill=is_backfill
                    ),
                    create_sql="sql/create_table_data_mismatches.sql",
                    # ADD COLUMN if the live audit table is missing stale_db.
                    alter_target_table_schema=True,
                    sql=_sql_with_baked_table(
                        table["fill_sql"],
                        table_name,
                        extra=_fill_sql_replacements(
                            table,
                            lag_replacements=lag_replacements,
                            is_backfill=is_backfill,
                        ),
                    ),
                )

                (
                    should_run
                    >> build_columns
                    >> check_schema_drift
                    >> insert_mismatch_data
                )

                ds_expr = _mismatch_ds_expr(is_backfill=is_backfill)
                insert_mismatch_row_count = SnowflakeAmendTableOperator(
                    task_id="insert_mismatch_row_count",
                    database=database,
                    schema_name=SCHEMA_NAME,
                    table_name=mismatch_row_counts_table,
                    fill_condition=_mismatch_fill_condition(
                        table_name, is_backfill=is_backfill
                    ),
                    create_sql="sql/create_table_data_mismatch_row_counts.sql",
                    sql=_sql_with_baked_table(
                        "sql/fill_row_count.sql",
                        table_name,
                        extra={
                            _SCHEMA_PLACEHOLDER: audit_schema,
                            _DATA_MISMATCH_TABLE_PLACEHOLDER: audit_mismatch_table,
                            _DS_EXPR_PLACEHOLDER: ds_expr,
                        },
                    ),
                )

                validate_if_over_threshold = SnowflakeSQLCheckOperator(
                    task_id="validate_if_over_threshold",
                    sql=_sql_with_baked_table(
                        "sql/check.sql",
                        table_name,
                        extra={
                            _SCHEMA_PLACEHOLDER: audit_schema,
                            _ROW_COUNTS_TABLE_PLACEHOLDER: audit_row_counts_table,
                            _DS_EXPR_PLACEHOLDER: ds_expr,
                        },
                    ),
                    database=database,
                )

                (
                    insert_mismatch_data
                    >> insert_mismatch_row_count
                    >> validate_if_over_threshold
                )

                if is_backfill:
                    snapshot_drift_ids = SnowflakeAmendTableOperator(
                        task_id="snapshot_drift_ids",
                        database=database,
                        schema_name=SCHEMA_NAME,
                        table_name=DRIFT_IDS_TABLE,
                        fill_condition=f"table_name = '{_baked_table_name(table_name)}'",
                        create_sql="sql/create_shipping_crdb_drift_ids.sql",
                        sql=render_current_run_fill_sql(
                            mismatch_schema=MISMATCH_SCHEMA,
                            mismatch_table=mismatch_table_name(env),
                            table_name=table_name,
                            ds_expr=BACKFILL_DS_JINJA,
                        ),
                        skip_default_checks=True,
                    )
                    unload = SnowflakeSQLToS3Operator(
                        task_id="unload_to_s3",
                        sql=render_unload_sql(
                            drift_schema=SCHEMA_NAME,
                            drift_table=DRIFT_IDS_TABLE,
                            table_name=table_name,
                        ),
                        **csv_unload_operator_options(),
                        s3_bucket=s3_bucket,
                        s3_key=csv_object_key(timestamp_template, table_name),
                        storage_integration=storage_integration,
                        outlet_prefix=DRIFT_CSV_PREFIX,
                        database=database,
                    )
                    # Snapshot/unload do not wait on the zero-tolerance
                    # check. A failed check means mismatches were found —
                    # those rows are already in the audit table and should
                    # still publish. An opted-in DAG's on_failure_callback still
                    # alerts #pod-value-platform-alerts. They do wait on
                    # check_schema_drift, through insert_mismatch_data: no
                    # drift ids are published for a schema that has not been
                    # vetted.
                    insert_mismatch_data >> snapshot_drift_ids >> unload

                    mysql_export = drift_export(STALE_SOURCE)
                    snapshot_mysql_drift_ids = SnowflakeAmendTableOperator(
                        task_id="snapshot_mysql_drift_ids",
                        database=database,
                        schema_name=SCHEMA_NAME,
                        table_name=mysql_export.ids_table,
                        fill_condition=f"table_name = '{_baked_table_name(table_name)}'",
                        create_sql=mysql_export.create_sql_file,
                        sql=render_current_run_fill_sql(
                            mismatch_schema=MISMATCH_SCHEMA,
                            mismatch_table=mismatch_table_name(env),
                            table_name=table_name,
                            ds_expr=BACKFILL_DS_JINJA,
                            stale_db=STALE_SOURCE,
                        ),
                        skip_default_checks=True,
                    )
                    unload_mysql_drift = SnowflakeSQLToS3Operator(
                        task_id="unload_mysql_drift_to_s3",
                        sql=render_unload_sql(
                            drift_schema=SCHEMA_NAME,
                            drift_table=mysql_export.ids_table,
                            table_name=table_name,
                        ),
                        **csv_unload_operator_options(),
                        s3_bucket=s3_bucket,
                        s3_key=csv_object_key(
                            timestamp_template, table_name, stale_db=STALE_SOURCE
                        ),
                        storage_integration=storage_integration,
                        outlet_prefix=mysql_export.csv_prefix,
                        database=database,
                    )
                    (
                        insert_mismatch_data
                        >> snapshot_mysql_drift_ids
                        >> unload_mysql_drift
                    )
                    set_export_timestamp >> insert_mismatch_data

    return migration_validation_dag()
