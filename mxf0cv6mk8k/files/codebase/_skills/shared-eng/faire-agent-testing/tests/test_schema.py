"""Tests for schema validation."""

from pathlib import Path

import pytest
from verifiers import schema

FIXTURES = Path(__file__).parent / "fixtures"


def test_valid_agent_passes():
    passed, message, details = schema.verify(FIXTURES / "valid_agent.yaml")
    assert passed, f"Expected valid: {message} - {details}"


def test_invalid_agent_fails():
    passed, message, details = schema.verify(FIXTURES / "invalid_agent.yaml")
    assert not passed, "Expected invalid agent to fail"


def test_missing_file():
    passed, message, _ = schema.verify(Path("/nonexistent/agent.yaml"))
    assert not passed
    assert "not found" in message.lower()


def test_empty_file(tmp_path):
    empty = tmp_path / "empty.yaml"
    empty.write_text("")
    passed, message, _ = schema.verify(empty)
    assert not passed
    assert "empty" in message.lower()


def test_verify_errors_valid_returns_empty():
    errors = schema.verify_errors(FIXTURES / "valid_agent.yaml")
    assert errors == []


def test_verify_errors_invalid_returns_list():
    errors = schema.verify_errors(FIXTURES / "invalid_agent.yaml")
    assert len(errors) >= 1
    for e in errors:
        assert e.path == FIXTURES / "invalid_agent.yaml"
        assert e.line == 0 and e.column == 0
        assert isinstance(e.message, str) and len(e.message) > 0
        assert e.code.startswith("schema")


def test_verify_errors_missing_file():
    errors = schema.verify_errors(Path("/nonexistent/agent.yaml"))
    assert len(errors) == 1
    assert errors[0].message == "File not found"


def test_codex_agent_with_gpt_models_passes():
    passed, message, details = schema.verify(FIXTURES / "valid_codex_agent.yaml")
    assert passed, f"Expected valid Codex agent: {message} - {details}"


def test_cursor_agent_with_provider_models_and_params_passes():
    passed, message, details = schema.verify(FIXTURES / "valid_cursor_agent.yaml")
    assert passed, f"Expected valid Cursor agent: {message} - {details}"


def test_model_params_rejects_nested_values(tmp_path):
    """Values must be scalars — providers describe parameters as flat strings."""
    agent = tmp_path / "bad_model_params.yaml"
    agent.write_text(
        """\
name: Bad Model Params
description: model_params values must be scalars.
client_type: cursor
defaults:
  system_prompt: x
  model: grok-4.5
  model_params:
    effort:
      level: high
operations:
  op:
    description: op
    prompt: hi
"""
    )
    passed, message, details = schema.verify(agent)
    assert not passed
    assert "model_params" in f"{message} {details}".lower()


def test_operation_level_verify_passes_schema(tmp_path):
    agent = tmp_path / "op_verify.yaml"
    agent.write_text(
        """\
name: Op Verify
description: Schema accepts operation-level verify config.
defaults:
  system_prompt: Default system prompt.
operations:
  fetch:
    description: Fetch data
    prompt: Fetch it.
    verify:
      mode: only_script
      strict: true
      script: scripts/verify_fetch.py
      args:
        source-material: "{{ artifact_root }}/source_material.json"
"""
    )
    passed, message, details = schema.verify(agent)
    assert passed, f"Expected valid: {message} - {details}"


def test_operation_level_verify_requires_script_for_script_modes(tmp_path):
    agent = tmp_path / "op_verify_missing_script.yaml"
    agent.write_text(
        """\
name: Op Verify Missing Script
description: Schema rejects script verify modes without script path.
defaults:
  system_prompt: Default system prompt.
operations:
  fetch:
    description: Fetch data
    prompt: Fetch it.
    verify:
      mode: only_script
      strict: true
"""
    )
    passed, message, details = schema.verify(agent)
    assert not passed
    assert "script" in f"{message} {details}".lower()


