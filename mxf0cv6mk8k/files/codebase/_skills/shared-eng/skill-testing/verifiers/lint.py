"""
Lint Verifier

Enforces structural rules for skills.
Rules are configurable via rules.yaml.

Validates:
- Content length bounds (body min/max lines, description min length)
- Internal links (relative paths point to existing files)
- Flat directory structure under skills/ folders

Does NOT validate:
- External URLs (most require authentication)
"""

import re
import sys
import uuid as _uuid_module
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import yaml

from ._common import LintError
from .utils import parse_skill_md as _parse_skill_md

_REPO_ROOT = Path(__file__).resolve().parent.parent.parent
if str(_REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(_REPO_ROOT))

from verifier_common.frontmatter_allowlist import (  # noqa: E402
    FAIRE_REVIEW_FIELDS,
    SUBJECT_REVIEWER_BLOCK_KEY,
    SUBJECT_REVIEWER_ENUM_VALUES,
    SUBJECT_REVIEWER_FIELD_SHAPES,
    TOP_LEVEL_ONLY_REVIEW_FIELDS,
)


def _warn(message: str) -> None:
    """Print a warning to stderr."""
    print(f"Warning: {message}", file=sys.stderr)


# Default rules if rules.yaml is not found
DEFAULT_RULES = [
    {
        "id": "body-not-empty",
        "description": "SKILL.md body should have content",
        "severity": "error",
        "check": "body_min_length",
        "params": {"min_length": 50},
    },
    {
        "id": "body-not-too-long",
        "description": "SKILL.md body should not exceed 500 lines",
        "severity": "error",
        "check": "body_max_lines",
        "params": {"max_lines": 500},
    },
    {
        "id": "description-not-empty",
        "description": "Description should not be empty",
        "severity": "error",
        "check": "description_min_length",
        "params": {"min_length": 10},
    },
]


def load_rules(skill_path: Path) -> List[Dict[str, Any]]:
    """Load lint rules from rules.yaml or use defaults."""
    rules_path = Path(__file__).parent.parent / "rules.yaml"

    if not rules_path.exists():
        return DEFAULT_RULES

    try:
        with open(rules_path) as f:
            config = yaml.safe_load(f)
            return config.get("rules", DEFAULT_RULES)
    except yaml.YAMLError as e:
        _warn(f"Invalid YAML in {rules_path}: {e}. Using default rules.")
        return DEFAULT_RULES
    except OSError as e:
        _warn(f"Could not read {rules_path}: {e}. Using default rules.")
        return DEFAULT_RULES


def parse_skill_md(skill_path: Path) -> Dict[str, Any]:
    """Parse SKILL.md into frontmatter and body with enriched fields."""
    frontmatter, body, error = _parse_skill_md(skill_path)

    if error:
        raise FileNotFoundError(error)

    return {
        "frontmatter": frontmatter,
        "body": body,
        "name": frontmatter.get("name", ""),
        "description": frontmatter.get("description", ""),
        "_path": skill_path,  # Store path for link validation
    }


