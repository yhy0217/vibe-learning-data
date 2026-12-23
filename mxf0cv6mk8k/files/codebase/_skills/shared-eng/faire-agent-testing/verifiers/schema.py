"""
Schema Verifier - validates faire-agent YAML files against the JSON Schema.
"""

import json
import re
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, Iterator, List, Optional, Set, Tuple
from urllib.parse import unquote, urljoin, urlparse

import yaml
from jsonschema import Draft202012Validator, SchemaError

from ._common import REPO_ROOT, LintError

SCHEMA_PATH = REPO_ROOT / "faire-agent" / "schema" / "agent-profiles.schema.json"

# Public URL for the canonical schema (used instead of local file so validation stays up to date).
SCHEMA_URL = "https://pr-bot.webhook.faire.team/external/github/text/shared-eng/faire-agent/schema/agent-profiles.schema.json"


def _load_schema() -> dict:
    """Load agent profile schema, preferring the repo-local copy when present.

    Local-first keeps validation aligned with in-flight schema edits in
    shared-eng (e.g. new ``client_type`` or GPT model ids). Falls back to
    the published URL when the local file is absent (sparse checkouts).
    """
    if SCHEMA_PATH.is_file():
        with SCHEMA_PATH.open(encoding="utf-8") as f:
            return json.load(f)
    try:
        # B310: urlopen is safe here — we use a fixed HTTPS URL we control, not user input or file:/.
        with urllib.request.urlopen(SCHEMA_URL) as resp:  # nosec B310
            return json.load(resp)
    except OSError:
        pass
    with SCHEMA_PATH.open(encoding="utf-8") as f:
        return json.load(f)


# The ai-executor runtime accepts JSON Schema 2020-12 only for linked schemas.
SUPPORTED_DIALECT = "https://json-schema.org/draft/2020-12/schema"
# The runtime stops following $ref chains at this depth.
_MAX_REF_DEPTH = 32

# Keywords whose values are schemas. The $ref walk descends into these only,
# as the runtime does, so a $ref key inside literal data (const, enum,
# default, examples) stays data. $defs entries are checked where they are
# referenced, not where they are declared.
_SCHEMA_MAP_KEYWORDS = {
    "properties",
    "patternProperties",
    "dependentSchemas",
    "dependencies",
}
_SCHEMA_LIST_KEYWORDS = {"allOf", "anyOf", "oneOf", "prefixItems"}
# Keywords that annotate a schema without constraining the value. The runtime
# merges them onto a $ref target. Any other sibling of a $ref turns the node
# into an allOf, and an allOf root has no properties to expand.
_REF_SIBLING_ANNOTATIONS = {
    "$schema",
    "$id",
    "$defs",
    "definitions",
    "$comment",
    "$anchor",
    "$dynamicAnchor",
    "default",
    "examples",
    "deprecated",
    "readOnly",
    "writeOnly",
    "title",
    "description",
}
# A link fragment that does not start with "/" names an anchor.
_ANCHOR_NAME = re.compile(r"^[A-Za-z_][-A-Za-z0-9._]*$")
# Keys the runtime writes on a field expanded from `outputs: <file>`. An author
# never writes them, and the runtime rejects them in an inline field.
_RUNTIME_OUTPUT_SCHEMA_KEYS = ("_model_schema", "_resolved_schema")
_SCHEMA_VALUE_KEYWORDS = {
    "items",
    "additionalItems",
    "additionalProperties",
    "contains",
    "not",
    "if",
    "then",
    "else",
    "propertyNames",
    "unevaluatedItems",
    "unevaluatedProperties",
    "contentSchema",
}