def test_operation_level_system_prompt_passes_schema(tmp_path):
    agent = tmp_path / "op_system_prompt.yaml"
    agent.write_text(
        """\
name: Op System Prompt
description: Schema accepts operation-level system_prompt overrides.
defaults:
  system_prompt: Default system prompt.
operations:
  fetch:
    description: Fetch data
    prompt: Fetch it.
    system_prompt: Operation-specific system prompt.
"""
    )
    passed, message, details = schema.verify(agent)
    assert passed, f"Expected valid: {message} - {details}"


def test_invalid_client_type_fails(tmp_path):
    agent = tmp_path / "bad_client.yaml"
    agent.write_text(
        """\
name: Bad Client
description: Invalid client_type for schema test.
client_type: bogus
defaults:
  system_prompt: x
operations:
  op:
    description: op
    prompt: hi
"""
    )
    passed, message, _ = schema.verify(agent)
    assert not passed
    assert "client_type" in message.lower() or "bogus" in message.lower()


def _model_profile(model: str, client_type: str | None = None) -> str:
    lines = ["name: Model Gate", "description: d"]
    if client_type:
        lines.append(f"client_type: {client_type}")
    # Quoted: a Jinja value is a YAML flow mapping unquoted.
    lines += [
        "defaults:",
        "  system_prompt: x",
        f'  model: "{model}"',
        "operations:",
        "  op:",
        "    description: op",
        "    prompt: hi",
        "",
    ]
    return "\n".join(lines)


@pytest.mark.parametrize("client_type", [None, "claude", "codex"])
@pytest.mark.parametrize("model", ["sonnett", "opuss", "grok-4.5", "composer-2.5"])
def test_provider_native_ids_are_rejected_outside_cursor(tmp_path, client_type, model):
    """Only cursor gets the permissive id pattern.

    Cursor ids are checked against the authenticated catalog when the run
    starts, so the schema can afford to admit anything id-shaped there. Claude
    and Codex have no such check, and a permissive pattern let a typo like
    `sonnett` validate and then fail mid-run.
    """
    agent = tmp_path / "m.yaml"
    agent.write_text(_model_profile(model, client_type))

    passed, _message, _details = schema.verify(agent)

    assert not passed


@pytest.mark.parametrize("model", ["grok-4.5", "composer-2.5", "gemini-3.1-pro"])
def test_provider_native_ids_are_accepted_for_cursor(tmp_path, model):
    agent = tmp_path / "m.yaml"
    agent.write_text(_model_profile(model, "cursor"))

    passed, message, details = schema.verify(agent)

    assert passed, f"{message} - {details}"


@pytest.mark.parametrize(
    ("model", "client_type"),
    [
        ("sonnet", None),
        ("claude-opus-4-8", None),
        ("gpt-5.4-mini", "codex"),
        ("{{ review_model }}", None),
    ],
)
def test_established_model_spellings_still_validate(tmp_path, model, client_type):
    agent = tmp_path / "m.yaml"
    agent.write_text(_model_profile(model, client_type))

    passed, message, details = schema.verify(agent)

    assert passed, f"{message} - {details}"


@pytest.mark.parametrize(
    "operations_block",
    [
        'operations:\n  op:\n    description: op\n    prompt: hi\n    model: "grok-4.5"\n',
        'operations:\n  - description: op\n    prompt: hi\n    model: "grok-4.5"\n',
    ],
)
def test_the_gate_reaches_operation_level_models(tmp_path, operations_block):
    """Both operation shapes, not just `defaults.model`."""
    agent = tmp_path / "m.yaml"
    agent.write_text(
        "name: Op Gate\ndescription: d\ndefaults:\n  system_prompt: x\n"
        + operations_block
    )

    passed, _message, _details = schema.verify(agent)

    assert not passed


