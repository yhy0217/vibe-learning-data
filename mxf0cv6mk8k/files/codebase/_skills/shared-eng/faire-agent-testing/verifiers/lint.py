"""
Lint Verifier

Enforces structural and quality rules for faire-agent YAML profiles.
Rules are configurable via rules.yaml.
"""

from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Tuple

import yaml
from jinja2 import Environment, TemplateSyntaxError, meta, nodes

from ._common import LintError
from .schema import linked_output_names

# Default rules if rules.yaml is not found
DEFAULT_RULES = [
    {
        "id": "description-min-length",
        "description": "Enforce a minimum length for the top-level description field",
        "severity": "error",
        "check": "description_min_length",
        "params": {"min_length": 10},
    },
    {
        "id": "system-prompt-min-length",
        "description": "Enforce a minimum length for defaults.system_prompt content",
        "severity": "error",
        "check": "system_prompt_min_length",
        "params": {"min_length": 20},
    },
    {
        "id": "operations-minimum",
        "description": "Require at least one operation entry in the profile",
        "severity": "error",
        "check": "operations_not_empty",
        "params": {},
    },
    {
        "id": "operation-prompt-min-length",
        "description": "Enforce a minimum length for each operation prompt",
        "severity": "error",
        "check": "operation_prompt_min_length",
        "params": {"min_length": 20},
    },
    {
        "id": "jinja2-valid",
        "description": "Prompts must be valid Jinja2 templates",
        "severity": "error",
        "check": "jinja2_templates_valid",
        "params": {},
    },
]


def load_rules() -> List[Dict[str, Any]]:
    """Load lint rules from rules.yaml or use defaults."""
    rules_path = Path(__file__).parent.parent / "rules.yaml"

    if not rules_path.exists():
        return DEFAULT_RULES

    try:
        with open(rules_path) as f:
            config = yaml.safe_load(f) or {}
            return config.get("rules", DEFAULT_RULES)
    except yaml.YAMLError:
        return DEFAULT_RULES
    except OSError:
        return DEFAULT_RULES


def _load_agent(agent_path: Path) -> Dict[str, Any]:
    with open(agent_path) as f:
        return yaml.safe_load(f)


def _find_agents_root(agent_path: Path) -> Path:
    for parent in agent_path.parents:
        if parent.name == "agents" and parent.parent.name == ".agent-profiles":
            return parent
    return agent_path.parent


def _iter_operation_prompts(
    agent: Dict[str, Any],
) -> Iterable[Tuple[str, str, Optional[str]]]:
    operations = agent.get("operations")
    if isinstance(operations, list):
        for idx, op in enumerate(operations):
            prompt = op.get("prompt")
            if prompt is not None:
                loop_var = None
                if "for_each" in op or "for_each_as" in op:
                    loop_var = op.get("for_each_as", "item")
                yield f"operations[{idx}].prompt", prompt, loop_var
    elif isinstance(operations, dict):
        for key, op in operations.items():
            if not isinstance(op, dict):
                continue
            prompt = op.get("prompt")
            if prompt is not None:
                loop_var = None
                loop_cfg = op.get("for")
                if isinstance(loop_cfg, dict):
                    loop_var = loop_cfg.get("var", "item")
                yield f"operations.{key}.prompt", prompt, loop_var


def _collect_operation_ids(agent: Dict[str, Any]) -> List[str]:
    operations = agent.get("operations")
    ids: List[str] = []
    if isinstance(operations, list):
        for op in operations:
            if isinstance(op, dict) and op.get("operation_id"):
                ids.append(str(op["operation_id"]))
    elif isinstance(operations, dict):
        ids.extend(str(key) for key in operations.keys())
    return ids


