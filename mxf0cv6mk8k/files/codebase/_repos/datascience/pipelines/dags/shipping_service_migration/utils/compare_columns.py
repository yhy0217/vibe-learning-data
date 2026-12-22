"""Decide which columns the mismatch fill SQL compares, at run time.

Pure logic with no Airflow or Snowflake imports, so it is unit-testable on its own.
``compare_column_tasks`` feeds it ``DESCRIBE TABLE`` output; the returned
``object_construct(...)`` expressions are baked into the fill SQL. The inputs
(excludes, casts) come from ``tables_config.yaml`` via ``tables_config``.

Columns present on BOTH replicas, minus the excluded ones, are compared, so a
column added to both replicas is compared with no code change. A column on only
ONE replica that is not excluded is NOT compared; it is reported (``has_drift``)
so the ``check_schema_drift`` task can fail on it.

``CREATED_AT``, ``UPDATED_AT`` and ``VERSION`` must be compared whenever both
replicas have them: the fill SQL derives ``stale_db`` from ``VERSION`` and windows
on ``UPDATED_AT``, so excluding them would silently switch off timestamp and
version parity.

Casts follow each side's declared type (``type_casts``, plain type names) unless a
column has its own entry in ``casts``, so MySQL/CRDB type differences (e.g.
TIMESTAMP_TZ vs TIMESTAMP_NTZ) do not look like data mismatches.

Names below are Snowflake column names as stored (normally UPPER CASE).
"""

from __future__ import annotations

import re
from collections.abc import Iterable, Mapping, Sequence
from dataclasses import dataclass
from typing import Any

from dags.shipping_service_migration.utils.sql_safety import require_safe_cast
from sqlglot import exp

_DIALECT = "snowflake"


def _quoted(name: str) -> str:
    """Double-quote an identifier for Snowflake, doubling embedded quotes (sqlglot).

    Quoted names match the stored (upper-case) name exactly and let unusual names
    such as ``#FILE_PATH`` work.

    Example:
        _quoted("ID")          -> '"ID"'
        _quoted("#FILE_PATH")  -> '"#FILE_PATH"'
        _quoted('O"X')         -> '"O""X"'
    """
    return exp.to_identifier(name, quoted=True).sql(dialect=_DIALECT)


def _literal(value: str) -> str:
    """Render ``value`` as a Snowflake string literal (sqlglot), for the object keys.

    Example:
        _literal("COUNTRY")  -> "'COUNTRY'"
        _literal("O'NEIL")   -> "'O\\'NEIL'"
    """
    return exp.Literal.string(value).sql(dialect=_DIALECT)


REQUIRED_COLUMNS = ("CREATED_AT", "UPDATED_AT", "VERSION")


def parse_describe_rows(rows: Iterable[Sequence[Any]]) -> dict[str, str]:
    """Turn ``DESCRIBE TABLE`` result rows into ``{column name: UPPER-CASED type}``.

    ``DESCRIBE TABLE`` rows start with (name, type, kind, null?, default, ...);
    only the first two fields are used.

    Example:
        input:  [("ID", "NUMBER(38,0)", "COLUMN", "N", None, ...),
                 ("CREATED_AT", "TIMESTAMP_NTZ(9)", "COLUMN", "Y", None, ...),
                 ("_FIVETRAN_SYNCED", "TIMESTAMP_TZ(9)", "COLUMN", "Y", None, ...)]
        output: {"ID": "NUMBER(38,0)",
                 "CREATED_AT": "TIMESTAMP_NTZ(9)",
                 "_FIVETRAN_SYNCED": "TIMESTAMP_TZ(9)"}
    """
    return {str(row[0]): str(row[1]).upper() for row in rows}


def base_type(type_name: str) -> str:
    """Upper-cased type name without precision.

    Example:
        base_type("timestamp_tz(9)")   -> "TIMESTAMP_TZ"
        base_type("NUMBER(10,4)")      -> "NUMBER"
    """
    return type_name.upper().split("(", 1)[0].strip()