def output_link_errors(agent_path: Path, agent_data: Any) -> List[str]:
    """Return one message per `outputs` declaration the ai-executor runtime would reject.

    An operation links one JSON Schema 2020-12 file for all of its outputs with
    `outputs: <file>`, or declares them inline. The link must name a file
    relative to the profile, inside the profile's repository. Its fragment, a
    `#/json/pointer` or a `#anchor`, must select an object schema with
    properties once every `$ref` below it resolves, and every root `required`
    name must be a property. An inline field never carries `schema` or the
    runtime's own `_model_schema` and `_resolved_schema` keys. The check
    mirrors the runtime loader, so the gate rejects what the runtime rejects
    instead of passing a profile that fails to load.
    """
    messages: List[str] = []
    operations = agent_data.get("operations") if isinstance(agent_data, dict) else None
    if isinstance(operations, dict):
        entries = list(operations.items())
    elif isinstance(operations, list):
        entries = [(str(index), op) for index, op in enumerate(operations, start=1)]
    else:
        return messages
    for label, op_data in entries:
        outputs = op_data.get("outputs") if isinstance(op_data, dict) else None
        where = f"operations > {label} > outputs"
        if isinstance(outputs, str):
            _, errors = _expand_link(agent_path, outputs)
            messages.extend(f"{where}: {message}" for message in errors)
        elif isinstance(outputs, dict):
            for path, field in _iter_output_fields(outputs):
                _inline_field_errors(field, f"{where} > {path}", messages)
    return messages


def _iter_output_fields(outputs: dict) -> Iterator[Tuple[str, dict]]:
    """Yield `(path, definition)` for every inline field, nested definitions included."""
    for name, field in outputs.items():
        yield from _iter_field(str(name), field)


def _iter_field(path: str, field: Any) -> Iterator[Tuple[str, dict]]:
    if not isinstance(field, dict):
        return
    yield path, field
    items = field.get("items")
    if isinstance(items, dict):
        yield from _iter_field(f"{path} > items", items)
    members = field.get("properties")
    if isinstance(members, dict):
        for name, member in members.items():
            yield from _iter_field(f"{path} > properties > {name}", member)


def _inline_field_errors(field: dict, where: str, messages: List[str]) -> None:
    """Record what the runtime rejects on one inline field.

    The JSON Schema already requires `type` and forbids `schema`. The `schema`
    message here adds the runtime's guidance, which the generic schema error
    does not carry.
    """
    if "schema" in field:
        messages.append(
            f"{where} > schema: a field cannot link a schema file. Link the file for all "
            "of the operation's outputs with 'outputs: <file>', or declare this field's "
            "shape inline"
        )
    reserved = [key for key in _RUNTIME_OUTPUT_SCHEMA_KEYS if key in field]
    if reserved:
        messages.append(
            f"{where}: uses {' and '.join(reserved)}, which the runtime reserves for a "
            "field expanded from 'outputs: <file>'. Declare the field's shape inline, or "
            "link a schema file for all of the operation's outputs"
        )


def _trust_root(agent_path: Path) -> Path:
    """The profile's git repository root, or its own directory outside a repository."""
    start = agent_path.resolve().parent
    for candidate in (start, *start.parents):
        if (candidate / ".git").exists():
            return candidate
    return start


def _resolve_relative_file(
    agent_path: Path, path_part: str
) -> Tuple[Optional[Path], Optional[str]]:
    """Resolve a path relative to the profile, inside its repository, to an existing file."""
    if Path(path_part).is_absolute() or path_part.startswith("~"):
        return (
            None,
            f"'{path_part}' is an absolute path. The path is relative to the profile file",
        )
    resolved = (agent_path.resolve().parent / path_part).resolve()
    root = _trust_root(agent_path)
    if not resolved.is_relative_to(root):
        return (
            None,
            f"'{path_part}' resolves to {resolved}, outside the profile's repository {root}",
        )
    if not resolved.is_file():
        return None, f"no file exists at {resolved}"
    return resolved, None


def _foreign_dialect(node: dict) -> Optional[str]:
    """Return the `$schema` of `node` when it is not JSON Schema 2020-12."""
    declared = node.get("$schema")
    if declared is None:
        return None
    if isinstance(declared, str) and declared.rstrip("#") == SUPPORTED_DIALECT:
        return None
    return str(declared)


