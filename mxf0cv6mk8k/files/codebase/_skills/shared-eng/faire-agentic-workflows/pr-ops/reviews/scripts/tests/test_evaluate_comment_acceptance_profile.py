"""Tests for the evaluate-comment-acceptance orchestrator profile DAG.

Mirrors test_code_review_orchestrator_profile.py: smoke-tests the YAML
shape, the dependency graph, and a handful of contract invariants that
the post-merge eval pipeline relies on.
"""

from __future__ import annotations

from pathlib import Path

import yaml

_PROFILE_PATH = Path(__file__).parents[3] / "evaluate-comment-acceptance.yaml"


def _load_profile() -> dict:
    return yaml.safe_load(_PROFILE_PATH.read_text())


def _load_operations() -> dict:
    return _load_profile()["operations"]


def test_profile_yaml_parses() -> None:
    profile = _load_profile()
    assert profile["agent_name"] == "evaluate_comment_acceptance"
    assert profile["input_schema"]["required"] == ["repo"]
    assert profile["input_schema"]["oneOf"] == [
        {"required": ["pr_number"]},
        {"required": ["commit_sha", "base_sha"]},
    ]


def test_default_mode_is_production() -> None:
    profile = _load_profile()
    mode_schema = profile["input_schema"]["properties"]["mode"]
    assert mode_schema["default"] == "production"
    assert mode_schema["enum"] == ["local", "shadow", "production"]


def test_stage_pr_comments_op_is_a_sibling_join_across_fetches() -> None:
    """The staging op must depend on both fetch ops the same way
    code-review-orchestrator's `discover_skills` does, so the runner's
    OR-semantics fan-in fires it exactly once per run."""
    ops = _load_operations()
    assert ops["stage_pr_comments"]["depends_on"] == [
        "fetch_local_findings?",
        "fetch_sha_metadata?",
    ]


def test_post_acceptance_verdicts_op_is_gated_on_non_local_mode_and_non_empty() -> None:
    """The post op must skip in mode: local (the verdicts.json on disk is
    the local deliverable) and must short-circuit on zero comments."""
    ops = _load_operations()
    when = ops["post_acceptance_verdicts"]["when"]
    assert "mode != 'local'" in when
    assert "stage_pr_comments.comment_count > 0" in when
    assert "assemble_acceptance_verdicts.verdict_count > 0" in when


def test_evaluate_acceptance_uses_sonnet() -> None:
    ops = _load_operations()
    op = ops["evaluate_acceptance"]
    assert op["model"] == "claude-sonnet-5-5"
    assert op["for"]["items"] == "prepare_concern_representatives.representatives"
    # `extended_thinking` is not a recognized OperationV2 field in the
    # agent-profile JSON schema; rely on the model's default reasoning depth.
    assert "extended_thinking" not in op


def test_classify_actionability_uses_sonnet() -> None:
    """The actionability cut runs on Sonnet 4.6 — same model as the primary
    judge so the two passes are calibrated against the same reasoning depth."""
    ops = _load_operations()
    op = ops["classify_actionability"]
    assert op["model"] == "claude-sonnet-5-5"
    assert "extended_thinking" not in op


def test_classify_and_evaluate_fanouts_iterate_concern_representatives() -> None:
    """The first two per-item judge ops must fan out over the deduped
    concern representatives directly, not the raw comment list — so each
    distinct concern is judged exactly once and duplicate comments can't
    inflate the acceptance-rate denominator or receive contradictory
    verdicts."""
    ops = _load_operations()
    for name in ("classify_actionability", "evaluate_acceptance"):
        assert (
            ops[name]["for"]["items"]
            == "prepare_concern_representatives.representatives"
        ), name


def test_grade_low_confidence_fanout_iterates_prefiltered_regrade_inputs() -> None:
    """grade_low_confidence fans out over prepare_regrade_inputs' output,
    not the raw representatives array — a missing primary verdict (an
    evaluate_acceptance iteration that failed under on_error: continue)
    must never spend a Claude Opus CreateAgent open on a guaranteed
    no-op."""
    ops = _load_operations()
    assert (
        ops["grade_low_confidence"]["for"]["items"]
        == "prepare_regrade_inputs.regrade_inputs"
    )


def test_prepare_regrade_inputs_sits_between_evaluate_acceptance_and_grade_low_confidence() -> (
    None
):
    ops = _load_operations()
    prep = ops["prepare_regrade_inputs"]
    assert prep["depends_on"] == ["evaluate_acceptance"]
    assert prep["script"].endswith("prepare_regrade_inputs.py")
    assert "regrade_inputs" in prep["outputs"]
    assert ops["grade_low_confidence"]["depends_on"] == ["prepare_regrade_inputs"]


