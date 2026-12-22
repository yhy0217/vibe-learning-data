"""Tables whose stale primary keys are published for shipping Backfila.

Two CSVs per mismatch-DAG table (``tables_config.TABLES``), one per stale side:
``shipping-target-drift-{timestamp}-{table}.csv`` (stale CRDB, healed MySQL to
CRDB) and ``shipping-source-drift-{timestamp}-{table}.csv`` (stale MySQL, healed
CRDB to MySQL). ``{table}`` is the SQL table name (last path segment before
``.csv``) so each Backfila job reads only its own keys — ids are not unique
across tables.

Most files contain signed decimal MySQL ``id`` values. Token-PK tables emit
the Hibernate ``@Id`` token instead (the Snowflake MySQL replica has no
numeric ``id`` for those tables).
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

from dags.shipping_service_migration.utils.tables_config import TABLES
from include.config.constants import IS_PRODUCTION

# Same tables as the mismatch DAG, same order. One unload TaskGroup per name.
EXPORT_TABLES: tuple[str, ...] = tuple(table["name"] for table in TABLES)

# Hibernate @Id is token; Snowflake production.<table> has no numeric id column.
# Derived from join_key in tables_config.yaml.
TOKEN_EXPORT_TABLES: frozenset[str] = frozenset(
    table["name"] for table in TABLES if table["join_key"] == "token"
)

# Existing rows: Backfila copies the full peer row, including ACCESS_TOKEN /
# REFRESH_TOKEN, which mismatch compare excludes because their ciphertext
# differs between replicas by design (random IV per write). Rows missing on
# the stale side still export; payload diffs do not.
MISSING_ONLY_EXPORT_TABLES: tuple[str, ...] = ("fulfillment_credentials",)

# stale_db = 'target' keys (Shipping CRDB missing or VERSION-behind).
DRIFT_CSV_PREFIX = "shipping-target-drift"
DRIFT_IDS_TABLE = "shipping_crdb_drift_ids"
# stale_db = 'source' keys (MySQL missing or VERSION-behind Shipping CRDB).
SOURCE_DRIFT_CSV_PREFIX = "shipping-source-drift"
MYSQL_DRIFT_IDS_TABLE = "shipping_mysql_drift_ids"
MISMATCH_SCHEMA = "etl"

STALE_TARGET = "target"
STALE_SOURCE = "source"


@dataclass(frozen=True)
class DriftExport:
    """Snapshot table, CSV prefix, and SQL files for one stale side."""

    stale_db: str
    csv_prefix: str
    ids_table: str
    fill_for_run_sql_file: str
    create_sql_file: str


DRIFT_EXPORTS: dict[str, DriftExport] = {
    STALE_TARGET: DriftExport(
        stale_db=STALE_TARGET,
        csv_prefix=DRIFT_CSV_PREFIX,
        ids_table=DRIFT_IDS_TABLE,
        fill_for_run_sql_file="fill_shipping_crdb_drift_ids_for_run.sql",
        create_sql_file="sql/create_shipping_crdb_drift_ids.sql",
    ),
    STALE_SOURCE: DriftExport(
        stale_db=STALE_SOURCE,
        csv_prefix=SOURCE_DRIFT_CSV_PREFIX,
        ids_table=MYSQL_DRIFT_IDS_TABLE,
        fill_for_run_sql_file="fill_shipping_mysql_drift_ids_for_run.sql",
        create_sql_file="sql/create_shipping_mysql_drift_ids.sql",
    ),
}

_SQL_DIR = Path(__file__).resolve().parent.parent / "sql"
_UNLOAD_SQL_FILE = "unload_shipping_drift_ids.sql"
SET_EXPORT_TIMESTAMP_TASK_ID = "set_export_timestamp"
_SNOWFLAKE_UNQUOTED_IDENT = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")
# Unload always reads etl.shipping_crdb_drift_ids (no sandbox standalone DAG).
ALLOWED_DRIFT_SCHEMAS = frozenset({"etl"})
ALLOWED_MISMATCH_SCHEMAS = frozenset({MISMATCH_SCHEMA})

PROD_S3_BUCKET = "faire-us-east-1-production-datascience"
STAGING_S3_BUCKET = "faire-us-east-1-staging-datascience"
PROD_STORAGE_INTEGRATION = "FAIRE_US_EAST_1_PRODUCTION_DATASCIENCE"
STAGING_STORAGE_INTEGRATION = "FAIRE_US_EAST_1_STAGING_DATASCIENCE"

# SnowflakeSQLToS3Operator mutates NULL_IF in place (string -> "('')").
# Always pass a fresh copy per operator; sharing this dict across unload
# tasks nested it into NULL_IF = (((((((((((((('')))))))))))))).
CSV_FILE_FORMAT_OPTIONS = {
    "TYPE": "CSV",
    "COMPRESSION": "NONE",
    "FIELD_DELIMITER": "','",
    "FIELD_OPTIONALLY_ENCLOSED_BY": "NONE",
    "NULL_IF": "''",
    "EMPTY_FIELD_AS_NULL": "FALSE",
}

# OVERWRITE is only for retrying the same object key. The key includes the
# per-run yyyyMMddHHmmss stamp, so a later DAG run cannot clobber a file
# Backfila is still reading.
CSV_COPY_OPTIONS = {"OVERWRITE": "TRUE", "SINGLE": "TRUE"}
CSV_OTHER_OPTIONS = {"HEADER": "FALSE"}
_COMPACT_TS_RE = re.compile(r"^\d{14}$")
# Airflow 2 smoke dry_run patches TaskInstance.xcom_pull to return []; the
# Airflow 3 smoke (faireflow.ci.smoke) returns MOCKED_KEY_VALUE.
_SMOKE_XCOM_PLACEHOLDERS = frozenset({"", "None", "[]", "MOCKED_KEY_VALUE"})


def csv_unload_operator_options() -> dict:
    """Return per-operator copies of COPY INTO CSV options."""
    return {
        "file_format_options": dict(CSV_FILE_FORMAT_OPTIONS),
        "copy_options": dict(CSV_COPY_OPTIONS),
        "other_options": dict(CSV_OTHER_OPTIONS),
    }


def drift_export(stale_db: str) -> DriftExport:
    """Export settings for ``stale_db`` (``'target'`` or ``'source'``)."""
    if stale_db not in DRIFT_EXPORTS:
        raise ValueError(
            f"stale_db must be one of {sorted(DRIFT_EXPORTS)}, got {stale_db!r}"
        )
    return DRIFT_EXPORTS[stale_db]


def csv_object_key(
    timestamp: str, table_name: str, stale_db: str = STALE_TARGET
) -> str:
    """Return the bucket-root object key shipping Backfila parses.

    ``timestamp`` is UTC ``yyyyMMddHHmmss`` with no timezone suffix (or a Jinja
    expression that renders to that). Weekly backfill ``ds`` is that same stamp
    as ``TIMESTAMP_NTZ``. ``table_name`` is the exact SQL table name and must
    be the last path segment before ``.csv``.
    """
    if not table_name or "/" in table_name or table_name.endswith(".csv"):
        raise ValueError(f"table_name must be a SQL table name, got {table_name!r}")
    return f"{drift_export(stale_db).csv_prefix}-{timestamp}-{table_name}.csv"


def mismatch_table_name(env: str) -> str:
    """Audit table produced by the backfill shipping mismatch DAG."""
    return f"backfill_{env}_shipping_data_mismatches"


def _allowed_mismatch_tables() -> frozenset[str]:
    return frozenset(mismatch_table_name(env) for env in ("production", "staging"))


def _require_ident(value: str, *, allowed: frozenset[str], kind: str) -> str:
    if not isinstance(value, str) or not _SNOWFLAKE_UNQUOTED_IDENT.fullmatch(value):
        raise ValueError(
            f"{kind} must be an unquoted Snowflake identifier, got {value!r}"
        )
    if value not in allowed:
        raise ValueError(f"{kind} {value!r} is not allowlisted")
    return value


def require_export_table(table_name: str) -> str:
    """Allowlisted mismatch-DAG table name for parse-time SQL baking."""
    return _require_ident(
        table_name, allowed=frozenset(EXPORT_TABLES), kind="table_name"
    )


def _allowed_audit_tables() -> frozenset[str]:
    """Mismatch and row-count audit tables for both envs and DAG variants."""
    tables: set[str] = set()
    for env in ("production", "staging"):
        for prefix in (f"backfill_{env}_shipping", f"{env}_shipping"):
            tables.add(f"{prefix}_data_mismatches")
            tables.add(f"{prefix}_data_mismatch_row_counts")
    return frozenset(tables)


def require_audit_schema(name: str) -> str:
    """Allowlisted schema for mismatch audit SQL (always ``etl``)."""
    return _require_ident(name, allowed=ALLOWED_MISMATCH_SCHEMAS, kind="schema_name")


def require_audit_table(name: str) -> str:
    """Allowlisted mismatch or row-count audit table for parse-time SQL baking."""
    return _require_ident(name, allowed=_allowed_audit_tables(), kind="audit_table")


def require_hour_offset(value: object, *, kind: str) -> str:
    """Non-negative int as a SQL interval literal, not a conf-overridable string."""
    if type(value) is not int or value < 0:
        raise ValueError(f"{kind} must be a non-negative int, got {value!r}")
    return str(value)


def _replace_sql_tokens(sql: str, replacements: dict[str, str], *, path: str) -> str:
    for token, value in replacements.items():
        if token not in sql:
            raise RuntimeError(f"expected {token} in {path}")
        sql = sql.replace(token, value)
    return sql


def render_unload_sql(
    *,
    drift_schema: str,
    drift_table: str,
    table_name: str,
) -> str:
    """Render one table's unload SQL with parse-time identifiers, not conf."""
    schema = _require_ident(
        drift_schema, allowed=ALLOWED_DRIFT_SCHEMAS, kind="drift_schema"
    )
    table = _require_ident(
        drift_table,
        allowed=frozenset(export.ids_table for export in DRIFT_EXPORTS.values()),
        kind="drift_table",
    )
    export_table = _require_ident(
        table_name, allowed=frozenset(EXPORT_TABLES), kind="table_name"
    )
    return _replace_sql_tokens(
        (_SQL_DIR / _UNLOAD_SQL_FILE).read_text(),
        {
            "__DRIFT_SCHEMA__": schema,
            "__DRIFT_TABLE__": table,
            "__TABLE_NAME__": export_table,
        },
        path=_UNLOAD_SQL_FILE,
    )