def _load_schema_document(path: Path) -> Tuple[Any, Optional[str]]:
    """Load a linked file and check it is a JSON Schema 2020-12 document."""
    try:
        document = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        return None, f"{path} is not valid JSON: {exc}"
    if not isinstance(document, (dict, bool)):
        return None, f"{path} does not contain a JSON Schema (an object, true or false)"
    dialect = _foreign_dialect(document) if isinstance(document, dict) else None
    if dialect is not None:
        return None, (
            f"{path} declares $schema '{dialect}'. Linked schemas must be JSON Schema "
            f"2020-12 ({SUPPORTED_DIALECT})"
        )
    try:
        Draft202012Validator.check_schema(document)
    except SchemaError as exc:
        return None, f"{path} is not a valid JSON Schema: {exc.message}"
    return document, None


def _schema_id(node: dict) -> Optional[str]:
    """Return the node's `$id` when it starts a new resource, else None."""
    schema_id = node.get("$id")
    if not isinstance(schema_id, str) or not schema_id or schema_id.startswith("#"):
        return None
    return schema_id


@dataclass(frozen=True)
class _Scope:
    """The scope of a schema node, as the runtime tracks it.

    `resource` is the nearest enclosing resource: the schema object with the
    nearest `$id`, or the whole file. `#/...` and `#anchor` references point
    into it. `outer_base` is the base URI just outside the resource root.
    `base` is the base URI for relative paths at this node: the file, moved by
    every relative `$id` from the file down to this node. An absolute `$id`
    with a scheme other than `file` names the schema and does not move it.
    """

    resource: Any
    outer_base: str
    base: str

    def enter(self, node: dict) -> "_Scope":
        schema_id = _schema_id(node)
        if schema_id is None:
            return self
        base = self.base
        if urlparse(schema_id).scheme in ("", "file"):
            base = urljoin(self.base, schema_id)
        return _Scope(node, self.base, base)

    def at_resource(self) -> "_Scope":
        return _Scope(self.resource, self.outer_base, self.outer_base)


def _walk_pointer(scope: _Scope, pointer: str) -> Tuple[Any, _Scope, bool]:
    """Follow a JSON pointer from the scope's resource root.

    Returns the node, the scope its references use (with the `$id` of every
    ancestor applied), and whether the node exists.
    """
    node = scope.resource
    for raw in pointer.split("/")[1:] if pointer else []:
        segment = unquote(raw).replace("~1", "/").replace("~0", "~")
        if isinstance(node, dict) and segment in node:
            scope = scope.enter(node)
            node = node[segment]
        elif isinstance(node, list) and segment.isdigit() and int(segment) < len(node):
            node = node[int(segment)]
        else:
            return None, scope, False
    return node, scope, True


def _find_anchor(resource: dict, name: str) -> Optional[dict]:
    """Return the schema object in `resource` that declares the anchor `name`.

    `$dynamicAnchor` names a plain anchor too. Nested resources keep their own
    anchors and are not searched.
    """

    def search(node: Any, *, is_root: bool) -> Optional[dict]:
        if isinstance(node, list):
            for item in node:
                found = search(item, is_root=False)
                if found is not None:
                    return found
            return None
        if not isinstance(node, dict) or (not is_root and _schema_id(node) is not None):
            return None
        if node.get("$anchor") == name or node.get("$dynamicAnchor") == name:
            return node
        for key, value in node.items():
            if key in _SCHEMA_MAP_KEYWORDS or key in ("$defs", "definitions"):
                candidates = list(value.values()) if isinstance(value, dict) else []
            elif key in _SCHEMA_LIST_KEYWORDS or key in _SCHEMA_VALUE_KEYWORDS:
                candidates = [value]
            else:
                continue
            for candidate in candidates:
                found = search(candidate, is_root=False)
                if found is not None:
                    return found
        return None

    return search(resource, is_root=True)