def cast_for_type(type_name: str, type_casts: Mapping[str, str]) -> str | None:
    """Pick the cast for a column from its declared Snowflake type, or None.

    ``type_casts`` keys are plain upper-case type names without precision. There
    is no pattern matching and no matching on precision.

    Args:
        type_name: upper-cased type from ``parse_describe_rows``.
        type_casts: ``{TYPE: cast}`` from ``tables_config.yaml``.

    Example:
        type_casts = {"TIMESTAMP_TZ": "timestamp_ntz"}
        cast_for_type("TIMESTAMP_TZ(9)", type_casts)   -> "timestamp_ntz"
        cast_for_type("NUMBER(38,0)", type_casts)      -> None
        cast_for_type("VARCHAR(16777216)", type_casts) -> None
    """
    return type_casts.get(base_type(type_name))


@dataclass(frozen=True)
class CastRules:
    """The one place that decides which cast, if any, a column gets.

    A column's own ``casts`` entry wins; otherwise the ``type_casts`` rule for its
    declared type; otherwise no cast, and the column keeps its own type. Keys are
    upper-cased and every cast is checked to be a plain type when the rules are
    built, so nothing unsafe reaches the SQL text.

    Example:
        rules = CastRules.build({"length": "number(10,4)"}, {"TIMESTAMP_TZ": "timestamp_ntz"})
        rules.cast_for("LENGTH", "FLOAT")             -> "number(10,4)"
        rules.cast_for("CREATED_AT", "TIMESTAMP_TZ(9)") -> "timestamp_ntz"
        rules.cast_for("NAME", "VARCHAR(100)")        -> None
        rules.has_override("length")                  -> True
        CastRules.build({"ID": "int); drop table x; --"})
            -> ValueError: Unsafe cast for column 'ID': ...
    """

    casts: Mapping[str, str]
    type_casts: Mapping[str, str]

    @classmethod
    def build(
        cls,
        casts: Mapping[str, str] | None = None,
        type_casts: Mapping[str, str] | None = None,
    ) -> CastRules:
        return cls(
            casts={
                name.upper(): require_safe_cast(cast, context=f"column {name!r}")
                for name, cast in (casts or {}).items()
            },
            type_casts={
                name.upper(): require_safe_cast(cast, context=f"type {name!r}")
                for name, cast in (type_casts or {}).items()
            },
        )

    def has_override(self, column: str) -> bool:
        return column.upper() in self.casts

    def cast_for(self, column: str, type_name: str) -> str | None:
        override = self.casts.get(column.upper())
        if override is not None:
            return override
        return cast_for_type(type_name, self.type_casts)


def number_scale(type_name: str) -> int | None:
    """Scale of a ``NUMBER(precision,scale)`` type, or None if it has none.

    Example:
        number_scale("NUMBER(10,4)")   -> 4
        number_scale("number(38, 0)")  -> 0
        number_scale("VARCHAR(100)")   -> None
    """
    match = re.fullmatch(r"NUMBER\(\d+,\s*(\d+)\)", type_name.upper().strip())
    return int(match.group(1)) if match else None


