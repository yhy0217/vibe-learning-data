"""Shared dataclass for verifier error reporting."""

from dataclasses import dataclass
from pathlib import Path
from typing import Literal

LintSeverity = Literal["error", "warning", "info"]


@dataclass(frozen=True)
class LintError:
    """A single lint/validation finding. Used by all verifiers and Trunk."""

    path: Path
    line: int  # 1-based; 0 when unknown
    column: int  # 1-based; 0 when unknown
    message: str
    code: str  # e.g. rule id for Trunk display
    severity: LintSeverity = "error"