class _LinkChecker:
    """Walk a linked schema the way the runtime loader does and record what it rejects.

    The runtime inlines every `$ref` at load time. It follows references into
    sibling files and back, applies `$id` scopes, searches anchors, rejects
    remote references and `$dynamicRef`, and stops at a chain deeper than
    `_MAX_REF_DEPTH` hops. This walk repeats those steps without building the
    inlined schema.
    """

    def __init__(self, root: Path) -> None:
        self.root = root
        self.errors: List[str] = []
        self._documents: Dict[Path, Any] = {}

    def load(self, path: Path) -> Tuple[Any, Optional[str]]:
        if path in self._documents:
            return self._documents[path], None
        document, error = _load_schema_document(path)
        if error is None:
            self._documents[path] = document
        return document, error

    def check(self, node: Any, scope: _Scope, depth: int) -> None:
        if depth > _MAX_REF_DEPTH:
            self.errors.append(
                f"the $ref chain is deeper than {_MAX_REF_DEPTH} levels. Recursive schemas "
                "are not supported"
            )
            return
        if not isinstance(node, dict):
            return
        dialect = _foreign_dialect(node)
        if dialect is not None:
            self.errors.append(
                f"a subschema declares $schema '{dialect}'. Linked schemas must be JSON "
                f"Schema 2020-12 ({SUPPORTED_DIALECT})"
            )
            return
        if "$dynamicRef" in node:
            self.errors.append(
                "uses $dynamicRef, which the runtime does not support. Use $ref"
            )
            return
        scope = scope.enter(node)
        if "$ref" in node:
            target, target_scope = self.resolve_ref(node["$ref"], scope)
            if target_scope is not None and target is not True and target is not False:
                if isinstance(target, dict):
                    self.check(target, target_scope, depth + 1)
                else:
                    self.errors.append(
                        f"$ref '{node['$ref']}' does not select a schema object"
                    )
        self._check_subschemas(
            {k: v for k, v in node.items() if k != "$ref"}, scope, depth
        )

    def _check_subschemas(self, node: dict, scope: _Scope, depth: int) -> None:
        for key, value in node.items():
            if key in _SCHEMA_MAP_KEYWORDS and isinstance(value, dict):
                for sub in value.values():
                    self.check(sub, scope, depth)
            elif key in _SCHEMA_LIST_KEYWORDS and isinstance(value, list):
                for sub in value:
                    self.check(sub, scope, depth)
            elif key in _SCHEMA_VALUE_KEYWORDS:
                for sub in value if isinstance(value, list) else [value]:
                    self.check(sub, scope, depth)

    def resolve_ref(self, ref: Any, scope: _Scope) -> Tuple[Any, Optional[_Scope]]:
        if not isinstance(ref, str) or "://" in ref.split("#", 1)[0]:
            self.errors.append(
                f"$ref {ref!r} is a remote reference. Use '#/...' for the same file or a "
                "relative path for a sibling file"
            )
            return None, None
        path_part, _, fragment = ref.partition("#")
        if path_part:
            uri = urljoin(scope.base, path_part)
            parsed = urlparse(uri)
            if parsed.scheme != "file":
                self.errors.append(
                    f"$ref '{ref}' resolves to {uri}. Only files in the profile's repository "
                    "can be referenced"
                )
                return None, None
            path = Path(unquote(parsed.path)).resolve()
            if not path.is_relative_to(self.root):
                self.errors.append(
                    f"$ref '{ref}' resolves to {path}, outside the profile's repository "
                    f"{self.root}"
                )
                return None, None
            if not path.is_file():
                self.errors.append(f"$ref '{ref}' points at a missing file {path}")
                return None, None
            document, error = self.load(path)
            if error:
                self.errors.append(f"$ref '{ref}': {error}")
                return None, None
            target_scope = _Scope(document, uri, uri)
        else:
            target_scope = scope.at_resource()

        if fragment and not fragment.startswith("/"):
            resource = target_scope.resource
            target = (
                _find_anchor(resource, fragment) if isinstance(resource, dict) else None
            )
            if target is None:
                self.errors.append(
                    f"$ref '{ref}' does not resolve: no anchor '{fragment}'"
                )
                return None, None
            if target is resource:
                return target, target_scope
            return target, target_scope.enter(resource)
        target, target_scope, found = _walk_pointer(target_scope, fragment)
        if not found:
            self.errors.append(
                f"$ref '{ref}' does not resolve: the fragment '#{fragment}' does not exist"
            )
            return None, None
        return target, target_scope