def test_runtime_output_keywords_and_effort_pass_schema(tmp_path):
    """The gate accepts every field the ai-executor runtime accepts.

    `enum`, `items`, `properties`, `required`, `default` and `nullable` on
    an output field, `effort` and `eager_skills` on an
    operation, `skills` under defaults, and the `fable` and effort-suffixed
    model names all load in ai-executor. A gate that rejects them blocks
    authors from features the runtime already has.
    """
    agent = tmp_path / "runtime_parity.yaml"
    agent.write_text(
        """\
name: Runtime Parity
description: Uses every field the runtime accepts today.
defaults:
  system_prompt: Default system prompt for the parity check.
  model: fable
  effort: high
  skills: [gh-stack]
operations:
  classify:
    description: Classify the input with a constrained output.
    prompt: Classify the input and report the result as declared.
    model: opus-max
    effort: medium
    eager_skills: [gh-stack]
    outputs:
      severity:
        type: string
        enum: [low, medium, high]
        description: Severity bucket.
      culprits:
        type: array
        items:
          type: string
        required: false
      details:
        type: object
        nullable: true
        properties:
          count: { type: integer, default: 0 }
"""
    )
    passed, message, details = schema.verify(agent)
    assert passed, f"Expected valid: {message} - {details}"


INVESTIGATION_SCHEMA = {
    "$schema": "https://json-schema.org/draft/2020-12/schema",
    "$id": "investigation.schema.json",
    "type": "object",
    "required": ["root_cause"],
    "$defs": {
        "change": {
            "type": "object",
            "properties": {"repo": {"type": "string"}, "sha": {"type": "string"}},
            "required": ["repo"],
        },
        "result": {
            "$anchor": "result",
            "type": "object",
            "properties": {"verdict": {"type": "string"}},
        },
    },
    "properties": {
        "root_cause": {"type": "string", "description": "Why it failed."},
        "suspected_change": {"$ref": "#/$defs/change"},
        "axis": {"$ref": "quality-axis.schema.json"},
    },
}

AXIS_SCHEMA = {
    "type": "object",
    "required": ["verdict"],
    "properties": {"verdict": {"type": "string", "enum": ["pass", "fail"]}},
}


def _write_contracts(tmp_path):
    import json

    contracts = tmp_path / "contracts"
    contracts.mkdir()
    (contracts / "investigation.schema.json").write_text(
        json.dumps(INVESTIGATION_SCHEMA)
    )
    (contracts / "quality-axis.schema.json").write_text(json.dumps(AXIS_SCHEMA))
    return contracts


def _agent_with_outputs(tmp_path, outputs_block):
    agent = tmp_path / "linked.yaml"
    agent.write_text(
        f"""\
name: Inline Outputs
description: Declares outputs inline, one field at a time.
defaults:
  system_prompt: Default system prompt for the field check.
operations:
  investigate:
    description: Investigate and report the result as declared.
    prompt: Investigate the failure and report the result as declared.
    outputs:
{outputs_block}"""
    )
    return agent


def _agent_with_link(tmp_path, link):
    agent = tmp_path / "linked.yaml"
    agent.write_text(
        f"""\
name: Linked Outputs
description: Links one schema file for all of an operation's outputs.
defaults:
  system_prompt: Default system prompt for the link check.
operations:
  investigate:
    description: Investigate and report the result as declared.
    prompt: Investigate the failure and report the result as declared.
    outputs: {link}
"""
    )
    return agent


@pytest.mark.parametrize(
    "link",
    [
        "contracts/investigation.schema.json",
        "contracts/investigation.schema.json#/properties/suspected_change",
        "contracts/investigation.schema.json#result",
        "contracts/quality-axis.schema.json",
    ],
)
def test_outputs_link_passes_schema(tmp_path, link):
    """An operation links one file for all of its outputs, as the runtime allows.

    The file's root, a `#/pointer` or a `#anchor` selects an object schema
    whose properties become the output fields. The gate opens the file, as the
    runtime does, so the files exist here.
    """
    _write_contracts(tmp_path)
    passed, message, details = schema.verify(_agent_with_link(tmp_path, link))
    assert passed, f"Expected valid: {message} - {details}"