def check_body_min_length(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """Check that body meets minimum length."""
    min_length = params.get("min_length", 50)
    body_length = len(skill["body"])

    if body_length >= min_length:
        return True, f"Body length: {body_length} chars"
    else:
        return False, f"Body too short: {body_length} chars (min: {min_length})"


def check_body_max_lines(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """Check that SKILL.md body does not exceed the recommended line limit."""
    max_lines = params.get("max_lines", 500)
    line_count = len(skill["body"].splitlines())

    if line_count <= max_lines:
        return True, f"Body length: {line_count} lines"
    else:
        return (
            False,
            f"Body too long: {line_count} lines (max: {max_lines}). "
            f"Move supplementary content to bundled files in references/ or scripts/.",
        )


def check_description_min_length(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """Check that description meets minimum length."""
    min_length = params.get("min_length", 10)
    desc_length = len(skill["description"])

    if desc_length >= min_length:
        return True, f"Description length: {desc_length} chars"
    else:
        return False, f"Description too short: {desc_length} chars (min: {min_length})"


def _extract_links(skill: Dict) -> List[Tuple[str, str]]:
    """Extract markdown links from skill body."""
    body = skill["body"]
    link_pattern = r"\[([^\]]*)\]\(([^)]+)\)"
    return re.findall(link_pattern, body)


def check_internal_links(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """Check that internal links (relative paths) point to existing files."""
    skill_path = skill.get("_path")

    if not skill_path:
        return True, "Skipped (no path context)"

    links = _extract_links(skill)
    if not links:
        return True, "No links found"

    broken = []
    valid = 0

    for _text, url in links:
        # Skip anchors and external URLs
        if (
            url.startswith("#")
            or url.startswith("http://")
            or url.startswith("https://")
        ):
            continue

        # Internal link - check if file exists
        file_path = url.split("#")[0]  # Remove anchor
        if file_path:
            target = (skill_path / file_path).resolve()
            if target.exists():
                valid += 1
            else:
                broken.append(url)

    if broken:
        return False, f"Broken: {', '.join(broken)}"
    elif valid > 0:
        return True, f"{valid} internal link(s) valid"
    else:
        return True, "No internal links"


def check_directory_name_matches(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """
    Check that the skill's directory name matches the 'name' field in the frontmatter.

    This prevents nested-directory mistakes such as placing a skill called
    'ai-mode-dashboard' inside 'skills/ai/mode-dashboard/' instead of the
    correct flat layout 'skills/ai-mode-dashboard/'.
    """
    skill_path = skill.get("_path")
    if not skill_path:
        return True, "Skipped (no path context)"

    # Resolve the directory that directly contains SKILL.md
    if skill_path.is_dir():
        directory = skill_path
    else:
        directory = skill_path.parent

    dir_name = directory.name
    frontmatter_name = skill.get("name", "")

    if not frontmatter_name:
        return True, "Skipped (no name in frontmatter)"

    if dir_name == frontmatter_name:
        return True, f"Directory name matches frontmatter name: '{dir_name}'"

    return (
        False,
        f"Directory name '{dir_name}' does not match frontmatter name '{frontmatter_name}'. "
        f"Rename the skill directory to '{frontmatter_name}/' (avoid nested paths like "
        f"'{dir_name.replace('-', '/')}/').",
    )


def check_metadata_product_area(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """
    Check that metadata.product_area exists and is a non-empty string.

    Note: This does NOT validate product_area against the backend ProductArea enum.
    This is intentional to stay consistent with how .productarea.yml files work
    across the codebase - they have no validation of product area names.
    """
    metadata = skill["frontmatter"].get("metadata", {})
    product_area = metadata.get("product_area")

    if product_area is None:
        return False, "Missing required 'metadata.product_area' field in frontmatter"

    if not isinstance(product_area, str) or not product_area.strip():
        return False, "Product area must be a non-empty string"

    return True, f"Product area: {product_area}"


def check_metadata_skill_id(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """
    Check that metadata.id exists and is a valid UUID.

    The id is generated once at skill creation time and never changes,
    providing a stable join key between invocation events and the skill catalog.
    """
    metadata = skill["frontmatter"].get("metadata", {})
    skill_id = metadata.get("id")

    if skill_id is None:
        return (
            False,
            "Missing required 'metadata.id' field — generate a UUID at skill creation time",
        )

    if not isinstance(skill_id, str) or not skill_id.strip():
        return False, "metadata.id must be a non-empty string"

    try:
        _uuid_module.UUID(skill_id.strip())
    except ValueError:
        return (
            False,
            f"metadata.id must be a valid UUID (e.g. 550e8400-e29b-41d4-a716-446655440000), got: '{skill_id}'",
        )

    return True, f"Skill ID: {skill_id}"


def check_metadata_skill_version(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """
    Check that metadata.version exists and is a positive integer.

    Authors increment this manually when making meaningful changes to a skill,
    enabling version-correlated analytics on invocation data.
    """
    metadata = skill["frontmatter"].get("metadata", {})
    version = metadata.get("version")

    if version is None:
        return (
            False,
            "Missing required 'metadata.version' field — set to 1 at skill creation time",
        )

    if not isinstance(version, int) or isinstance(version, bool):
        return (
            False,
            f"metadata.version must be an integer, got: {type(version).__name__}",
        )

    if version < 1:
        return False, f"metadata.version must be >= 1, got: {version}"

    return True, f"Version: {version}"


def check_no_eval_artifacts(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """
    Check that eval artifacts are not committed alongside the skill.

    evals/evals.json is a temporary development artifact. Do not commit it
    alongside the skill — use a promptfoo test suite instead.
    """
    skill_path = skill.get("_path")
    if not skill_path:
        return True, "Skipped (no path context)"

    if skill_path.is_dir():
        skill_dir = skill_path
    else:
        skill_dir = skill_path.parent

    evals_json = skill_dir / "evals" / "evals.json"
    if evals_json.exists():
        return (
            False,
            "evals/evals.json should not be committed — it is a temporary eval "
            "artifact. Convert it to tests/promptfooconfig.yaml using the "
            "skill-test-authoring skill, then delete the evals/ directory.",
        )

    return True, "No eval artifacts found"


def check_flat_skills_structure(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """
    Check that a skill inside a skills/ folder is a direct child (flat structure).

    Skills must be exactly one level deep under their parent skills/ directory.
    Nested skills like skills/category/my-skill/ are not allowed.

    This check is skipped (passes) if the skill is not inside a skills/ folder.
    """
    skill_path = skill.get("_path")
    if not skill_path:
        return True, "Skipped (no path context)"

    parts = Path(skill_path).resolve().parts

    # Find the last path component named 'skills'
    skills_indices = [i for i, p in enumerate(parts) if p == "skills"]
    if not skills_indices:
        return True, "Not inside a skills/ folder"

    last_skills_idx = skills_indices[-1]

    # The skill directory should be exactly one component after 'skills/'
    depth = len(parts) - last_skills_idx - 1
    if depth > 1:
        nested_parts = parts[last_skills_idx + 1 :]  # components after 'skills/'
        suggested_name = "-".join(nested_parts)  # flatten by joining with hyphens
        relative = "/".join(parts[last_skills_idx:])
        return (
            False,
            f"Nested skill detected: '{relative}' — skills must be direct children "
            f"of a skills/ folder (flat structure required). "
            f"Consider renaming to '{suggested_name}/'",
        )

    return True, "Flat structure OK"


def _shape_problem(field: str, value: Any, shape: str) -> Optional[str]:
    """Describe why `value` doesn't fit `shape`, or None when it does."""
    where = f"metadata.{SUBJECT_REVIEWER_BLOCK_KEY}.{field}"
    if shape == "bool":
        if not isinstance(value, bool):
            return f"{where} must be true or false, got {value!r}"
    elif shape == "str":
        if not isinstance(value, str) or not value.strip():
            return f"{where} must be a non-empty string, got {value!r}"
        # splitlines() breaks on the same characters the review pipeline
        # rejects in one-line labels (skill_frontmatter.review_str_field).
        if len(value.strip().splitlines()) > 1:
            return f"{where} must be one line, got {value!r}"
    elif shape == "str_list":
        if not isinstance(value, list) or not all(isinstance(v, str) for v in value):
            return f"{where} must be a list of strings, got {value!r}"
        if field == "content_review_triggers":
            for pattern in value:
                try:
                    re.compile(pattern)
                except re.error as e:
                    return f"{where} has an invalid regex {pattern!r}: {e}"
    elif shape == "mapping":
        if not isinstance(value, dict):
            return f"{where} must be a mapping, got {value!r}"
    elif shape == "enum":
        allowed = SUBJECT_REVIEWER_ENUM_VALUES[field]
        if value not in allowed:
            return f"{where} must be one of {', '.join(allowed)}, got {value!r}"
    return None


def check_subject_reviewer_block_shape(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """
    Check the shape of the optional `metadata.subject-reviewer` block.

    The block holds Faire Review settings. It must be a mapping whose keys are
    known review fields (SUBJECT_REVIEWER_FIELD_SHAPES) with values of the
    expected type. Skills without the block pass.
    """
    metadata = skill["frontmatter"].get("metadata")
    if not isinstance(metadata, dict) or SUBJECT_REVIEWER_BLOCK_KEY not in metadata:
        return True, f"No metadata.{SUBJECT_REVIEWER_BLOCK_KEY} block"

    block = metadata[SUBJECT_REVIEWER_BLOCK_KEY]
    if not isinstance(block, dict):
        return (
            False,
            f"metadata.{SUBJECT_REVIEWER_BLOCK_KEY} must be a mapping of Faire "
            f"Review fields, got {type(block).__name__}",
        )

    problems: List[str] = []
    top_level_only = sorted(str(k) for k in block if k in TOP_LEVEL_ONLY_REVIEW_FIELDS)
    if top_level_only:
        problems.append(
            f"{', '.join(top_level_only)} must be set at the top level of the "
            f"frontmatter, not in metadata.{SUBJECT_REVIEWER_BLOCK_KEY}"
        )
    unknown = sorted(
        str(k)
        for k in block
        if k not in SUBJECT_REVIEWER_FIELD_SHAPES
        and k not in TOP_LEVEL_ONLY_REVIEW_FIELDS
    )
    if unknown:
        problems.append(
            f"Unknown field(s) in metadata.{SUBJECT_REVIEWER_BLOCK_KEY}: "
            f"{', '.join(unknown)}. Allowed: "
            f"{', '.join(sorted(SUBJECT_REVIEWER_FIELD_SHAPES))}"
        )
    for field, shape in SUBJECT_REVIEWER_FIELD_SHAPES.items():
        if field in block:
            problem = _shape_problem(field, block[field], shape)
            if problem:
                problems.append(problem)

    if problems:
        return False, "; ".join(problems)
    return True, f"metadata.{SUBJECT_REVIEWER_BLOCK_KEY} block is well-formed"


DEFAULT_LEGACY_REVIEW_ALLOWLIST = ".agents/legacy-review-fields.txt"


def _find_repo_root(start: Path) -> Optional[Path]:
    """Nearest ancestor of `start` (inclusive) that holds a `.git` entry."""
    for candidate in (start, *start.parents):
        if (candidate / ".git").exists():
            return candidate
    return None


def _load_legacy_review_allowlist(skill_path: Path, rel_path: str) -> set:
    """Skill names allowed to keep top-level Faire Review fields.

    Read from `rel_path` under the repository that holds the skill, so each
    repo grandfathers its own skills. One skill name per line; blank lines and
    `#` comments are ignored. A missing file means nothing is grandfathered.
    """
    root = _find_repo_root(skill_path.resolve())
    if root is None:
        return set()
    allowlist = root / rel_path
    try:
        text = allowlist.read_text(encoding="utf-8")
    except OSError:
        return set()
    names = set()
    for line in text.splitlines():
        name = line.split("#", 1)[0].strip()
        if name:
            names.add(name)
    return names


def check_no_legacy_review_fields(skill: Dict, params: Dict) -> Tuple[bool, str]:
    """
    Check that Faire Review fields live under `metadata.subject-reviewer`.

    Skills that predate the block may keep top-level review fields if their
    name is listed in the repo's allowlist file (params.allowlist, relative to
    the repo root). Every other skill must use the block.
    """
    frontmatter = skill.get("frontmatter") or {}
    # Fields the block doesn't accept (`hidden`, `use_in_faire_review`) are fine at the top level.
    movable = FAIRE_REVIEW_FIELDS - TOP_LEVEL_ONLY_REVIEW_FIELDS
    legacy = sorted(f for f in movable if f in frontmatter)
    if not legacy:
        return True, "No top-level Faire Review fields"

    name = skill.get("name") or frontmatter.get("name") or ""
    skill_path = skill.get("_path")
    rel_path = params.get("allowlist", DEFAULT_LEGACY_REVIEW_ALLOWLIST)
    if skill_path and name in _load_legacy_review_allowlist(Path(skill_path), rel_path):
        return True, f"Top-level Faire Review fields grandfathered via {rel_path}"

    return (
        False,
        f"Top-level Faire Review field(s) {', '.join(legacy)}: move them under "
        f"metadata.{SUBJECT_REVIEWER_BLOCK_KEY} (same names). Only skills listed "
        f"in {rel_path} may keep the legacy top-level fields.",
    )


# Rule IDs in a subject rubric start with their outcome (see the
# create-subject-review-skill rubric template), e.g. `expert-review/new-api`.
_EXPERT_REVIEW_RULE_RE = re.compile(r"`expert-review/[a-z0-9][a-z0-9-]*`")
_HIGH_RISK_HEADING_RE = re.compile(r"^#{1,6}\s+high-risk areas\s*$", re.IGNORECASE)
_GITHUB_TEAM_RE = re.compile(r"^@[A-Za-z0-9][A-Za-z0-9-]*/[A-Za-z0-9][A-Za-z0-9_.-]*$")


_HEADING_RE = re.compile(r"^(#{1,6})\s")
_NONE_ITEM_RE = re.compile(r"^[_*`]*(none|n/a|na)(?![a-z0-9])", re.IGNORECASE)


def _has_high_risk_items(text: str) -> bool:
    """True when a "High-risk areas" section lists at least one real item.

    The section runs until the next heading of the same or a higher level,
    so sub-headings stay inside it; `#` lines in fenced code blocks are not
    headings. Template placeholders (`- <path or kind of change>: ...`) and
    "none" bullets (`- None`, `- N/A: nothing here`) don't count, nor do
    lines inside fenced code blocks.
    """
    section_level = None
    in_fence = False
    for line in text.splitlines():
        stripped = line.strip()
        if stripped.startswith(("```", "~~~")):
            in_fence = not in_fence
            continue
        if in_fence:
            # Example snippets: neither headings nor high-risk items.
            continue
        heading = _HEADING_RE.match(stripped)
        if heading:
            level = len(heading.group(1))
            if _HIGH_RISK_HEADING_RE.match(stripped):
                section_level = level
            elif section_level is not None and level <= section_level:
                section_level = None
            continue
        if section_level is None:
            continue
        item = re.match(r"^[-*]\s+(.+)$", stripped)
        if item and not item.group(1).startswith("<"):
            if not _NONE_ITEM_RE.match(item.group(1).strip()):
                return True
    return False


def _rubric_allows_expert_review(skill: Dict) -> bool:
    """Whether the skill's rubric has expert-review rules or high-risk areas.

    Reads the SKILL.md body and every `references/*.md` file next to it.
    """
    texts = [skill.get("body") or ""]
    skill_path = skill.get("_path")
    if skill_path:
        # `_path` is the skill directory or its SKILL.md, as in
        # check_directory_name_matches.
        skill_dir = Path(skill_path)
        if not skill_dir.is_dir():
            skill_dir = skill_dir.parent
        refs = skill_dir / "references"
        if refs.is_dir():
            for ref in sorted(refs.glob("*.md")):
                try:
                    texts.append(ref.read_text(encoding="utf-8"))
                except OSError:
                    continue
    return any(
        _EXPERT_REVIEW_RULE_RE.search(text) or _has_high_risk_items(text)
        for text in texts
    )


def check_subject_reviewer_required_fields(
    skill: Dict, params: Dict
) -> Tuple[bool, str]:
    """
    Check the subject fields of a `metadata.subject-reviewer` block (VALI-831).

    A skill that uses the block is a subject reviewer, so it needs a short
    `subject` label (at most params.max_subject_words words and
    params.max_subject_chars characters). `review_owner_group` must be a GitHub
    team (`@org/team`), and is required when the rubric allows expert-review
    findings: an `expert-review/<name>` rule ID or a "High-risk areas" item in
    SKILL.md or references/*.md. Wrong value types are left to
    subject-reviewer-block-shape. Skills without the block pass.
    """
    metadata = skill["frontmatter"].get("metadata")
    if not isinstance(metadata, dict) or not isinstance(
        metadata.get(SUBJECT_REVIEWER_BLOCK_KEY), dict
    ):
        return True, f"No metadata.{SUBJECT_REVIEWER_BLOCK_KEY} block"
    block = metadata[SUBJECT_REVIEWER_BLOCK_KEY]
    where = f"metadata.{SUBJECT_REVIEWER_BLOCK_KEY}"
    max_words = int(params.get("max_subject_words", 3))
    max_chars = int(params.get("max_subject_chars", 30))

    problems: List[str] = []
    subject = block.get("subject")
    if subject is None:
        problems.append(
            f"{where}.subject is required: a short display label for the "
            "subject, such as Tests or Data impact"
        )
    elif isinstance(subject, str) and subject.strip():
        label = subject.strip()
        if len(label) > max_chars or len(label.split()) > max_words:
            problems.append(
                f"{where}.subject {label!r} is too long: use at most "
                f"{max_words} words and {max_chars} characters"
            )

    group = block.get("review_owner_group")
    if isinstance(group, str) and group.strip():
        if not _GITHUB_TEAM_RE.match(group.strip()):
            problems.append(
                f"{where}.review_owner_group {group!r} must be a GitHub team, "
                "such as @Faire/android-quality"
            )
    elif group is None and _rubric_allows_expert_review(skill):
        problems.append(
            f"{where}.review_owner_group is required: the rubric allows "
            "expert-review findings (an expert-review/<name> rule or a "
            "High-risk areas item), so name the GitHub team that decides them"
        )

    if problems:
        return False, "; ".join(problems)
    return True, f"{where} subject fields are set"


# Map check names to functions
CHECKS = {
    "body_min_length": check_body_min_length,
    "body_max_lines": check_body_max_lines,
    "description_min_length": check_description_min_length,
    "internal_links": check_internal_links,
    "directory_name_matches": check_directory_name_matches,
    "metadata_product_area": check_metadata_product_area,
    "metadata_skill_id": check_metadata_skill_id,
    "metadata_skill_version": check_metadata_skill_version,
    "no_eval_artifacts": check_no_eval_artifacts,
    "flat_skills_structure": check_flat_skills_structure,
    "subject_reviewer_block_shape": check_subject_reviewer_block_shape,
    "subject_reviewer_required_fields": check_subject_reviewer_required_fields,
    "no_legacy_review_fields": check_no_legacy_review_fields,
}


def _skill_md_path(skill_path: Path) -> Path:
    """Path to SKILL.md for reporting (so Trunk opens the right file)."""
    return skill_path / "SKILL.md" if skill_path.is_dir() else skill_path


def verify_errors(skill_path: Path) -> List[LintError]:
    """
    Verify skill against lint rules; return one LintError per violation.
    For use by Trunk or other tooling that needs machine-readable output.
    """
    path = _skill_md_path(skill_path)
    try:
        skill = parse_skill_md(skill_path)
    except FileNotFoundError as e:
        return [
            LintError(
                path, 0, 0, f"SKILL.md not found: {e}", code="lint", severity="error"
            )
        ]
    except yaml.YAMLError as e:
        return [
            LintError(
                path,
                0,
                0,
                f"Invalid YAML in SKILL.md: {e}",
                code="lint",
                severity="error",
            )
        ]
    except Exception as e:
        return [
            LintError(
                path,
                0,
                0,
                f"Unexpected lint error: {type(e).__name__}: {e}",
                code="lint",
                severity="error",
            )
        ]

    rules = load_rules(skill_path)
    out: List[LintError] = []

    for rule in rules:
        check_name = rule.get("check")
        if check_name not in CHECKS:
            continue
        check_fn = CHECKS[check_name]
        params = rule.get("params", {})
        passed, message = check_fn(skill, params)
        if not passed:
            severity = rule.get("severity", "warning")
            rule_id = rule.get("id", check_name)
            out.append(
                LintError(
                    path, 1, 0, message, code=f"lint/{rule_id}", severity=severity
                )
            )

    return out


def verify(skill_path: Path) -> Tuple[bool, str, Optional[str]]:
    """
    Verify skill against lint rules.

    Returns:
        Tuple of (passed, message, details)
    """
    errors = verify_errors(skill_path)

    # Preserve legacy top-level parse/load exception formatting.
    if len(errors) == 1 and errors[0].code == "lint":
        message = errors[0].message
        if message.startswith("SKILL.md not found: "):
            return False, "SKILL.md not found", message.split(": ", 1)[1]
        if message.startswith("Invalid YAML in SKILL.md: "):
            return False, "Invalid YAML in SKILL.md", message.split(": ", 1)[1]

        match = re.match(r"^Unexpected lint error: ([^:]+): (.+)$", message)
        if match:
            error_type, details = match.groups()
            return False, f"Unexpected lint error: {error_type}", details

        # Defensive fallback for other lint-level errors.
        return False, "Unexpected lint error", message

    def _format_violation(err: LintError) -> str:
        # Reconstruct legacy "[rule-id] message" text from machine-readable code.
        rule_id = err.code.split("/", 1)[1] if "/" in err.code else err.code
        return f"[{rule_id}] {err.message}"

    errs = [e for e in errors if e.severity == "error"]
    warns = [e for e in errors if e.severity != "error"]
    if errs:
        details = "\n".join(_format_violation(e) for e in errs)
        if warns:
            details += "\n" + "\n".join(
                f"(warning) {_format_violation(e)}" for e in warns
            )
        return False, f"{len(errs)} error(s), {len(warns)} warning(s)", details
    if warns:
        details = "\n".join(f"(warning) {_format_violation(e)}" for e in warns)
        return True, f"Passed with {len(warns)} warning(s)", details
    return True, "All lint rules passed", None