def linked_output_names(agent_path: Path, link: Any) -> Optional[Set[str]]:
    """Return the output names `outputs: <link>` declares, or None when the runtime would reject it."""
    root, errors = _expand_link(agent_path, link)
    if root is None or errors:
        return None
    return {str(name) for name in root["properties"]}


def _expand_link(agent_path: Path, link: Any) -> Tuple[Optional[dict], List[str]]:
    """Resolve `outputs: <link>` to the object schema the runtime expands into fields.

    Returns the root object schema and the reasons the runtime would reject the
    link. The root is None whenever there is a reason.
    """
    selected, scope, checker, errors = _select_link(agent_path, link)
    if errors or scope is None or checker is None:
        return None, errors
    if selected is False:
        return None, [f"'{link}' is the schema false, which accepts no value"]
    root = {} if selected is True else selected
    if not isinstance(root, dict):
        return None, [f"the fragment of '{link}' does not select a schema object"]
    checker.check(root, scope, depth=0)
    if checker.errors:
        return None, checker.errors
    root = _expanded_root(root, scope, checker)
    if checker.errors:
        return None, checker.errors
    if root is None:
        return None, [
            f"links schema '{link}' whose root combines $ref with other constraints. The "
            "runtime inlines the reference into an allOf, which has no properties to expand"
        ]
    if root is False:
        return None, [
            f"links schema '{link}' whose root is the schema false, which accepts no value"
        ]
    if not isinstance(root, dict):
        return None, [f"the fragment of '{link}' does not select a schema object"]
    errors = _root_errors(link, root)
    return (None if errors else root), errors


def _select_link(
    agent_path: Path, link: Any
) -> Tuple[Any, Optional[_Scope], Optional[_LinkChecker], List[str]]:
    """Resolve `outputs: <link>` to the schema node it selects, as the runtime does.

    Returns the node, its scope, the checker that loaded the file, and the
    reasons the runtime would reject the link before reading the node.
    """
    if not isinstance(link, str) or not link.strip():
        return (
            None,
            None,
            None,
            ["must be a non-empty path relative to the profile file"],
        )
    if "{{" in link:
        return (
            None,
            None,
            None,
            [
                f"'{link}' contains a template variable. The path must be known at load time"
            ],
        )
    link = link.strip()
    path_part, _, fragment = link.partition("#")
    resolved, error = _resolve_relative_file(agent_path, path_part)
    if error or resolved is None:
        return None, None, None, [error or "could not resolve the link"]
    checker = _LinkChecker(_trust_root(agent_path))
    document, error = checker.load(resolved)
    if error:
        return None, None, None, [error]
    scope = _Scope(document, resolved.as_uri(), resolved.as_uri())
    if fragment == "" or fragment.startswith("/"):
        selected, scope, found = _walk_pointer(scope, fragment)
        if not found:
            return (
                None,
                None,
                None,
                [f"the fragment '#{fragment}' does not exist in {resolved}"],
            )
    elif _ANCHOR_NAME.match(fragment):
        selected = (
            _find_anchor(document, fragment) if isinstance(document, dict) else None
        )
        if selected is None:
            return None, None, None, [f"no anchor '{fragment}' exists in {resolved}"]
        # The anchor sits below the file root, so the root's $id applies to the
        # references under it, as in the runtime. The checker enters the
        # selected node itself.
        if selected is not document:
            scope = scope.enter(document)
    else:
        return (
            None,
            None,
            None,
            [
                f"the fragment '#{fragment}' is neither a JSON pointer (it would start "
                "with '/') nor an anchor name"
            ],
        )
    return selected, scope, checker, []