def test_prepare_evaluation_inputs_op_is_removed() -> None:
    """The old per-comment fan-out source is gone; clustering replaced it."""
    assert "prepare_evaluation_inputs" not in _load_operations()


def test_cluster_concerns_runs_after_staging_and_before_representatives() -> None:
    """Concern clustering reads the staged comments and feeds the
    representative normalizer; it must sit between the two."""
    ops = _load_operations()
    assert ops["cluster_concerns"]["depends_on"] == ["stage_pr_comments"]
    rep = ops["prepare_concern_representatives"]
    assert rep["depends_on"] == ["cluster_concerns?"]
    assert "representatives" in rep["outputs"]
    # The normalizer feeds the fan-out from a script (deterministic), so the
    # clustering LLM's mistakes can't drop or duplicate a comment.
    assert rep["script"].endswith("prepare_concern_representatives.py")


def test_cluster_concerns_prompt_forbids_cross_author_grouping() -> None:
    """Within-author clustering keeps the per-source acceptance comparison
    intact (faire-review's and Codex's — or two humans' — versions of the
    same line stay separate rows)."""
    prompt = _load_operations()["cluster_concerns"]["prompt"]
    assert "Never group across authors" in prompt


def test_staging_op_keeps_every_author_with_pr_author_context() -> None:
    """The post-merge judge labels human and other-bot comments too, not
    just the allow-listed AI reviewers. The staging op must read
    pr_summary.json so `is_pr_author` can separate a reviewer's concern
    from the author's own reply."""
    ops = _load_operations()
    op = ops["stage_pr_comments"]
    assert "pr-summary" in op["args"]
    assert "pr_summary.json" in op["args"]["pr-summary"]
    description = " ".join(op["description"].split())
    assert "human" in description
    assert "other-bot" in description


def test_judge_prompts_surface_author_context() -> None:
    """Every per-comment judge must see who wrote the comment relative to
    the PR author, since human comments now flow through the same ops."""
    ops = _load_operations()
    for name in (
        "classify_actionability",
        "evaluate_acceptance",
        "grade_low_confidence",
    ):
        prompt = ops[name]["prompt"]
        assert "{{ comment.is_pr_author }}" in prompt, name
        assert "{{ comment.pr_author" in prompt, name
        assert "{{ comment.in_reply_to_id" in prompt, name


def test_classify_actionability_prompt_treats_thread_replies_as_non_actionable() -> (
    None
):
    prompt = _load_operations()["classify_actionability"]["prompt"]
    assert "reply" in prompt.lower()
    assert "Is PR author" in prompt


def test_grade_low_confidence_uses_opus() -> None:
    ops = _load_operations()
    op = ops["grade_low_confidence"]
    assert op["model"] == "claude-opus-5-5"
    # See note on evaluate_acceptance: schema does not surface
    # `extended_thinking` as an operation field.
    assert "extended_thinking" not in op


def test_grade_low_confidence_prompt_gates_on_primary_confidence() -> None:
    """The Opus re-judge fires when the primary verdict is low-confidence.
    The gate is `<= 0.7` (not `< 0.7`): primary judges tend to park
    borderline calls at exactly 0.7, so a strict `<` would let every hedged
    verdict skip the stronger second pass."""
    prompt = _load_operations()["grade_low_confidence"]["prompt"]
    normalized = " ".join(prompt.split())
    assert "confidence <= 0.7" in normalized
    assert "confidence < 0.7" not in normalized
    assert "> 0.7" in normalized
    assert "Pass-through" in prompt or "pass through" in normalized.lower()


def test_post_op_run_mode_maps_local_and_shadow_to_shadow() -> None:
    """`mode: local` is gated out via `when:` (no post happens), but
    when the post does fire, `mode: shadow` must map to shadow and
    `mode: production` must map to production. Anything that isn't
    production becomes shadow at the API layer — matches the
    code-review orchestrator's swarm-mode mapping pattern."""
    ops = _load_operations()
    run_mode = ops["post_acceptance_verdicts"]["args"]["run-mode"]
    assert "production" in run_mode
    assert "shadow" in run_mode


def test_assemble_op_runs_after_grade_low_confidence() -> None:
    ops = _load_operations()
    assert ops["assemble_acceptance_verdicts"]["depends_on"] == ["grade_low_confidence"]


