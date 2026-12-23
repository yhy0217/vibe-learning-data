"""Tests for lint validation."""

from pathlib import Path

from verifiers import lint

FIXTURES = Path(__file__).parent / "fixtures"


def test_verify_errors_valid_returns_empty():
    errors = lint.verify_errors(FIXTURES / "lint_valid.yaml")
    assert errors == []


def test_verify_errors_invalid_returns_lint_errors():
    errors = lint.verify_errors(FIXTURES / "lint_invalid_delegate.yaml")
    assert len(errors) >= 1
    for e in errors:
        assert e.path == FIXTURES / "lint_invalid_delegate.yaml"
        assert e.code.startswith("lint/") or e.code == "lint"
        assert e.message
        assert e.severity in ("error", "warning")


def test_verify_errors_invalid_jinja_returns_lint_errors():
    errors = lint.verify_errors(FIXTURES / "lint_invalid_jinja.yaml")
    assert len(errors) >= 1
    assert any(
        "jinja" in e.message.lower() or "template" in e.message.lower() for e in errors
    )


def test_lint_valid_agent_passes():
    passed, message, details = lint.verify(FIXTURES / "lint_valid.yaml")
    assert passed, f"Expected lint to pass: {message} - {details}"


def test_lint_missing_delegate_fails():
    passed, message, details = lint.verify(FIXTURES / "lint_invalid_delegate.yaml")
    assert not passed, "Expected lint to fail on missing delegate"
    assert "delegate" in (details or "").lower()


def test_lint_invalid_jinja_fails():
    passed, message, details = lint.verify(FIXTURES / "lint_invalid_jinja.yaml")
    assert not passed, "Expected lint to fail on invalid Jinja2"
    assert "jinja" in (details or "").lower()


def test_lint_invalid_variable_fails():
    passed, _, details = lint.verify(FIXTURES / "lint_invalid_variable.yaml")
    assert not passed, "Expected lint to fail on unknown variable"
    assert "unknown variables" in (details or "").lower()


def test_lint_invalid_filter_fails():
    passed, _, details = lint.verify(FIXTURES / "lint_invalid_filter.yaml")
    assert not passed, "Expected lint to fail on unknown filter"
    assert "unknown filters" in (details or "").lower()


def test_lint_invalid_include_fails():
    passed, _, details = lint.verify(FIXTURES / "lint_invalid_include.yaml")
    assert not passed, "Expected lint to fail on include/import"
    assert "include" in (details or "").lower()


def test_lint_valid_outputs_passes():
    passed, message, details = lint.verify(FIXTURES / "lint_valid_outputs.yaml")
    assert passed, f"Expected lint to pass: {message} - {details}"


def test_lint_valid_loop_var_passes():
    passed, message, details = lint.verify(FIXTURES / "lint_valid_loop_var.yaml")
    assert passed, f"Expected lint to pass: {message} - {details}"


def test_lint_builtin_filter_passes():
    passed, message, details = lint.verify(FIXTURES / "lint_valid_builtin_filter.yaml")
    assert (
        passed
    ), f"Expected lint to pass for Jinja built-in filter: {message} - {details}"


def test_lint_builtin_variable_passes():
    passed, message, details = lint.verify(
        FIXTURES / "lint_valid_builtin_variable.yaml"
    )
    assert (
        passed
    ), f"Expected lint to pass for Jinja built-in variable: {message} - {details}"


def test_lint_invalid_output_key_fails():
    passed, _, details = lint.verify(FIXTURES / "lint_invalid_output_key.yaml")
    assert not passed, "Expected lint to fail on unknown output key"
    assert "unknown output keys" in (details or "").lower()


def test_lint_linked_outputs_declare_their_keys():
    """`outputs: <file>` declares the root properties of the file, as the runtime expands it."""
    passed, message, details = lint.verify(FIXTURES / "lint_valid_linked_outputs.yaml")
    assert passed, f"Expected lint to pass: {message} - {details}"


def test_lint_linked_output_key_outside_the_file_fails():
    passed, _, details = lint.verify(FIXTURES / "lint_invalid_linked_output_key.yaml")
    assert not passed, "Expected lint to fail on an output the file does not declare"
    assert "unknown output keys: fetch_details.nope" in (details or "")


def test_lint_builtin_collision_fails():
    passed, _, details = lint.verify(FIXTURES / "lint_invalid_builtin_collision.yaml")
    assert not passed, "Expected lint to fail on built-in collision"
    assert "collide" in (details or "").lower()