def uncast_type_differences(
    columns: Iterable[str],
    source_types: Mapping[str, str],
    target_types: Mapping[str, str],
    rules: CastRules,
) -> list[str]:
    """List shared columns whose declared types differ and no cast reconciles them.

    A wrong or missing cast mismatches every row for that column. This names the
    likely culprits so the fix (a ``casts`` entry) is easy to find. A column is
    listed when it has no ``casts`` entry and either only one side is normalised
    by ``type_casts``, or neither is and the base types differ, or both are
    ``NUMBER`` with different scales. Differences in ``VARCHAR`` length or ``NUMBER``
    precision alone are ignored.

    Example:
        columns = ["CREATED_AT", "LENGTH", "NAME", "FLAG", "AMOUNT", "COUNT"]
        source_types = {"CREATED_AT": "TIMESTAMP_TZ(9)", "LENGTH": "NUMBER(10,4)",
                        "NAME": "VARCHAR(100)", "FLAG": "NUMBER(1,0)",
                        "AMOUNT": "NUMBER(10,4)", "COUNT": "NUMBER(10,0)"}
        target_types = {"CREATED_AT": "TIMESTAMP_NTZ(9)", "LENGTH": "FLOAT",
                        "NAME": "VARCHAR(16777216)", "FLAG": "BOOLEAN",
                        "AMOUNT": "NUMBER(38,0)", "COUNT": "NUMBER(38,0)"}
        type_casts = {"TIMESTAMP_TZ": "timestamp_ntz", "TIMESTAMP_NTZ": "timestamp_ntz",
                      "BOOLEAN": "boolean"}
        uncast_type_differences(columns, source_types, target_types, CastRules.build({}, type_casts))
        -> ["AMOUNT: NUMBER(10,4) vs NUMBER(38,0)", "FLAG: NUMBER(1,0) vs BOOLEAN",
            "LENGTH: NUMBER(10,4) vs FLOAT"]
    """
    differences = []
    for column in sorted(columns):
        if rules.has_override(column):
            continue
        source_type, target_type = source_types[column], target_types[column]
        source_cast = rules.cast_for(column, source_type)
        target_cast = rules.cast_for(column, target_type)
        if source_cast != target_cast:
            reported = True
        elif source_cast is not None:
            reported = False
        else:
            source_base = base_type(source_type)
            reported = source_base != base_type(target_type) or (
                source_base == "NUMBER"
                and number_scale(source_type) != number_scale(target_type)
            )
        if reported:
            differences.append(f"{column}: {source_type} vs {target_type}")
    return differences


@dataclass(frozen=True)
class ColumnResolution:
    """Result of comparing the two replicas' columns for one table.

    Attributes:
        compared: sorted columns compared on both replicas.
        only_on_source: non-excluded columns on the source (MySQL) only.
        only_on_target: non-excluded columns on the target (CRDB) only.
        unused_excludes: per-table excludes that match no column on either replica
            (stale entries; global excludes are not checked).
        type_differences: compared columns whose declared types differ with no
            cast reconciling them, as ``"COLUMN: SOURCE vs TARGET"`` (informational,
            see ``uncast_type_differences``).
        source_row_expr: ``object_construct(...)`` SQL over the ``src`` alias.
        target_row_expr: ``object_construct(...)`` SQL over the ``tgt`` alias.
    """

    compared: tuple[str, ...]
    only_on_source: tuple[str, ...]
    only_on_target: tuple[str, ...]
    unused_excludes: tuple[str, ...]
    type_differences: tuple[str, ...]
    source_row_expr: str
    target_row_expr: str

    @property
    def has_drift(self) -> bool:
        """True if a non-excluded column exists on one replica only."""
        return bool(self.only_on_source or self.only_on_target)

    def to_xcom(self) -> dict[str, Any]:
        """Return a JSON-serialisable dict (lists, not tuples) for Airflow XCom.

        Example:
            {"compared": ["COUNTRY", "CREATED_AT", "ID"],
             "only_on_source": ["SHIPMENT_TRACKER"],
             "only_on_target": ["NEW_CRDB_COLUMN"],
             "unused_excludes": ["GONE_COLUMN"],
             "type_differences": [],
             "source_row_expr": "object_construct(...)",
             "target_row_expr": "object_construct(...)"}
        """
        return {
            "compared": list(self.compared),
            "only_on_source": list(self.only_on_source),
            "only_on_target": list(self.only_on_target),
            "unused_excludes": list(self.unused_excludes),
            "type_differences": list(self.type_differences),
            "source_row_expr": self.source_row_expr,
            "target_row_expr": self.target_row_expr,
        }