def _collect_operation_outputs(
    agent: Dict[str, Any], agent_path: Optional[Path] = None
) -> Dict[str, set]:
    """Map each operation id to the output names it declares.

    Inline outputs are the mapping's keys. `outputs: <file>` declares the root
    properties of the linked schema, read the way the runtime expands it. A
    link the runtime would reject is skipped here: the schema verifier reports
    it.
    """
    outputs: Dict[str, set] = {}
    operations = agent.get("operations")
    # V1: operations is a list; use explicit operation_id for output refs.
    if isinstance(operations, list):
        entries = [
            (op.get("operation_id"), op) for op in operations if isinstance(op, dict)
        ]
    # V2: operations is a dict; keys are operation IDs.
    elif isinstance(operations, dict):
        entries = [(key, op) for key, op in operations.items() if isinstance(op, dict)]
    else:
        return outputs
    for op_id, op in entries:
        if not op_id:
            continue
        names = _output_names(op.get("outputs"), agent_path)
        if names is not None:
            outputs[str(op_id)] = names
    return outputs


def _output_names(declared: Any, agent_path: Optional[Path]) -> Optional[set]:
    if not declared:
        return set()
    if isinstance(declared, dict):
        return set(declared.keys())
    if isinstance(declared, str) and agent_path is not None:
        return linked_output_names(agent_path, declared)
    return None


def _collect_input_variables(agent: Dict[str, Any]) -> List[str]:
    input_schema = agent.get("input_schema") or {}
    properties = input_schema.get("properties") or {}
    if isinstance(properties, dict):
        return [str(key) for key in properties.keys()]
    return []


def _collect_loop_variables(agent: Dict[str, Any]) -> List[str]:
    loop_vars: List[str] = []
    operations = agent.get("operations")
    if isinstance(operations, list):
        for op in operations:
            if not isinstance(op, dict):
                continue
            if "for_each" in op or "for_each_as" in op:
                loop_vars.append(op.get("for_each_as", "item"))
    elif isinstance(operations, dict):
        for op in operations.values():
            if not isinstance(op, dict):
                continue
            loop_cfg = op.get("for")
            if isinstance(loop_cfg, dict):
                loop_vars.append(loop_cfg.get("var", "item"))
    return loop_vars


def _collect_template_usage(
    template: str, env: Environment
) -> Tuple[set, set, bool, set]:
    ast = env.parse(template)
    variables = set(meta.find_undeclared_variables(ast))
    filters = {node.name for node in ast.find_all(nodes.Filter)}
    output_refs = set()
    for node in ast.find_all(nodes.Getattr):
        base = node.node
        if isinstance(base, nodes.Name):
            output_refs.add((base.name, node.attr))
    has_includes = any(
        True for _ in ast.find_all((nodes.Include, nodes.Import, nodes.FromImport))
    )
    return variables, filters, has_includes, output_refs


def _validate_prompt_template(
    label: str,
    template: str,
    allowed_vars: set,
    allowed_filters: set,
    operation_outputs: Dict[str, set],
    env: Environment,
    errors: List[str],
) -> None:
    try:
        variables, filters, has_includes, output_refs = _collect_template_usage(
            template, env
        )
        if has_includes:
            errors.append(f"{label}: includes/imports are not allowed")
        unknown_vars = variables - allowed_vars
        if unknown_vars:
            errors.append(
                f"{label}: unknown variables: " + ", ".join(sorted(unknown_vars))
            )
        unknown_outputs = [
            f"{base}.{attr}"
            for base, attr in sorted(output_refs)
            if base in operation_outputs
            and attr not in operation_outputs.get(base, set())
        ]
        if unknown_outputs:
            errors.append(
                f"{label}: unknown output keys: " + ", ".join(unknown_outputs)
            )
        unknown_filters = filters - allowed_filters
        if unknown_filters:
            errors.append(
                f"{label}: unknown filters: " + ", ".join(sorted(unknown_filters))
            )
    except TemplateSyntaxError as e:
        if "No filter named" in e.message:
            errors.append(f"{label}: unknown filters: {e.message}")
        else:
            errors.append(f"{label}: {e.message}")


def check_description_min_length(
    agent: Dict[str, Any], params: Dict[str, Any]
) -> Tuple[bool, str]:
    min_length = params.get("min_length", 10)
    desc = agent.get("description") or ""
    if len(desc) >= min_length:
        return True, f"Description length: {len(desc)} chars"
    return False, f"Description too short: {len(desc)} chars (min: {min_length})"