def test_root_reached_through_a_ref_passes_schema(tmp_path):
    """The runtime inlines a `$ref` root before it reads the properties."""
    import json

    contracts = _write_contracts(tmp_path)
    (contracts / "via-ref.schema.json").write_text(
        json.dumps(
            {
                "$ref": "#/$defs/result",
                "description": "The result.",
                "$defs": {
                    "result": {
                        "type": "object",
                        "properties": {"ok": {"type": "boolean"}},
                    }
                },
            }
        )
    )
    agent = _agent_with_link(tmp_path, "contracts/via-ref.schema.json")
    passed, message, details = schema.verify(agent)
    assert passed, f"Expected valid: {message} - {details}"


@pytest.mark.parametrize(
    "field_block",
    [
        pytest.param(
            """\
      shape:
        type: object
        schema: contracts/shape.schema.json
""",
            id="type-and-schema",
        ),
        pytest.param(
            """\
      shape:
        schema: contracts/shape.schema.json
""",
            id="schema-only",
        ),
        pytest.param(
            """\
      shape:
        description: No type.
""",
            id="no-type",
        ),
        pytest.param(
            """\
      shape:
        type: array
        items:
          enum: [a, b]
""",
            id="nested-no-type",
        ),
        pytest.param(
            """\
      shape:
        _model_schema: { type: string }
        _resolved_schema: { type: string }
""",
            id="runtime-keys",
        ),
        pytest.param(
            """\
      shape:
        type: object
        properties:
          inner:
            type: string
            _model_schema: { type: string }
""",
            id="nested-runtime-key",
        ),
    ],
)
def test_output_field_declares_its_shape_inline(tmp_path, field_block):
    """An inline field names its type. It never links a file or carries the runtime's keys."""
    agent = _agent_with_outputs(tmp_path, field_block)
    passed, _, _ = schema.verify(agent)
    assert not passed, "Expected the field to fail the gate"


def test_field_rules_carry_the_runtime_guidance(tmp_path):
    """The gate names the whole-file form for a field link and the reserved runtime keys."""
    agent = _agent_with_outputs(
        tmp_path,
        """\
      shape:
        type: object
        schema: contracts/shape.schema.json
      expanded:
        type: object
        _model_schema: { type: string }
""",
    )
    passed, message, details = schema.verify(agent)
    assert not passed
    report = f"{message}\n{details}"
    assert "outputs > shape > schema: a field cannot link a schema file" in report
    assert (
        "outputs > expanded: uses _model_schema, which the runtime reserves" in report
    )


