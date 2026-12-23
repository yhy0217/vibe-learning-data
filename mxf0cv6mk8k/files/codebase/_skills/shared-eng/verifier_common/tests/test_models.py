"""Tests for LintError and LintSeverity."""

from dataclasses import FrozenInstanceError
from pathlib import Path

import pytest

from verifier_common import LintError


def test_lint_error_required_fields():
    path = Path("/some/file.yaml")
    e = LintError(path=path, line=1, column=0, message="Something wrong", code="schema")
    assert e.path == path
    assert e.line == 1
    assert e.column == 0
    assert e.message == "Something wrong"
    assert e.code == "schema"
    assert e.severity == "error"


def test_lint_error_default_severity():
    path = Path("foo.md")
    e = LintError(path=path, line=2, column=5, message="Bad", code="lint")
    assert e.severity == "error"


def test_lint_error_explicit_severity():
    path = Path("bar.yaml")
    e = LintError(
        path=path,
        line=0,
        column=0,
        message="Warning",
        code="lint/rule-id",
        severity="warning",
    )
    assert e.severity == "warning"


def test_lint_error_frozen():
    path = Path("x.yaml")
    e = LintError(path=path, line=1, column=0, message="Err", code="code")
    with pytest.raises(FrozenInstanceError):
        e.message = "other"


def test_lint_error_info_severity():
    e = LintError(
        path=Path("a"), line=1, column=0, message="Note", code="info", severity="info"
    )
    assert e.severity == "info"