def export_timestamp(**_context) -> str:
    """UTC yyyyMMddHHmmss for this DAG run.

    Used as the Backfila CSV filename stamp and, via ``filename_ts_to_ds``,
    as mismatch ``ds``. Second precision so same-interval reruns do not
    reuse a file or replace a prior amend slice.
    """
    return datetime.now(timezone.utc).strftime("%Y%m%d%H%M%S")


def filename_ts_to_ds(value: object) -> str:
    """Convert the CSV filename stamp to ISO for ``TIMESTAMP_NTZ ds``.

    ``shipping-target-drift-{yyyyMMddHHmmss}-{table}.csv`` and mismatch
    ``ds`` are the same instant. Do not truncate to a date: a Monday
    rerun would otherwise overwrite the in-flight file's amend slice.
    """
    text = "" if value is None else str(value).strip()
    if text in _SMOKE_XCOM_PLACEHOLDERS:
        return "1970-01-01 00:00:00"
    if not _COMPACT_TS_RE.fullmatch(text):
        raise ValueError(
            f"Invalid export timestamp {text!r}: expected UTC yyyyMMddHHmmss "
            "(no timezone suffix). Rejected before substitution into SQL."
        )
    return datetime.strptime(text, "%Y%m%d%H%M%S").strftime("%Y-%m-%d %H:%M:%S")