@pytest.mark.parametrize(
    ("files", "link", "fragment"),
    [
        pytest.param(
            [], "contracts/missing.schema.json", "no file exists", id="missing-file"
        ),
        pytest.param(
            [("contracts/broken.json", "{not json")],
            "contracts/broken.json",
            "not valid JSON",
            id="invalid-json",
        ),
        pytest.param(
            [("contracts/bad.schema.json", '{"type": 42}')],
            "contracts/bad.schema.json",
            "not a valid JSON Schema",
            id="invalid-schema",
        ),
        pytest.param(
            [
                (
                    "contracts/draft7.schema.json",
                    '{"$schema": "http://json-schema.org/draft-07/schema#", "type": "object"}',
                )
            ],
            "contracts/draft7.schema.json",
            "must be JSON Schema 2020-12",
            id="other-dialect",
        ),
        pytest.param(
            [],
            "contracts/investigation.schema.json#/properties/nope",
            "does not exist",
            id="missing-fragment",
        ),
        pytest.param(
            [],
            "contracts/investigation.schema.json#nope",
            "no anchor 'nope'",
            id="missing-root-anchor",
        ),
        pytest.param(
            [],
            "contracts/investigation.schema.json#properties/root_cause",
            "neither a JSON pointer",
            id="fragment-without-slash",
        ),
        pytest.param(
            [("contracts/never.schema.json", "false")],
            "contracts/never.schema.json",
            "accepts no value",
            id="false-schema",
        ),
        pytest.param(
            [("contracts/anything.schema.json", "true")],
            "contracts/anything.schema.json",
            "not an object schema with properties",
            id="true-schema",
        ),
        pytest.param(
            [("contracts/scalar.schema.json", '{"type": "string"}')],
            "contracts/scalar.schema.json",
            "not an object schema with properties",
            id="root-not-object",
        ),
        pytest.param(
            [("contracts/empty.schema.json", '{"type": "object", "properties": {}}')],
            "contracts/empty.schema.json",
            "declares no properties",
            id="no-properties",
        ),
        pytest.param(
            [
                (
                    "contracts/required.schema.json",
                    '{"type": "object", "properties": {"a": {"type": "string"}}, "required": ["b"]}',
                )
            ],
            "contracts/required.schema.json",
            "root requires b",
            id="required-without-property",
        ),
        pytest.param(
            [
                (
                    "contracts/never-property.schema.json",
                    '{"type": "object", "properties": {"a": false}}',
                )
            ],
            "contracts/never-property.schema.json",
            "property 'a' is the schema false",
            id="property-false",
        ),
        pytest.param(
            [
                (
                    "contracts/ref-constraints.schema.json",
                    '{"$ref": "#/$defs/r", "required": ["x"], "$defs": {"r": {"type": "object",'
                    ' "properties": {"x": {"type": "string"}}}}}',
                )
            ],
            "contracts/ref-constraints.schema.json",
            "combines $ref with other constraints",
            id="ref-root-with-constraints",
        ),
        pytest.param([], "/etc/passwd", "absolute path", id="absolute-path"),
        pytest.param(
            [],
            "../outside.schema.json",
            "outside the profile's repository",
            id="escapes",
        ),
        pytest.param(
            [], "contracts/{{ name }}.schema.json", "template variable", id="templated"
        ),
        pytest.param(
            [
                (
                    "contracts/remote.schema.json",
                    '{"type": "object", "properties": {"a": {"$ref": "https://example.test/x.json"}}}',
                )
            ],
            "contracts/remote.schema.json",
            "remote reference",
            id="remote-ref",
        ),
        pytest.param(
            [
                (
                    "contracts/sibling.schema.json",
                    '{"type": "object", "properties": {"a": {"$ref": "nowhere.schema.json"}}}',
                )
            ],
            "contracts/sibling.schema.json",
            "missing file",
            id="missing-sibling-ref",
        ),
        pytest.param(
            [
                (
                    "contracts/pointer.schema.json",
                    '{"type": "object", "properties": {"a": {"$ref": "#/$defs/nope"}}}',
                )
            ],
            "contracts/pointer.schema.json",
            "fragment '#/$defs/nope' does not exist",
            id="missing-pointer-ref",
        ),
        pytest.param(
            [
                (
                    "contracts/chain-a.schema.json",
                    '{"type": "object", "properties": {"b": {"$ref": "chain-b.schema.json"}}}',
                ),
                (
                    "contracts/chain-b.schema.json",
                    '{"type": "object", "properties": {"c": {"$ref": "nowhere.schema.json"}}}',
                ),
            ],
            "contracts/chain-a.schema.json",
            "missing file",
            id="chained-ref-missing-two-hops-away",
        ),
        pytest.param(
            [
                (
                    "contracts/unrelated-id.schema.json",
                    '{"type": "object", "$defs": {"x": {"$id": "x.schema.json", "type": "string"}},'
                    ' "properties": {"a": {"$ref": "#/$defs/nope"}}}',
                )
            ],
            "contracts/unrelated-id.schema.json",
            "fragment '#/$defs/nope' does not exist",
            id="broken-ref-next-to-unrelated-nested-id",
        ),
        pytest.param(
            [
                (
                    "contracts/dynamic.schema.json",
                    '{"type": "object", "properties": {"a": {"$dynamicRef": "#node"}}}',
                )
            ],
            "contracts/dynamic.schema.json",
            "dynamicRef",
            id="dynamic-ref",
        ),
        pytest.param(
            [
                (
                    "contracts/anchor.schema.json",
                    '{"type": "object", "properties": {"a": {"$ref": "#nope"}}}',
                )
            ],
            "contracts/anchor.schema.json",
            "no anchor 'nope'",
            id="missing-anchor",
        ),
        pytest.param(
            [
                (
                    "contracts/recursive.schema.json",
                    '{"$defs": {"node": {"type": "object", "properties": {"children": '
                    '{"type": "array", "items": {"$ref": "#/$defs/node"}}}}},'
                    ' "type": "object", "properties": {"tree": {"$ref": "#/$defs/node"}}}',
                )
            ],
            "contracts/recursive.schema.json",
            "Recursive schemas are not supported",
            id="recursive-schema",
        ),
        pytest.param(
            [
                (
                    "contracts/embedded-dialect.schema.json",
                    '{"type": "object", "properties": {"a": {"$id": "a.schema.json", '
                    '"$schema": "http://json-schema.org/draft-07/schema#", "type": "string"}}}',
                )
            ],
            "contracts/embedded-dialect.schema.json",
            "must be JSON Schema 2020-12",
            id="embedded-resource-dialect",
        ),
    ],
)
def test_outputs_link_the_runtime_rejects_fails_the_gate(
    tmp_path, files, link, fragment
):
    """The gate walks every linked file the way the runtime does and rejects what it rejects."""
    _write_contracts(tmp_path)
    (tmp_path / "outside.schema.json").write_text('{"type": "object"}')
    for relative, content in files:
        (tmp_path / relative).write_text(content)
    passed, message, details = schema.verify(_agent_with_link(tmp_path, link))
    assert not passed, "Expected the link to fail the gate"
    assert fragment in f"{message}\n{details}"