def row_expression(
    alias: str,
    columns: Sequence[str],
    types: Mapping[str, str],
    rules: CastRules,
) -> str:
    """Build one ``object_construct(...)`` SQL expression for a table alias.

    Each column becomes a ``'KEY', alias."COLUMN"[::cast]`` pair. The cast is the
    ``rules.cast_for`` for the column and this side's declared type.

    Args:
        alias: table alias used in the fill SQL (``src`` or ``tgt``).
        columns: columns to include, in output order.
        types: this side's ``{column: type}`` from ``parse_describe_rows``.
        rules: the table's cast rules.

    Example:
        row_expression("src", ["COUNTRY", "CREATED_AT", "ID"],
                       {"ID": "NUMBER(38,0)", "COUNTRY": "VARCHAR(16777216)",
                        "CREATED_AT": "TIMESTAMP_TZ(9)"},
                       CastRules.build({}, {"TIMESTAMP_TZ": "timestamp_ntz"}))
        ->
        object_construct(
            'COUNTRY', src."COUNTRY",
            'CREATED_AT', src."CREATED_AT"::timestamp_ntz,
            'ID', src."ID"
        )

        row_expression("src", ["ID"], {"ID": "NUMBER(38,0)"},
                       CastRules.build({"id": "number(10,4)"}))
        ->
        object_construct(
            'ID', src."ID"::number(10,4)
        )
    """
    pairs = []
    for column in columns:
        cast = rules.cast_for(column, types[column])
        value = f"{alias}.{_quoted(column)}"
        if cast is not None:
            value += f"::{cast}"
        pairs.append(f"{_literal(column)}, {value}")
    return "object_construct(\n    " + ",\n    ".join(pairs) + "\n)"


def resolve_compare_columns(
    source_types: Mapping[str, str],
    target_types: Mapping[str, str],
    *,
    exclude_columns: Iterable[str] = (),
    global_excludes: Iterable[str] = (),
    casts: Mapping[str, str] | None = None,
    type_casts: Mapping[str, str] | None = None,
    source_alias: str = "src",
    target_alias: str = "tgt",
) -> ColumnResolution:
    """Decide which columns to compare and build both row expressions.

    1. Exclusion set = ``global_excludes`` + ``exclude_columns`` (case-insensitive).
    2. shared         = columns on both replicas, not excluded      -> compared
       only_on_source = columns on the source only, not excluded    -> reported
       only_on_target = columns on the target only, not excluded    -> reported
    3. unused_excludes = per-table excludes matching no column anywhere.
    Then build ``source_row_expr`` / ``target_row_expr`` over the compared columns.
    Columns match across replicas by exact name; each side casts by its own type.

    Args:
        source_types: ``{column: type}`` for the source (MySQL, ``production``).
        target_types: ``{column: type}`` for the target (CRDB, ``shipping``).
        exclude_columns: this table's excluded columns.
        global_excludes: excluded for every table (``_FIVETRAN_*``); never
            reported as unused.
        casts: ``{column: sql type}`` that takes precedence over the type rule.
        type_casts: ``{TYPE: sql type}`` by plain declared type name.
        source_alias, target_alias: table aliases used in the fill SQL.

    Raises:
        ValueError: if no column is compared, a cast is unsafe, or one of
            ``REQUIRED_COLUMNS`` exists on both replicas but is excluded.

    Example:
        source_types = {"ID": "NUMBER(38,0)", "COUNTRY": "VARCHAR(16777216)",
                        "CREATED_AT": "TIMESTAMP_TZ(9)",
                        "SHIPMENT_TRACKER": "VARCHAR",
                        "_FIVETRAN_SYNCED": "TIMESTAMP_TZ(9)"}
        target_types = {"ID": "NUMBER(38,0)", "COUNTRY": "VARCHAR(16777216)",
                        "CREATED_AT": "TIMESTAMP_NTZ(9)",
                        "NEW_CRDB_COLUMN": "VARCHAR",
                        "_FIVETRAN_SYNCED": "TIMESTAMP_TZ(9)"}
        resolve_compare_columns(
            source_types, target_types,
            exclude_columns=["GONE_COLUMN"],
            global_excludes=["_FIVETRAN_DELETED", "_FIVETRAN_SYNCED"],
            type_casts={"TIMESTAMP_TZ": "timestamp_ntz", "TIMESTAMP_NTZ": "timestamp_ntz"})
        ->
        compared        = ("COUNTRY", "CREATED_AT", "ID")
        only_on_source  = ("SHIPMENT_TRACKER",)     # not compared; drift
        only_on_target  = ("NEW_CRDB_COLUMN",)      # not compared; drift
        unused_excludes = ("GONE_COLUMN",)          # stale exclude entry
        has_drift       = True
        target_row_expr =
            object_construct(
                'COUNTRY', tgt."COUNTRY",
                'CREATED_AT', tgt."CREATED_AT"::timestamp_ntz,
                'ID', tgt."ID"
            )
    """
    rules = CastRules.build(casts, type_casts)
    table_excludes = {name.upper() for name in exclude_columns}
    excluded = table_excludes | {name.upper() for name in global_excludes}
    shared = sorted(
        name
        for name in source_types.keys() & target_types.keys()
        if name.upper() not in excluded
    )
    only_on_source = sorted(
        name
        for name in source_types.keys() - target_types.keys()
        if name.upper() not in excluded
    )
    only_on_target = sorted(
        name
        for name in target_types.keys() - source_types.keys()
        if name.upper() not in excluded
    )
    if not shared:
        raise ValueError("No columns are shared by the source and target tables")
    source_names = {name.upper() for name in source_types}
    target_names = {name.upper() for name in target_types}
    excluded_required = [
        name
        for name in REQUIRED_COLUMNS
        if name in excluded and name in source_names and name in target_names
    ]
    if excluded_required:
        raise ValueError(
            f"{', '.join(excluded_required)} exist on both replicas and must be "
            "compared: remove them from exclude_columns"
        )

    present = {name.upper() for name in (*source_types, *target_types)}
    return ColumnResolution(
        compared=tuple(shared),
        only_on_source=tuple(only_on_source),
        only_on_target=tuple(only_on_target),
        unused_excludes=tuple(sorted(table_excludes - present)),
        type_differences=tuple(
            uncast_type_differences(shared, source_types, target_types, rules)
        ),
        source_row_expr=row_expression(source_alias, shared, source_types, rules),
        target_row_expr=row_expression(target_alias, shared, target_types, rules),
    )