def check_system_prompt_min_length(
    agent: Dict[str, Any], params: Dict[str, Any]
) -> Tuple[bool, str]:
    min_length = params.get("min_length", 20)
    defaults = agent.get("defaults") or {}
    system_prompt = defaults.get("system_prompt") or ""
    if len(system_prompt) >= min_length:
        return True, f"System prompt length: {len(system_prompt)} chars"
    return (
        False,
        f"System prompt too short: {len(system_prompt)} chars (min: {min_length})",
    )


def check_operations_not_empty(
    agent: Dict[str, Any], params: Dict[str, Any]
) -> Tuple[bool, str]:
    operations = agent.get("operations")
    if isinstance(operations, list) and len(operations) > 0:
        return True, f"{len(operations)} operation(s)"
    if isinstance(operations, dict) and len(operations.keys()) > 0:
        return True, f"{len(operations.keys())} operation(s)"
    return False, "No operations defined"


def check_no_builtin_var_collisions(
    agent: Dict[str, Any], params: Dict[str, Any]
) -> Tuple[bool, str]:
    env = Environment(autoescape=False)  # nosec B701 - parsing plain-text prompts only
    builtins = set(params.get("allowed_variables", [])) | set(env.globals.keys())
    input_vars = set(_collect_input_variables(agent))
    operation_ids = set(_collect_operation_ids(agent))
    loop_vars = set(_collect_loop_variables(agent))

    collisions = sorted((input_vars | operation_ids | loop_vars) & builtins)
    if collisions:
        return False, "Declared variables collide with built-ins: " + ", ".join(
            collisions
        )
    return True, "No built-in variable collisions"


def check_operation_prompt_min_length(
    agent: Dict[str, Any], params: Dict[str, Any]
) -> Tuple[bool, str]:
    min_length = params.get("min_length", 20)
    prompts = list(_iter_operation_prompts(agent))
    if not prompts:
        return False, "No operation prompts found"
    too_short = []
    for key, prompt, _loop_var in prompts:
        if len(prompt) < min_length:
            too_short.append(f"{key} ({len(prompt)} chars)")
    if too_short:
        return False, f"Prompts too short (min {min_length}): {', '.join(too_short)}"
    return True, f"{len(prompts)} operation prompt(s) valid"


def check_delegates_exist(
    agent: Dict[str, Any], params: Dict[str, Any]
) -> Tuple[bool, str]:
    delegates = agent.get("delegates") or []
    if not delegates:
        return True, "No delegates"

    agent_path = params.get("_path")
    if not isinstance(agent_path, Path):
        return True, "Skipped (no path context)"

    agents_root = _find_agents_root(agent_path)
    missing = []

    for delegate in delegates:
        if not isinstance(delegate, str):
            missing.append(str(delegate))
            continue
        # ai-executor delegates are extensionless (e.g., "team-a/calculator")
        candidates = [
            agents_root / delegate,
            agents_root / f"{delegate}.yaml",
            agents_root / f"{delegate}.yml",
        ]
        if not any(path.exists() for path in candidates):
            missing.append(delegate)

    if missing:
        return False, f"Missing delegate(s): {', '.join(missing)}"
    return True, f"{len(delegates)} delegate(s) found"