def test_assemble_op_passes_both_verdict_dirs_to_script() -> None:
    """The assembly script needs primary + regraded dirs so it can
    prefer the regraded verdict when one exists and fall back to the
    primary when the regrade was skipped."""
    args = _load_operations()["assemble_acceptance_verdicts"]["args"]
    assert "primary-dir" in args
    assert "regraded-dir" in args
    assert "acceptance" in args["primary-dir"]
    assert "acceptance_regraded" in args["regraded-dir"]


def test_assemble_op_consumes_the_concern_map() -> None:
    """Assembly emits one verdict per concern, so it reads the concern map
    (not the raw filtered comments) — this is what makes the posted stream
    carry one llm_verdict row per distinct concern per tool."""
    args = _load_operations()["assemble_acceptance_verdicts"]["args"]
    assert "concern-map" in args
    assert "concern_map.json" in args["concern-map"]
    assert "staged-comments" not in args


def test_evaluate_acceptance_prompt_counts_follow_up_pr_deferral_as_full() -> None:
    """When the PR author defers a concern to a follow-up PR, the judge must
    classify it as `full` (accepted) — not `none` — so acceptance-rate
    metrics reflect acknowledged feedback."""
    prompt = _load_operations()["evaluate_acceptance"]["prompt"]
    assert "follow-up PR" in prompt
    assert "Deferral" in prompt
    assert "pr_comments.json" in prompt


def test_evaluate_acceptance_prompt_counts_author_acknowledgment_as_full() -> None:
    """When the PR author affirms an AI concern is valid (e.g. 'this seems
    important', 'yeah this is legit'), the judge must classify it as `full`."""
    prompt = _load_operations()["evaluate_acceptance"]["prompt"]
    assert "Acknowledgment" in prompt
    assert "this seems important" in prompt
    assert "yeah this is legit" in prompt


def test_evaluate_acceptance_prompt_scores_author_dispute_as_none() -> None:
    """A PR author saying the comment is wrong (e.g. 'No it doesn't', 'by
    design') is a dispute and must be `none`, while a decline that accepts the
    concern ('won't fix', 'out of scope') stays `full`."""
    prompt = _load_operations()["evaluate_acceptance"]["prompt"]
    normalized = " ".join(prompt.split())
    assert "**Dispute**" in prompt
    assert '"No it doesn\'t"' in normalized
    assert "by design" in normalized
    assert "**Decline**" in prompt
    assert "won't fix" in prompt
    assert "out of scope" in prompt
    assert "**Rejection**" not in prompt


def test_grade_low_confidence_prompt_scores_author_dispute_as_none() -> None:
    """The Opus re-judge must apply the same dispute-is-not-acceptance rule."""
    prompt = _load_operations()["grade_low_confidence"]["prompt"]
    normalized = " ".join(prompt.split())
    assert "is a dispute and counts as `none`" in normalized


def test_grade_low_confidence_prompt_includes_follow_up_pr_deferral() -> None:
    """The Opus re-judge must apply the same deferral-as-acceptance rule."""
    prompt = _load_operations()["grade_low_confidence"]["prompt"]
    assert "follow-up PR" in prompt
    assert "this seems important" in prompt
    assert "pr_comments.json" in prompt


def test_expensive_ops_are_gated_on_non_zero_comments() -> None:
    """When there are zero AI-reviewer comments, expensive operations
    (LLM calls, script runs) should be skipped to save costs. This test
    ensures the `when` condition properly gates cluster_concerns and its
    dependent operations."""
    ops = _load_operations()
    # cluster_concerns makes an expensive LLM call and should be skipped
    # when there are no comments
    assert (
        ops["cluster_concerns"]["when"] == "{{ stage_pr_comments.comment_count > 0 }}"
    )
    # prepare_concern_representatives depends on cluster_concerns and should
    # also be skipped when there are no comments
    assert (
        ops["prepare_concern_representatives"]["when"]
        == "{{ stage_pr_comments.comment_count > 0 }}"
    )
    # assemble_acceptance_verdicts should also be skipped
    assert (
        ops["assemble_acceptance_verdicts"]["when"]
        == "{{ stage_pr_comments.comment_count > 0 }}"
    )
    # Dependencies should be optional since they might be skipped
    assert ops["prepare_concern_representatives"]["depends_on"] == ["cluster_concerns?"]
    assert ops["post_acceptance_verdicts"]["depends_on"] == [
        "assemble_acceptance_verdicts?"
    ]


def test_fetch_pr_metadata_diffs_through_gh() -> None:
    """PR mode has no checkout of the target repo, so the diff cannot come
    from the script's default `git diff`."""
    args = _load_operations()["fetch_pr_metadata"]["args"]
    assert args["diff-source"] == "gh"