def test_link_scopes_the_runtime_accepts_pass_the_gate(tmp_path):
    """Relative `$id` scopes, absolute `$id` names, anchors and chained sibling refs all resolve."""
    import json

    _write_contracts(tmp_path)
    contracts = tmp_path / "contracts"
    (contracts / "sub").mkdir()
    (contracts / "sub" / "leaf.schema.json").write_text('{"type": "integer"}')
    (contracts / "scoped.schema.json").write_text(
        json.dumps(
            {
                "$id": "scoped.schema.json",
                "type": "object",
                "properties": {
                    "a": {
                        "$id": "sub/",
                        "type": "object",
                        "$defs": {
                            "flag": {"type": "boolean"},
                            "s": {"$anchor": "s", "type": "string"},
                            "n": {"$dynamicAnchor": "n", "type": "number"},
                        },
                        "properties": {
                            "leaf": {"$ref": "leaf.schema.json"},
                            "flag": {"$ref": "#/$defs/flag"},
                            "c": {"$ref": "#s"},
                            "e": {"$ref": "#n"},
                        },
                    },
                    "b": {
                        "$id": "https://example.test/b.schema.json",
                        "type": "object",
                        "properties": {"c": {"$ref": "quality-axis.schema.json"}},
                    },
                    "chain": {"$ref": "investigation.schema.json#/properties/axis"},
                },
            }
        )
    )
    # The root's relative $id moves the base for the anchored object's refs too.
    (contracts / "anchored.schema.json").write_text(
        json.dumps(
            {
                "$id": "sub/anchored.schema.json",
                "type": "object",
                "properties": {"r": {"$ref": "#result"}},
                "$defs": {
                    "result": {
                        "$anchor": "result",
                        "type": "object",
                        "properties": {"leaf": {"$ref": "leaf.schema.json"}},
                    }
                },
            }
        )
    )
    for link in (
        "contracts/scoped.schema.json",
        "contracts/scoped.schema.json#/properties/a",
        "contracts/anchored.schema.json#result",
    ):
        passed, message, details = schema.verify(_agent_with_link(tmp_path, link))
        assert passed, f"Expected valid for {link}: {message} - {details}"


def test_ref_inside_literal_data_is_not_a_reference(tmp_path):
    """A `$ref` key under `const` or `enum` is data. The gate does not resolve it."""
    import json

    contracts = tmp_path / "contracts"
    contracts.mkdir()
    (contracts / "literal.schema.json").write_text(
        json.dumps(
            {"type": "object", "properties": {"kind": {"const": {"$ref": "ticket-1"}}}}
        )
    )
    agent = _agent_with_link(tmp_path, "contracts/literal.schema.json")
    passed, message, details = schema.verify(agent)
    assert passed, f"Expected valid: {message} - {details}"