def check_jinja2_templates_valid(
    agent: Dict[str, Any], params: Dict[str, Any]
) -> Tuple[bool, str]:
    env = Environment(autoescape=False)  # nosec B701 - parsing plain-text prompts only
    errors = []
    # Always allow Jinja built-in globals; config can add project-specific variables.
    built_in_variables = set(env.globals.keys())
    allowed_base = set(params.get("allowed_variables", [])) | built_in_variables
    configured_filters = set(params.get("allowed_filters", []))
    # Always allow Jinja built-in filters; config can add project-specific filters.
    allowed_filters = set(env.filters.keys()) | configured_filters
    for filter_name in configured_filters:
        if filter_name not in env.filters:
            env.filters[filter_name] = lambda value, *args, **kwargs: value
    input_vars = set(_collect_input_variables(agent))
    operation_ids = set(_collect_operation_ids(agent))
    agent_path = params.get("_path")
    operation_outputs = _collect_operation_outputs(
        agent, agent_path if isinstance(agent_path, Path) else None
    )
    base_allowed = allowed_base | input_vars | operation_ids

    defaults = agent.get("defaults") or {}
    system_prompt = defaults.get("system_prompt")
    if system_prompt:
        _validate_prompt_template(
            "defaults.system_prompt",
            system_prompt,
            allowed_base | input_vars,
            allowed_filters,
            operation_outputs,
            env,
            errors,
        )

    for key, prompt, loop_var in _iter_operation_prompts(agent):
        allowed_vars = set(base_allowed)
        if loop_var:
            allowed_vars.add(loop_var)
        _validate_prompt_template(
            key,
            prompt,
            allowed_vars,
            allowed_filters,
            operation_outputs,
            env,
            errors,
        )

    if errors:
        return False, "Invalid Jinja2 template(s): " + "; ".join(errors)
    return True, "All templates valid"


CHECKS = {
    "description_min_length": check_description_min_length,
    "system_prompt_min_length": check_system_prompt_min_length,
    "operations_not_empty": check_operations_not_empty,
    "no_builtin_var_collisions": check_no_builtin_var_collisions,
    "operation_prompt_min_length": check_operation_prompt_min_length,
    "jinja2_templates_valid": check_jinja2_templates_valid,
}


def verify_errors(agent_path: Path) -> List[LintError]:
    """
    Verify agent against lint rules; return one LintError per violation.
    For use by Trunk or other tooling that needs machine-readable output.
    """
    try:
        agent = _load_agent(agent_path)
    except FileNotFoundError as e:
        return [
            LintError(
                agent_path,
                0,
                0,
                f"Agent file not found: {e}",
                code="lint/file-not-found",
                severity="error",
            )
        ]
    except yaml.YAMLError as e:
        return [
            LintError(
                agent_path,
                0,
                0,
                f"Invalid YAML in agent file: {e}",
                code="lint/yaml-error",
                severity="error",
            )
        ]
    except Exception as e:
        return [
            LintError(
                agent_path,
                0,
                0,
                f"Unexpected lint error: {type(e).__name__}: {e}",
                code="lint/unexpected-error",
                severity="error",
            )
        ]

    if agent is None:
        return [
            LintError(
                agent_path, 0, 0, "Empty file", code="lint/empty-file", severity="error"
            )
        ]

    rules = load_rules()
    out: List[LintError] = []

    for rule in rules:
        check_name = rule.get("check")
        if check_name not in CHECKS:
            continue

        check_fn = CHECKS[check_name]
        params = dict(rule.get("params", {}))
        params["_path"] = agent_path

        passed, message = check_fn(agent, params)

        if not passed:
            severity = rule.get("severity", "warning")
            rule_id = rule.get("id", check_name)
            out.append(
                LintError(
                    agent_path, 1, 0, message, code=f"lint/{rule_id}", severity=severity
                )
            )

    return out


def verify(agent_path: Path) -> Tuple[bool, str, Optional[str]]:
    """
    Verify agent against lint rules.

    Returns:
        Tuple of (passed, message, details)
    """
    errors = verify_errors(agent_path)
    # Split into errors vs warnings by severity for backward-compatible message
    errs = [e for e in errors if e.severity == "error"]
    warns = [e for e in errors if e.severity != "error"]
    if errs:
        details = "\n".join(e.message for e in errs)
        if warns:
            details += "\n" + "\n".join(f"(warning) {e.message}" for e in warns)
        return False, f"{len(errs)} error(s), {len(warns)} warning(s)", details
    if warns:
        details = "\n".join(f"(warning) {e.message}" for e in warns)
        return True, f"Passed with {len(warns)} warning(s)", details
    return True, "All lint rules passed", None
