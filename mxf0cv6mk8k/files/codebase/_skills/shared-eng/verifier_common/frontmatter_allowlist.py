"""Canonical SKILL.md frontmatter allowlists for CI and local validation."""

# Agent Skills spec fields (skills-ref ALLOWED_FIELDS).
AGENT_SKILLS_SPEC_FIELDS = frozenset(
    {
        "name",
        "description",
        "license",
        "allowed-tools",
        "metadata",
        "compatibility",
    }
)

# Non-spec fields accepted by models or tooling (not in the skills-ref spec).
# Temporary until resolved: https://github.com/agentskills/agentskills/issues/105
MODEL_EXTENSION_FIELDS = frozenset(
    {
        "disable-model-invocation",
        "user-invocable",
        "argument-hint",
        "arguments",
        "paths",
    }
)

# Faire Review fields. New skills set these under `metadata.subject-reviewer`
# (SUBJECT_REVIEWER_BLOCK_KEY); skills written before the block existed set them
# at the top level, which review discovery still reads (the block wins when both
# are set) — see faire-agentic-workflows/pr-ops/reviews/scripts/skill_frontmatter.py.
FAIRE_REVIEW_FIELDS = frozenset(
    {
        "always_review",
        "include_summary",
        "hidden",
        # Set to false to keep the skill out of Faire Review entirely (default true).
        "use_in_faire_review",
        "file_review_triggers",
        "content_review_triggers",
        "review_model",
        # Provider-native model parameters for review_model (e.g. {effort: xhigh});
        # discovery forwards them per skill to perform_reviews.
        "review_model_params",
        # Used by compute_review_sets to scope review skills to filtered file subsets.
        "scope_filter",
    }
)

# Fields that skills-ref rejects but Faire validators allow.
SKILLS_REF_KNOWN_EXTRA_FIELDS = MODEL_EXTENSION_FIELDS | FAIRE_REVIEW_FIELDS

ALLOWED_PROPERTIES = AGENT_SKILLS_SPEC_FIELDS | SKILLS_REF_KNOWN_EXTRA_FIELDS

# Faire Review boolean flags that must be YAML booleans when present.
FAIRE_REVIEW_BOOL_FIELDS = frozenset(
    {"always_review", "include_summary", "hidden", "use_in_faire_review"}
)

# Key of the Faire Review block under `metadata`.
SUBJECT_REVIEWER_BLOCK_KEY = "subject-reviewer"

# Faire Review fields that stay top-level only and are not accepted in
# `metadata.subject-reviewer`: `hidden` for now, and `use_in_faire_review`
# because non-review skills set it to opt in or out of being pulled into a
# review for domain knowledge.
TOP_LEVEL_ONLY_REVIEW_FIELDS = frozenset({"hidden", "use_in_faire_review"})

# Subject-reviewer fields that exist only inside `metadata.subject-reviewer`
# and were never top-level fields (VALI-831): `subject`, the short display
# label of the subject, and `review_owner_group`, the GitHub team that decides
# expert-review findings and disputes; and `enforcement` (VALI-832), how much
# the reviewer's result affects the PR: `gate` (default) posts comments and can
# withhold approval, `shadow` runs and records findings but posts nothing
# visible and never affects approval.
BLOCK_ONLY_REVIEW_FIELDS = frozenset({"subject", "review_owner_group", "enforcement"})

# Allowed values of `enforcement`, and its value when unset.
REVIEW_ENFORCEMENT_VALUES = ("gate", "shadow")
DEFAULT_REVIEW_ENFORCEMENT = "gate"

# Allowed values of each `enum`-shaped field in `metadata.subject-reviewer`.
SUBJECT_REVIEWER_ENUM_VALUES = {"enforcement": REVIEW_ENFORCEMENT_VALUES}

# Expected value shape of each field inside `metadata.subject-reviewer`, used by
# the `subject-reviewer-block-shape` lint rule:
#   bool     — a YAML boolean
#   str      — a non-empty string
#   str_list — a list of strings
#   mapping  — a mapping
#   enum     — one of the strings in SUBJECT_REVIEWER_ENUM_VALUES[field]
SUBJECT_REVIEWER_FIELD_SHAPES = {
    "always_review": "bool",
    "include_summary": "bool",
    "file_review_triggers": "str_list",
    "content_review_triggers": "str_list",
    "review_model": "str",
    "review_model_params": "mapping",
    "scope_filter": "mapping",
    "subject": "str",
    "review_owner_group": "str",
    "enforcement": "enum",
}

# Back-compat alias used by early tests / callers.
QUICK_VALIDATE_ALLOWED_PROPERTIES = ALLOWED_PROPERTIES

__all__ = [
    "AGENT_SKILLS_SPEC_FIELDS",
    "ALLOWED_PROPERTIES",
    "BLOCK_ONLY_REVIEW_FIELDS",
    "DEFAULT_REVIEW_ENFORCEMENT",
    "FAIRE_REVIEW_BOOL_FIELDS",
    "FAIRE_REVIEW_FIELDS",
    "MODEL_EXTENSION_FIELDS",
    "QUICK_VALIDATE_ALLOWED_PROPERTIES",
    "REVIEW_ENFORCEMENT_VALUES",
    "SKILLS_REF_KNOWN_EXTRA_FIELDS",
    "SUBJECT_REVIEWER_BLOCK_KEY",
    "SUBJECT_REVIEWER_ENUM_VALUES",
    "SUBJECT_REVIEWER_FIELD_SHAPES",
    "TOP_LEVEL_ONLY_REVIEW_FIELDS",
]