def drift_s3_destination(env: str) -> tuple[str, str]:
    """Return (bucket, storage_integration) for this env and Airflow runtime."""
    if env == "production" and IS_PRODUCTION:
        return PROD_S3_BUCKET, PROD_STORAGE_INTEGRATION
    return STAGING_S3_BUCKET, STAGING_STORAGE_INTEGRATION


def render_current_run_fill_sql(
    *,
    mismatch_schema: str,
    mismatch_table: str,
    table_name: str,
    ds_expr: str,
    stale_db: str = STALE_TARGET,
) -> str:
    """Render one table's current-run snapshot SQL for one stale side.

    Table identifiers are baked at parse time. The ``ds`` predicate stays an
    Airflow Jinja template so it matches the CSV filename stamp from
    ``set_export_timestamp`` (not the data interval).
    Do not pass this file through Jinja2 — that would eat the ds template.
    """
    schema = _require_ident(
        mismatch_schema, allowed=ALLOWED_MISMATCH_SCHEMAS, kind="mismatch_schema"
    )
    table = _require_ident(
        mismatch_table, allowed=_allowed_mismatch_tables(), kind="mismatch_table"
    )
    export_table = _require_ident(
        table_name, allowed=frozenset(EXPORT_TABLES), kind="table_name"
    )
    if export_table in MISSING_ONLY_EXPORT_TABLES:
        stale_row = "service_row" if stale_db == STALE_TARGET else "source_row"
        missing_only_predicate = (
            f"array_size(object_keys(coalesce({stale_row}, object_construct()))) > 0"
        )
    else:
        missing_only_predicate = "false"
    fill_sql_file = drift_export(stale_db).fill_for_run_sql_file
    return _replace_sql_tokens(
        (_SQL_DIR / fill_sql_file).read_text(),
        {
            "__MISMATCH_SCHEMA__": schema,
            "__MISMATCH_TABLE__": table,
            "__TABLE_NAME__": export_table,
            "__MISSING_ONLY_PREDICATE__": missing_only_predicate,
            "__DS_EXPR__": ds_expr,
        },
        path=fill_sql_file,
    )


if not TOKEN_EXPORT_TABLES <= set(EXPORT_TABLES):
    raise RuntimeError("TOKEN_EXPORT_TABLES must be a subset of EXPORT_TABLES")
if not set(MISSING_ONLY_EXPORT_TABLES) <= set(EXPORT_TABLES):
    raise RuntimeError("MISSING_ONLY_EXPORT_TABLES must be a subset of EXPORT_TABLES")