def test_linked_output_names_follow_the_expansion(tmp_path):
    """The lint verifier reads the same names the runtime publishes."""
    _write_contracts(tmp_path)
    agent = _agent_with_link(tmp_path, "contracts/investigation.schema.json")
    assert schema.linked_output_names(agent, "contracts/investigation.schema.json") == {
        "root_cause",
        "suspected_change",
        "axis",
    }
    assert schema.linked_output_names(
        agent, "contracts/investigation.schema.json#/properties/suspected_change"
    ) == {"repo", "sha"}
    assert schema.linked_output_names(agent, "contracts/missing.schema.json") is None


def test_response_format_is_rejected(tmp_path):
    """ai-executor has no `response_format`; a profile that carries it fails to load."""
    agent = tmp_path / "response_format.yaml"
    agent.write_text(
        """\
name: Response Format
description: response_format is not a runtime field.
defaults:
  system_prompt: Default system prompt for the parity check.
operations:
  summarize:
    description: Summarize the input as JSON.
    prompt: Summarize the input and respond with only a JSON object.
    response_format: json_object
"""
    )
    passed, message, details = schema.verify(agent)
    assert not passed
    assert "response_format" in f"{message} {details}"


def test_mcp_idle_timeout_ms_is_rejected(tmp_path):
    """ai-executor rejects a top-level `mcp_idle_timeout_ms`; use mcpServers.*.timeout."""
    agent = tmp_path / "idle_timeout.yaml"
    agent.write_text(
        """\
name: Idle Timeout
description: mcp_idle_timeout_ms is not a runtime field.
mcp_idle_timeout_ms: 600000
defaults:
  system_prompt: Default system prompt for the parity check.
operations:
  step:
    description: A single step.
    prompt: Do the single step and report back.
"""
    )
    passed, message, details = schema.verify(agent)
    assert not passed
    assert "mcp_idle_timeout_ms" in f"{message} {details}"


def test_timeout_seconds_is_rejected_on_prompt_operations(tmp_path):
    """ai-executor accepts `timeout_seconds` only next to `script:`."""
    agent = tmp_path / "prompt_timeout.yaml"
    agent.write_text(
        """\
name: Prompt Timeout
description: timeout_seconds belongs to script operations only.
defaults:
  system_prompt: Default system prompt for the parity check.
operations:
  classify:
    description: A prompt operation with a script-only key.
    prompt: Classify the input and report the result as declared.
    timeout_seconds: 60
"""
    )
    passed, message, details = schema.verify(agent)
    assert not passed
    assert "timeout_seconds" in f"{message} {details}"


def test_effort_outside_the_enum_is_rejected(tmp_path):
    agent = tmp_path / "bad_effort.yaml"
    agent.write_text(
        """\
name: Bad Effort
description: effort must be one of the runtime's levels.
defaults:
  system_prompt: Default system prompt for the parity check.
  effort: extreme
operations:
  step:
    description: A single step.
    prompt: Do the single step and report back.
"""
    )
    passed, message, details = schema.verify(agent)
    assert not passed
    assert "effort" in f"{message} {details}"


def _effort_profile(*, top: str = "", defaults: str = "", operation: str = "") -> str:
    """Build a small profile around one operation for the effort rule tests."""
    return (
        "name: Effort Parity\n"
        "description: Mirrors the runtime rule for effort against the model.\n"
        f"{top}"
        "defaults:\n"
        "  system_prompt: Default system prompt for the parity check.\n"
        f"{defaults}"
        "operations:\n"
        "  step:\n"
        "    description: A single step.\n"
        "    prompt: Do the single step and report back.\n"
        f"{operation}"
    )


