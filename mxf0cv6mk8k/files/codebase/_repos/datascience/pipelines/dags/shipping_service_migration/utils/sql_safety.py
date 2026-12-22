"""Guard for casts that are written into SQL text."""

from __future__ import annotations

import re

_SAFE_CAST = re.compile(r"^[A-Za-z_]+(\(\d+(,\s*\d+)?\))?$")


def require_safe_cast(cast: str, *, context: str) -> str:
    """Return ``cast`` unchanged if it is a plain SQL type such as ``number(10,4)``.

    Casts are pasted into SQL text, so anything other than a type name with an
    optional precision is rejected.

    Args:
        cast: candidate cast, without the leading ``::``.
        context: what the cast is for, used only in the error message.

    Raises:
        ValueError: if ``cast`` is not a plain type.

    Example:
        require_safe_cast("number(10,4)", context="LENGTH") -> "number(10,4)"
        require_safe_cast("int); drop table x; --", context="ID")
            -> ValueError: Unsafe cast for ID: ...
    """
    if not isinstance(cast, str) or not _SAFE_CAST.fullmatch(cast):
        raise ValueError(f"Unsafe cast for {context}: {cast!r}")
    return cast


_SAFE_IDENTIFIER = re.compile(r"^[a-z][a-z0-9_]*$")


def require_safe_identifier(identifier: str, *, context: str) -> str:
    """Return ``identifier`` unchanged if it is a lower snake_case column name.

    Identifiers from ``tables_config.yaml`` are pasted into SQL text, so anything
    but ``[a-z][a-z0-9_]*`` is rejected.

    Args:
        identifier: candidate column name.
        context: what the identifier is for, used only in the error message.

    Raises:
        ValueError: if ``identifier`` is not a plain lower snake_case name.

    Example:
        require_safe_identifier("updated_at", context="shipments.time_column")
            -> "updated_at"
        require_safe_identifier("id; drop table x", context="shipments.join_key")
            -> ValueError: Unsafe identifier for shipments.join_key: ...
    """
    if not isinstance(identifier, str) or not _SAFE_IDENTIFIER.fullmatch(identifier):
        raise ValueError(f"Unsafe identifier for {context}: {identifier!r}")
    return identifier
