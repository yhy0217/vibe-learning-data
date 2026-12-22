"""Tables validated by the shipping service migration DAGs.

The inputs live in ``tables_config.yaml`` (next to the DAG files): which columns
to exclude and which casts to apply. This module loads and validates that file and
exposes it to the DAG factory as ``TABLES``, ``GLOBAL_EXCLUDE_COLUMNS`` and
``DEFAULT_TYPE_CASTS``.

To onboard a table, add it under ``tables`` in the YAML with its ``join_key``. A
table whose behaviour is not covered by the flags below also needs its own
``sql/fill_{name}.sql`` and a ``fill_sql`` entry. The four env/variant DAGs loop
``TABLES`` and build a TaskGroup per table.

Each ``TABLES`` entry is a dict:
    name                 table name
    fill_sql             ``sql/fill_mismatch.sql`` (the generic template) or the
                         table's own ``sql/fill_{name}.sql`` override
    join_key             column both replicas join on (``id`` or ``token``)
    time_column          window column (``updated_at`` unless set); absent on
                         ``full_scan`` tables
    version_labels       generic template only: ``VERSION`` labels ``stale_db``
    ignore_stale_target  generic template only: rows where CRDB is merely behind
                         are not flagged
    exclude_columns      this table's excluded column names
    casts                ``{COLUMN: cast}`` for individual columns
    full_scan            true for a table with no usable time column (static
                         reference data): its fill SQL compares the whole table every
                         run and only uses the ``__DS_EXPR__`` token; needs an
                         override ``fill_sql``
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any

import yaml
from dags.shipping_service_migration.utils.fill_template import GENERIC_FILL_SQL
from dags.shipping_service_migration.utils.sql_safety import (
    require_safe_cast,
    require_safe_identifier,
)

_DAG_DIR = Path(__file__).resolve().parent.parent
CONFIG_PATH = _DAG_DIR / "tables_config.yaml"

_TABLE_NAME = re.compile(r"^[a-z][a-z0-9_]*$")
_TYPE_NAME = re.compile(r"^[A-Za-z_]+$")

_TOP_LEVEL_KEYS = {"defaults", "tables"}
_DEFAULT_KEYS = {"exclude_columns", "type_casts"}
_TABLE_KEYS = {
    "exclude_columns",
    "casts",
    "full_scan",
    "join_key",
    "time_column",
    "version_labels",
    "ignore_stale_target",
    "fill_sql",
}
DEFAULT_TIME_COLUMN = "updated_at"
_FILL_SQL_OVERRIDE = re.compile(r"^sql/fill_[a-z0-9_]+\.sql$")


class ConfigError(ValueError):
    """``tables_config.yaml`` is malformed."""


def _reject_duplicate_keys(node: yaml.Node) -> None:
    """Raise ``ConfigError`` if any mapping in the YAML repeats a key.

    ``yaml.safe_load`` keeps the last value of a repeated key, which would
    silently drop an exclude or cast.
    """
    if isinstance(node, yaml.MappingNode):
        seen: set[str] = set()
        for key_node, value_node in node.value:
            if isinstance(key_node, yaml.ScalarNode):
                if key_node.value in seen:
                    raise ConfigError(
                        f"duplicate key {key_node.value!r} "
                        f"(line {key_node.start_mark.line + 1})"
                    )
                seen.add(key_node.value)
            _reject_duplicate_keys(value_node)
    elif isinstance(node, yaml.SequenceNode):
        for item in node.value:
            _reject_duplicate_keys(item)


@dataclass(frozen=True)
class CompareConfig:
    global_excludes: tuple[str, ...]
    type_casts: dict[str, str]
    tables: list[dict[str, Any]]


def _mapping(value: Any, where: str) -> dict:
    if value is None:
        return {}
    if not isinstance(value, dict):
        raise ConfigError(f"{where} must be a mapping, got {type(value).__name__}")
    return value


def _unknown_keys(mapping: dict, allowed: set[str], where: str) -> None:
    unknown = sorted(str(key) for key in mapping.keys() - allowed)
    if unknown:
        raise ConfigError(
            f"{where} has unknown keys {unknown}; allowed: {sorted(allowed)}"
        )


def _column_name(value: Any, where: str) -> str:
    if not isinstance(value, str) or not value.strip():
        raise ConfigError(f"{where}: column names must be non-empty strings")
    return value.strip().upper()


def _excludes_with_reasons(value: Any, where: str) -> list[str]:
    columns = []
    for column, reason in _mapping(value, where).items():
        name = _column_name(column, where)
        if name in columns:
            raise ConfigError(f"{where}: column {name} is listed more than once")
        if not isinstance(reason, str) or not reason.strip():
            raise ConfigError(f"{where}.{name} needs a non-empty reason")
        columns.append(name)
    return columns


def _type_casts(value: Any, where: str) -> dict[str, str]:
    result = {}
    for type_name, cast in _mapping(value, where).items():
        if not isinstance(type_name, str) or not _TYPE_NAME.fullmatch(type_name):
            raise ConfigError(
                f"{where}: {type_name!r} must be a plain type name without "
                "precision or patterns, such as TIMESTAMP_TZ"
            )
        key = type_name.upper()
        if key in result:
            raise ConfigError(f"{where}: type {key} is listed more than once")
        try:
            result[key] = require_safe_cast(cast, context=f"{where}.{type_name}")
        except ValueError as error:
            raise ConfigError(str(error)) from error
    return result


def _column_casts(value: Any, where: str) -> dict[str, str]:
    result: dict[str, str] = {}
    for column, cast in _mapping(value, where).items():
        name = _column_name(column, where)
        if name in result:
            raise ConfigError(f"{where}: column {name} is listed more than once")
        try:
            result[name] = require_safe_cast(cast, context=f"{where}.{name}")
        except ValueError as error:
            raise ConfigError(str(error)) from error
    return result


def _identifier(value: Any, where: str, *, required: bool) -> str | None:
    if value is None:
        if required:
            raise ConfigError(f"{where} is required")
        return None
    try:
        return require_safe_identifier(value, context=where)
    except ValueError as error:
        raise ConfigError(str(error)) from error


def _flag(config: dict, key: str, default: bool, where: str) -> bool:
    value = config.get(key, default)
    if not isinstance(value, bool):
        raise ConfigError(f"{where}.{key} must be true or false")
    return value


def _table(name: Any, raw: Any, sql_dir: Path) -> dict[str, Any]:
    if not isinstance(name, str) or not _TABLE_NAME.fullmatch(name):
        raise ConfigError(f"table name {name!r} must be lower snake_case")
    where = f"tables.{name}"
    config = _mapping(raw, where)
    _unknown_keys(config, _TABLE_KEYS, where)

    exclude_columns = _excludes_with_reasons(
        config.get("exclude_columns"), f"{where}.exclude_columns"
    )

    casts = _column_casts(config.get("casts"), f"{where}.casts")
    join_key = _identifier(config.get("join_key"), f"{where}.join_key", required=True)
    full_scan = _flag(config, "full_scan", False, where)
    version_labels = _flag(config, "version_labels", True, where)
    ignore_stale_target = _flag(config, "ignore_stale_target", False, where)

    fill_sql = config.get("fill_sql", GENERIC_FILL_SQL)
    if not isinstance(fill_sql, str):
        raise ConfigError(f"{where}.fill_sql must be a string")
    generic = fill_sql == GENERIC_FILL_SQL
    if not generic and not _FILL_SQL_OVERRIDE.fullmatch(fill_sql):
        raise ConfigError(
            f"{where}.fill_sql must be {GENERIC_FILL_SQL} or sql/fill_<name>.sql, "
            f"got {fill_sql!r}"
        )
    if not (sql_dir / fill_sql).is_file():
        raise ConfigError(f"{where}: {fill_sql} does not exist")
    if full_scan and generic:
        raise ConfigError(f"{where}: full_scan needs its own fill_sql override")
    if not generic and (not version_labels or ignore_stale_target):
        raise ConfigError(
            f"{where}: version_labels and ignore_stale_target only apply to the "
            "generic fill SQL"
        )

    if full_scan:
        if "time_column" in config:
            raise ConfigError(f"{where}: a full_scan table has no time_column")
        time_column = None
    else:
        time_column = _identifier(
            config.get("time_column", DEFAULT_TIME_COLUMN),
            f"{where}.time_column",
            required=True,
        )

    table = {
        "name": name,
        "fill_sql": fill_sql,
        "join_key": join_key,
        "time_column": time_column,
        "version_labels": version_labels,
        "ignore_stale_target": ignore_stale_target,
        "exclude_columns": exclude_columns,
        "casts": casts,
    }
    if full_scan:
        table["full_scan"] = True
    return table


def load_config(path: Path = CONFIG_PATH, sql_dir: Path = _DAG_DIR) -> CompareConfig:
    """Load and validate the compare-columns YAML.

    Args:
        path: the YAML file.
        sql_dir: directory containing ``sql/fill_{table}.sql`` for every table.

    Raises:
        ConfigError: on a duplicate or unknown key, an exclude without a reason,
            an unsafe cast, a type name with precision or a pattern, a missing or
            unsafe ``join_key`` / ``time_column``, a flag that is not a boolean, a
            flag set on a table with its own ``fill_sql``, a ``full_scan`` table
            without one, or a table whose fill SQL file does not exist.

    Example:
        tables_config.yaml:
            defaults:
              exclude_columns: {_FIVETRAN_SYNCED: Fivetran bookkeeping}
              type_casts: {TIMESTAMP_TZ: timestamp_ntz}
            tables:
              physical_measurements:
                join_key: id
                ignore_stale_target: true
                exclude_columns: {}
                casts: {LENGTH: number(10,4)}
        ->
        CompareConfig(
            global_excludes=("_FIVETRAN_SYNCED",),
            type_casts={"TIMESTAMP_TZ": "timestamp_ntz"},
            tables=[{"name": "physical_measurements",
                     "fill_sql": "sql/fill_mismatch.sql", "join_key": "id",
                     "time_column": "updated_at", "version_labels": True,
                     "ignore_stale_target": True, "exclude_columns": [],
                     "casts": {"LENGTH": "number(10,4)"}}])
    """
    text = path.read_text()
    document = yaml.compose(text, Loader=yaml.SafeLoader)
    if document is not None:
        _reject_duplicate_keys(document)
    raw = _mapping(yaml.safe_load(text), "tables_config.yaml")
    _unknown_keys(raw, _TOP_LEVEL_KEYS, "tables_config.yaml")
    defaults = _mapping(raw.get("defaults"), "defaults")
    _unknown_keys(defaults, _DEFAULT_KEYS, "defaults")

    global_excludes = _excludes_with_reasons(
        defaults.get("exclude_columns"), "defaults.exclude_columns"
    )
    type_casts = _type_casts(defaults.get("type_casts"), "defaults.type_casts")
    tables = _mapping(raw.get("tables"), "tables")
    if not tables:
        raise ConfigError("tables must list at least one table")
    return CompareConfig(
        global_excludes=tuple(global_excludes),
        type_casts=type_casts,
        tables=[_table(name, table, sql_dir) for name, table in tables.items()],
    )


_CONFIG = load_config()
GLOBAL_EXCLUDE_COLUMNS = _CONFIG.global_excludes
DEFAULT_TYPE_CASTS = _CONFIG.type_casts
TABLES = _CONFIG.tables