# Each case below was run through `faire-bot validate` on ai-executor main.
# The runtime merges an operation's model and effort with the defaults, then
# rejects `max` on `sonnet` and `haiku`. It checks short names only.
RUNTIME_REJECTS_EFFORT = {
    "defaults sonnet with defaults max": dict(
        defaults="  model: sonnet\n  effort: max\n"
    ),
    "defaults haiku with operation max": dict(
        defaults="  model: haiku\n", operation="    effort: max\n"
    ),
    "operation sonnet with operation max": dict(
        operation="    model: sonnet\n    effort: max\n"
    ),
    "compound sonnet-high with operation max": dict(
        defaults="  model: sonnet-high\n", operation="    effort: max\n"
    ),
    "defaults opus max with operation sonnet": dict(
        defaults="  model: opus\n  effort: max\n", operation="    model: sonnet\n"
    ),
    "defaults max without model with operation sonnet": dict(
        defaults="  effort: max\n", operation="    model: sonnet\n"
    ),
    "compound sonnet-max": dict(defaults="  model: sonnet-max\n"),
}

RUNTIME_ACCEPTS_EFFORT = {
    "operation max without any model": dict(operation="    effort: max\n"),
    "version string with max": dict(
        defaults="  model: claude-sonnet-4-5\n", operation="    effort: max\n"
    ),
    "codex id with max": dict(
        top="client_type: codex\n",
        defaults="  model: gpt-5.5\n",
        operation="    effort: max\n",
    ),
    "cursor id with max": dict(
        top="client_type: cursor\n",
        defaults="  model: grok-4.5\n",
        operation="    effort: max\n",
    ),
    "template model with max": dict(
        defaults="  model: \"{{ pick_model | default('sonnet', true) }}\"\n",
        operation="    effort: max\n",
    ),
    "opus with max": dict(defaults="  model: opus\n", operation="    effort: max\n"),
    "fable with max": dict(defaults="  model: fable\n  effort: max\n"),
    "sonnet with xhigh": dict(defaults="  model: sonnet\n  effort: xhigh\n"),
    "compound opus-xhigh with operation max": dict(
        defaults="  model: opus-xhigh\n", operation="    effort: max\n"
    ),
    "defaults sonnet max overridden by operation model": dict(
        defaults="  model: sonnet\n  effort: max\n", operation="    model: opus\n"
    ),
    "defaults sonnet with operation opus max": dict(
        defaults="  model: sonnet\n", operation="    model: opus\n    effort: max\n"
    ),
    "defaults sonnet max overridden by operation effort": dict(
        defaults="  model: sonnet\n  effort: max\n", operation="    effort: high\n"
    ),
}


@pytest.mark.parametrize("case", sorted(RUNTIME_REJECTS_EFFORT))
def test_effort_the_runtime_rejects_fails_schema(tmp_path, case):
    agent = tmp_path / "effort.yaml"
    agent.write_text(_effort_profile(**RUNTIME_REJECTS_EFFORT[case]))
    passed, message, details = schema.verify(agent)
    assert not passed, f"{case}: expected the gate to reject: {message} - {details}"


@pytest.mark.parametrize("case", sorted(RUNTIME_ACCEPTS_EFFORT))
def test_effort_the_runtime_accepts_passes_schema(tmp_path, case):
    agent = tmp_path / "effort.yaml"
    agent.write_text(_effort_profile(**RUNTIME_ACCEPTS_EFFORT[case]))
    passed, message, details = schema.verify(agent)
    assert passed, f"{case}: expected valid: {message} - {details}"


def test_embedded_examples_validate():
    """Every example inside the schema must pass the schema.

    A profile author copies these. The top-level `$comment` on each example
    is a note for readers of the schema, and the root rejects it in a real
    profile, so the test drops that one key before validating.
    """
    from jsonschema import Draft202012Validator

    document = schema._load_schema()
    validator = Draft202012Validator(document)
    examples = document.get("examples", [])
    assert examples, "the schema ships no examples"
    for example in examples:
        instance = {k: v for k, v in example.items() if k != "$comment"}
        errors = [e.message for e in validator.iter_errors(instance)]
        assert not errors, f"example {example.get('name')!r}: {errors[:3]}"