def schema_drift_message(table_name: str, resolution: Mapping[str, Any]) -> str | None:
    """Build the alert text for column drift, or None when there is none.

    Args:
        table_name: table the message is about.
        resolution: the ``ColumnResolution.to_xcom()`` dict (read from XCom).

    Example:
        resolution = {"only_on_source": ["SHIPMENT_TRACKER"],
                      "only_on_target": ["NEW_CRDB_COLUMN"], ...}
        schema_drift_message("shipment_trackers", resolution)
        ->
        "shipment_trackers: columns not compared (only on source (MySQL):
         SHIPMENT_TRACKER; only on target (CRDB): NEW_CRDB_COLUMN). Sync the
         schemas or update the table in tables_config.yaml."   # (one line in practice)

        resolution = {"only_on_source": [], "only_on_target": [], ...}
        schema_drift_message("shipment_trackers", resolution) -> None
    """
    only_on_source = resolution["only_on_source"]
    only_on_target = resolution["only_on_target"]
    parts = []
    if only_on_source:
        parts.append(f"only on source (MySQL): {', '.join(only_on_source)}")
    if only_on_target:
        parts.append(f"only on target (CRDB): {', '.join(only_on_target)}")
    if not parts:
        return None
    return (
        f"{table_name}: columns not compared ({'; '.join(parts)}). "
        "Sync the schemas or update the table in tables_config.yaml."
    )


def missing_key_columns(
    source_types: Mapping[str, str],
    target_types: Mapping[str, str],
    key_columns: Iterable[str],
) -> dict[str, list[str]]:
    """Key columns (join key, window column) that a replica does not have.

    The fill SQL joins and windows on these, so a missing one would fail the query
    with a less obvious error, or match nothing.

    Args:
        source_types, target_types: ``{column: type}`` for each replica.
        key_columns: the table's ``join_key`` and ``time_column``.

    Returns:
        ``{"source": [...], "target": [...]}`` with only the missing columns listed,
        matched case-insensitively.

    Example:
        missing_key_columns({"ID": "NUMBER"}, {"ID": "NUMBER"}, ["id", "updated_at"])
        -> {"source": ["updated_at"], "target": ["updated_at"]}
    """
    source_names = {name.upper() for name in source_types}
    target_names = {name.upper() for name in target_types}
    return {
        "source": [c for c in key_columns if c.upper() not in source_names],
        "target": [c for c in key_columns if c.upper() not in target_names],
    }
