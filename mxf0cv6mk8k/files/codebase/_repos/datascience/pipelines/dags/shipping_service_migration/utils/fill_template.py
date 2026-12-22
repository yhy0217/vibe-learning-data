"""Parse-time tokens for the generic fill SQL (``sql/fill_mismatch.sql``).

Pure logic with no Airflow imports. Identifiers come from ``tables_config.yaml`` and
are validated there; the SQL fragments below are code-owned and never read from
configuration.
"""

from __future__ import annotations

from typing import Any, Mapping

GENERIC_FILL_SQL = "sql/fill_mismatch.sql"

JOIN_KEY_PLACEHOLDER = "__JOIN_KEY__"
TIME_COLUMN_PLACEHOLDER = "__TIME_COLUMN__"
VERSION_BRANCHES_PLACEHOLDER = "__VERSION_BRANCHES__"
STALE_TARGET_FILTER_PLACEHOLDER = "__STALE_TARGET_FILTER__"

# Lesser VERSION on a side labels that side stale. First line carries no indent: the
# template already indents the placeholder.
VERSION_BRANCHES = """WHEN src.VERSION IS NOT NULL AND tgt.VERSION IS NOT NULL
                AND tgt.VERSION < src.VERSION THEN 'target'
            WHEN src.VERSION IS NOT NULL AND tgt.VERSION IS NOT NULL
                AND src.VERSION < tgt.VERSION THEN 'source'"""

# One-directional tables: rows where CRDB is merely behind MySQL are not flagged.
IGNORE_STALE_TARGET = "AND stale_db IS DISTINCT FROM 'target'"


def uses_generic_template(table: Mapping[str, Any]) -> bool:
    """True if the table's fill SQL is the generic template, not an override file."""
    return table["fill_sql"] == GENERIC_FILL_SQL


def template_replacements(table: Mapping[str, Any]) -> dict[str, str]:
    """Tokens the generic template needs for one table; empty for an override file.

    Args:
        table: a ``TABLES`` entry (``join_key``, ``time_column``, ``version_labels``,
            ``ignore_stale_target``, ``fill_sql``).

    Example:
        template_replacements({"fill_sql": "sql/fill_mismatch.sql", "join_key": "id",
            "time_column": "updated_at", "version_labels": True,
            "ignore_stale_target": False})
        ->
        {"__JOIN_KEY__": "id", "__TIME_COLUMN__": "updated_at",
         "__VERSION_BRANCHES__": "WHEN src.VERSION IS NOT NULL ...",
         "__STALE_TARGET_FILTER__": ""}
    """
    if not uses_generic_template(table):
        return {}
    return {
        JOIN_KEY_PLACEHOLDER: table["join_key"],
        TIME_COLUMN_PLACEHOLDER: table["time_column"],
        VERSION_BRANCHES_PLACEHOLDER: (
            VERSION_BRANCHES if table["version_labels"] else ""
        ),
        STALE_TARGET_FILTER_PLACEHOLDER: (
            IGNORE_STALE_TARGET if table["ignore_stale_target"] else ""
        ),
    }