def _expanded_root(node: Any, scope: _Scope, checker: _LinkChecker) -> Any:
    """Follow a root that is a `$ref`, annotations aside, to the schema it names.

    The runtime inlines every reference before it reads the root, so a root
    reached through a `$ref` expands like a root written in place. A `$ref`
    next to a constraint becomes an `allOf` there, which has no properties to
    expand: None marks that case. The boolean schema `true` reads as `{}`.
    """
    for _ in range(_MAX_REF_DEPTH + 1):
        if node is True:
            return {}
        if not isinstance(node, dict) or "$ref" not in node:
            return node
        if any(key not in _REF_SIBLING_ANNOTATIONS for key in node if key != "$ref"):
            return None
        node, next_scope = checker.resolve_ref(node["$ref"], scope.enter(node))
        if next_scope is None:
            return node
        scope = next_scope
    return node


def _root_errors(link: str, root: dict) -> List[str]:
    """Check the selected root the way the runtime expands it into output fields."""
    properties = root.get("properties")
    if root.get("type") not in (None, "object") or not isinstance(properties, dict):
        return [
            f"links schema '{link}' whose root is not an object schema with properties. A "
            "whole-outputs schema declares the output fields as the properties of its "
            "root object"
        ]
    if not properties:
        return [
            f"links schema '{link}' that declares no properties, so it declares no outputs"
        ]
    errors = [
        f"links schema '{link}' whose property '{name}' is the schema false, which "
        "accepts no value"
        for name, prop in properties.items()
        if prop is False
    ]
    required = root.get("required")
    unknown = (
        sorted(set(required) - set(properties)) if isinstance(required, list) else []
    )
    if unknown:
        errors.append(
            f"links schema '{link}' whose root requires {', '.join(unknown)}, which the "
            "properties do not declare. Every required output needs a schema"
        )
    return errors


def verify(agent_path: Path) -> Tuple[bool, str, Optional[str]]:
    """
    Validate a faire-agent YAML file against the JSON schema.

    Args:
        agent_path: Path to the agent YAML file

    Returns:
        Tuple of (passed, message, details)
    """
    errors = verify_errors(agent_path)
    if not errors:
        return True, "Valid", None
    details = "\n".join(f"- {e.message}" for e in errors[:5])
    if len(errors) > 5:
        details += f"\n... and {len(errors) - 5} more"
    first_message = errors[0].message
    return (
        False,
        first_message if len(errors) == 1 else f"{len(errors)} validation error(s)",
        details,
    )


def verify_errors(agent_path: Path) -> List[LintError]:
    """
    Validate a faire-agent YAML file and return one LintError per finding.
    For use by Trunk or other tooling that needs machine-readable output.
    Line/col are 0 when not available from the validator.
    """
    if not agent_path.exists():
        return [
            LintError(
                agent_path,
                0,
                0,
                "File not found",
                code="schema/file-not-found",
                severity="error",
            )
        ]

    try:
        schema = _load_schema()
    except (FileNotFoundError, json.JSONDecodeError, OSError) as e:
        return [
            LintError(
                agent_path,
                0,
                0,
                f"Schema error: {e}",
                code="schema/load-error",
                severity="error",
            )
        ]

    try:
        with open(agent_path) as f:
            agent_data = yaml.safe_load(f)
    except yaml.YAMLError as e:
        return [
            LintError(
                agent_path,
                0,
                0,
                f"Invalid YAML: {e}",
                code="schema/yaml-error",
                severity="error",
            )
        ]

    if agent_data is None:
        return [
            LintError(
                agent_path,
                0,
                0,
                "Empty file",
                code="schema/empty-file",
                severity="error",
            )
        ]

    validator = Draft202012Validator(schema)
    out: List[LintError] = []
    for err in validator.iter_errors(agent_data):
        path_str = (
            " > ".join(str(p) for p in err.absolute_path)
            if err.absolute_path
            else "root"
        )
        out.append(
            LintError(
                agent_path,
                0,
                0,
                f"{path_str}: {err.message}",
                code="schema/validation-error",
                severity="error",
            )
        )
    for message in output_link_errors(agent_path, agent_data):
        out.append(
            LintError(
                agent_path,
                0,
                0,
                message,
                code="schema/link-error",
                severity="error",
            )
        )
    return out
