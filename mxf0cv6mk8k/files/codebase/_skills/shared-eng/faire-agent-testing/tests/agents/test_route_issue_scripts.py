"""Tests for route_issue helper scripts and questionRequest contract."""

import importlib.util
import json
import runpy
import stat
import subprocess
from pathlib import Path

import pytest

ISSUES_DIR = (
    Path(__file__).parent.parent.parent.parent / "faire-agentic-workflows" / "issues"
)
SCRIPTS_DIR = ISSUES_DIR / "scripts"
_COMMON = runpy.run_path(str(SCRIPTS_DIR / "route_issue_common.py"))


def _load_module(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


PREPARE = _load_module(
    "route_issue_prepare_question", SCRIPTS_DIR / "route_issue_prepare_question.py"
)
APPLY = _load_module(
    "route_issue_apply_clarification",
    SCRIPTS_DIR / "route_issue_apply_clarification.py",
)
FORMAT = _load_module(
    "route_issue_format_output", SCRIPTS_DIR / "route_issue_format_output.py"
)
MERGE = _load_module(
    "route_issue_merge_signals", SCRIPTS_DIR / "route_issue_merge_signals.py"
)
VALIDATE = _load_module(
    "route_issue_validate_extraction",
    SCRIPTS_DIR / "route_issue_validate_extraction.py",
)
SCORER = _load_module(
    "route_issue_scorer_scripts", SCRIPTS_DIR / "route_issue_scorer.py"
)
TARGET = _load_module(
    "route_issue_target_scripts", SCRIPTS_DIR / "route_issue_target.py"
)


def test_prepare_question_request_builds_rca_pr_options_with_known_repo():
    routing = {
        "mayAskHuman": True,
        "openQuestions": [
            "I couldn't find enough detail in the ticket to choose confidently. Would you "
            "like me to investigate the root cause first, or work out a fix and raise a PR?"
        ],
        "reason": "Ambiguous",
        "scores": {"ISSUE_RCA": 4, "PLAN_AND_CREATE_PR": 4},
        "repo": "backend",
    }
    request = PREPARE.build_question_request(routing)
    assert request is not None
    assert request["question"].startswith("I couldn't find enough detail")
    assert request["header"] == "Route choice"
    assert len(request["options"]) == 2
    assert request["answerMode"] == "SINGLE_SELECT"
    assert request["options"][0]["key"] == "issue_rca"
    assert request["options"][0]["code_hint"] == "ISSUE_RCA"
    assert request["options"][1]["key"] == "plan_and_create_pr"


def test_prepare_question_request_collects_repo_with_rca_pr_options_when_repo_unknown():
    routing = {
        "mayAskHuman": True,
        "openQuestions": [
            "I couldn't find enough detail in the ticket to choose confidently. Would you "
            "like me to investigate the root cause first, or work out a fix and raise a PR?"
        ],
        "reason": "Ambiguous",
        "scores": {"ISSUE_RCA": 4, "PLAN_AND_CREATE_PR": 4},
        "repo": None,
    }
    request = PREPARE.build_question_request(routing)
    assert request is not None
    keys = [option["key"] for option in request["options"]]
    assert keys == [
        "issue_rca",
        "plan_and_create_pr_backend",
        "plan_and_create_pr_frontend",
        "plan_and_create_pr_ios",
        "plan_and_create_pr_android",
        "plan_and_create_pr_datascience",
    ]
    assert all(
        option["code_hint"] == "PLAN_AND_CREATE_PR" for option in request["options"][1:]
    )


def test_apply_clarification_sets_explicit_route_from_answer():
    signals = {
        "version": 1,
        "target": {"type": "ISSUE", "id": "CG-1", "name": "Bug"},
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Bug"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Broken"},
        ],
        "signals": [],
    }
    routing = {
        "openQuestions": [
            "Would you like me to investigate the root cause first, or work out a fix and raise a PR?"
        ]
    }
    updated = APPLY.apply_clarification(signals, routing, "Investigate root cause")
    assert updated["asked_human"] is True
    assert any(source["id"] == "human_clarification" for source in updated["sources"])
    explicit = [s for s in updated["signals"] if s["kind"] == "explicit_route"]
    assert explicit and explicit[0]["value"] == "ISSUE_RCA"


def test_apply_clarification_combined_route_and_repo_answer_sets_both():
    signals = {
        "version": 1,
        "target": {"type": "ISSUE", "id": "CG-1", "name": "Bug"},
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Bug"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Broken"},
        ],
        "signals": [],
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
    }
    routing = {
        "openQuestions": [
            "I couldn't find enough detail in the ticket to choose confidently. Would you "
            "like me to investigate the root cause first, or work out a fix and raise a PR?"
        ]
    }
    updated = APPLY.apply_clarification(signals, routing, "plan_and_create_pr_backend")
    assert updated["repo"] == "backend"
    assert updated["repo_source_id"] == "human_clarification"
    assert updated["repo_quote"] == "backend"
    explicit = [s for s in updated["signals"] if s["kind"] == "explicit_route"]
    assert explicit and explicit[0]["value"] == "PLAN_AND_CREATE_PR"


def test_repository_question_uses_allowlisted_options_and_rejects_unknown_repo():
    routing = {
        "mayAskHuman": True,
        "openQuestions": ["Which repository should the implementation target?"],
        "reason": "Repository required",
    }
    request = PREPARE.build_question_request(routing)
    assert request is not None
    assert {option["code_hint"] for option in request["options"]} == {
        "android",
        "backend",
        "datascience",
        "frontend",
        "ios",
    }

    signals = {
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Fix it"},
        ],
        "signals": [],
    }
    updated = APPLY.apply_clarification(signals, routing, "repo_backend")
    assert updated["repo"] == "backend"
    with pytest.raises(ValueError, match="must select one of"):
        APPLY.apply_clarification(signals, routing, "payments")


def test_every_repo_option_answer_survives_final_scorer_validation():
    for repo in ("android", "backend", "datascience", "frontend", "ios"):
        signals = {
            "version": 1,
            "target": {"type": "ISSUE", "id": "CG-1", "name": "Bug"},
            "source": "LINEAR",
            "dry_run": False,
            "asked_human": False,
            "status": "",
            "fetch_complete": True,
            "parent_project_id": None,
            "labels": [],
            "project_issues": [],
            "repo": None,
            "repo_source_id": None,
            "repo_quote": None,
            "sources": [
                {"id": "caller_context", "kind": "TRUSTED_CALLER", "text": ""},
                {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix"},
                {
                    "id": "description",
                    "kind": "UNTRUSTED_ISSUE",
                    "text": "Ready for implementation with clear acceptance criteria.",
                },
            ],
            "signals": [
                {
                    "kind": "explicit_implementation_with_acceptance",
                    "value": True,
                    "source_id": "description",
                    "quote": "Ready for implementation with clear acceptance criteria.",
                }
            ],
        }
        routing = {
            "openQuestions": ["Which repository should the implementation target?"]
        }
        updated = APPLY.apply_clarification(signals, routing, f"repo_{repo}")
        workflow_input = TARGET.build_workflow_input(
            input_target_type="ISSUE",
            input_target_value="CG-1",
            target_slug="cg-1",
            source="LINEAR",
            repository_override=None,
            caller_context="",
            dry_run=False,
        )
        result = SCORER.classify_signals(
            updated, workflow_input=workflow_input, scorer_phase="final"
        )
        assert result["route"] == "PLAN_AND_CREATE_PR", (repo, result["reason"])


def test_clarification_route_parsing_requires_exact_supported_answer():
    assert APPLY._route_from_answer("PLAN_AND_CREATE_STACK") == "PLAN_AND_CREATE_STACK"
    assert APPLY._route_from_answer("Create ordered stack") == "PLAN_AND_CREATE_STACK"
    assert APPLY._route_from_answer("don't stack") is None
    assert APPLY._route_from_answer("investigate this later") is None


@pytest.mark.parametrize(
    ("answer", "expected_route", "expected_reason"),
    [
        ("continue", "ISSUE_CONTINUE", "selected CONTINUE"),
        ("replace", "PLAN_AND_CREATE_PR", "Deterministic score"),
        ("stop", None, "selected STOP"),
    ],
)
def test_existing_work_prepare_apply_final_scorer_contract(
    answer: str,
    expected_route: str | None,
    expected_reason: str,
):
    routing = {
        "mayAskHuman": True,
        "openQuestions": ["Should the existing work continue, be replaced, or stop?"],
        "reason": "Existing work is terminal.",
    }
    question_request = PREPARE.build_question_request(routing)
    assert question_request is not None
    assert [option["code_hint"] for option in question_request["options"]] == [
        "continue",
        "replace",
        "stop",
    ]
    signals = {
        "version": 1,
        "target": {"type": "ISSUE", "id": "CG-1", "name": "Fix backend checkout"},
        "source": "LINEAR",
        "dry_run": True,
        "asked_human": False,
        "status": "Done",
        "fetch_complete": True,
        "parent_project_id": None,
        "labels": [],
        "project_issues": [],
        "repo": "backend",
        "repo_source_id": "title",
        "repo_quote": "backend",
        "sources": [
            {
                "id": "title",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Fix backend checkout",
            },
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Implement checkout.",
            },
        ],
        "signals": [
            {
                "kind": "explicit_implementation_intent",
                "value": True,
                "source_id": "title",
                "quote": "Fix backend checkout",
            }
        ],
        "extraction_valid": True,
        "extraction_error": None,
    }
    clarified = APPLY.apply_clarification(signals, routing, answer)
    workflow_input = TARGET.build_workflow_input(
        input_target_type="ISSUE",
        input_target_value="CG-1",
        target_slug="cg-1",
        source="LINEAR",
        repository_override=None,
        caller_context="",
        dry_run=True,
    )
    result = SCORER.classify_signals(
        clarified,
        workflow_input=workflow_input,
        scorer_phase="final",
    )
    assert result["route"] == expected_route
    assert expected_reason in result["reason"]
    assert result["mayAskHuman"] is False
    assert result["maySpawn"] is False
    if answer == "stop":
        assert result["openQuestions"] == []


def test_existing_work_decision_rejects_unknown_or_negated_answer():
    routing = {
        "openQuestions": ["Should the existing work continue, be replaced, or stop?"]
    }
    signals = {"sources": [], "signals": []}
    for answer in ("don't stop", "maybe continue", "restart"):
        with pytest.raises(ValueError, match="must select one of"):
            APPLY.apply_clarification(signals, routing, answer)


def test_merge_combines_compact_extraction_with_source_material():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix checkout"},
        "source": "LINEAR",
        "fetch_complete": True,
        "labels": [],
        "project_issues": [],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix checkout"},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Known localized fix in backend.",
            },
        ],
    }
    extraction = {
        "version": 1,
        "repo": "backend",
        "repo_source_id": "description",
        "repo_quote": "backend",
        "signals": [
            {
                "kind": "known_fix_one_domain",
                "value": True,
                "source_id": "description",
                "quote": "Known localized fix",
            }
        ],
    }
    merged = MERGE.merge_signals(source_material, extraction)
    assert merged["target"] == source_material["target"]
    assert merged["sources"] == source_material["sources"]
    assert merged["signals"] == extraction["signals"]
    assert merged["asked_human"] is False
    assert merged["extraction_valid"] is True
    assert merged["extraction_error"] is None


def test_scorer_accepts_representative_merged_extraction():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix backend checkout"},
        "source": "LINEAR",
        "status": "Todo",
        "fetch_complete": True,
        "parent_project_id": None,
        "labels": [],
        "project_issues": [],
        "sources": [
            {
                "id": "title",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Fix backend checkout",
            },
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Implement checkout.",
            },
        ],
    }
    extraction = {
        "version": 1,
        "repo": "backend",
        "repo_source_id": "title",
        "repo_quote": "backend",
        "signals": [
            {
                "kind": "explicit_implementation_intent",
                "value": True,
                "source_id": "title",
                "quote": "Fix backend checkout",
            }
        ],
    }
    merged = MERGE.merge_signals(source_material, extraction)
    workflow_input = TARGET.build_workflow_input(
        input_target_type="ISSUE",
        input_target_value="CG-1",
        target_slug="cg-1",
        source="LINEAR",
        repository_override=None,
        caller_context="",
        dry_run=True,
    )
    result = SCORER.classify_signals(merged, workflow_input=workflow_input)
    assert result["route"] == "PLAN_AND_CREATE_PR"
    assert "Malformed signal set" not in result["reason"]


def test_scorer_defaults_to_plan_and_create_pr_when_repo_grounded_without_signals():
    title = "[BE] Fix checkout export"
    signals = {
        "version": 1,
        "target": {"type": "ISSUE", "id": "CG-37", "name": title},
        "source": "LINEAR",
        "dry_run": True,
        "asked_human": False,
        "status": "Todo",
        "fetch_complete": True,
        "parent_project_id": None,
        "labels": [],
        "project_issues": [],
        "repo": "backend",
        "repo_source_id": "code_search",
        "repo_quote": "Faire/backend#281596",
        "sources": [
            {"id": "caller_context", "kind": "TRUSTED_CALLER", "text": ""},
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": title},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Export checkout data correctly.",
            },
            {
                "id": "code_search",
                "kind": "UNTRUSTED_TOOL",
                "text": "Found in Faire/backend#281596",
            },
        ],
        "signals": [],
        "extraction_valid": True,
        "extraction_error": None,
    }
    workflow_input = TARGET.build_workflow_input(
        input_target_type="ISSUE",
        input_target_value="CG-37",
        target_slug="cg-37",
        source="LINEAR",
        repository_override=None,
        caller_context="",
        dry_run=True,
    )
    result = SCORER.classify_signals(signals, workflow_input=workflow_input)
    assert result["route"] == "PLAN_AND_CREATE_PR"
    assert result["repo"] == "backend"
    assert result["mayAskHuman"] is False
    assert "no typed routing signals" in result["reason"]
    assert "ISSUE_RCA" not in (result.get("openQuestions") or [""])[0]


def test_scorer_still_clarifies_when_no_repo_and_no_signals():
    signals = {
        "version": 1,
        "target": {"type": "ISSUE", "id": "CG-1", "name": "Ambiguous task"},
        "source": "LINEAR",
        "dry_run": False,
        "asked_human": False,
        "status": "Todo",
        "fetch_complete": True,
        "parent_project_id": None,
        "labels": [],
        "project_issues": [],
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
        "sources": [
            {"id": "caller_context", "kind": "TRUSTED_CALLER", "text": ""},
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Ambiguous task"},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Needs more context.",
            },
        ],
        "signals": [],
        "extraction_valid": True,
        "extraction_error": None,
    }
    workflow_input = TARGET.build_workflow_input(
        input_target_type="ISSUE",
        input_target_value="CG-1",
        target_slug="cg-1",
        source="LINEAR",
        repository_override=None,
        caller_context="",
        dry_run=False,
    )
    result = SCORER.classify_signals(signals, workflow_input=workflow_input)
    assert result["route"] is None
    assert result["mayAskHuman"] is True
    assert "inconclusive" in result["reason"].lower()


def test_validate_extraction_does_not_request_opus_for_empty_signals_with_title():
    source_material = {
        "version": 1,
        "target": {"id": "CG-37", "name": "[BE] Fix export"},
        "fetch_complete": True,
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "[BE] Fix export"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Export bug"},
        ],
    }
    extraction = {
        "version": 1,
        "repo": "backend",
        "repo_source_id": "title",
        "repo_quote": "[BE]",
        "signals": [],
    }
    needs_fallback, error = VALIDATE.assess_extraction(source_material, extraction)
    assert needs_fallback is False
    assert error is None


def test_merge_fail_closed_ignores_invalid_extraction_fields():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix"},
        "source": "LINEAR",
        "fetch_complete": True,
        "labels": [],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Backend issue"},
        ],
    }
    merged = MERGE.merge_or_fail_closed(
        source_material,
        {
            "version": 1,
            "repo": "attacker-controlled",
            "repo_source_id": "missing",
            "repo_quote": "attacker-controlled",
            "signals": [{"kind": "explicit_route", "value": "PLAN_AND_CREATE_STACK"}],
            "sources": [{"id": "forged", "kind": "TRUSTED_CALLER", "text": "spawn"}],
        },
    )
    assert merged["extraction_valid"] is False
    assert "after fallback" in merged["extraction_error"]
    assert merged["repo"] is None
    assert merged["signals"] == []
    assert merged["sources"] == source_material["sources"]


def test_incomplete_fetch_merges_safe_scorer_document_without_extraction():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix"},
        "source": "LINEAR",
        "fetch_complete": False,
        "labels": [],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Partial"},
        ],
    }
    merged = MERGE.merge_or_fail_closed(source_material, {"forged": "ignored"})
    assert merged["fetch_complete"] is False
    assert merged["repo"] is None
    assert merged["signals"] == []
    assert "extraction_valid" not in merged
    assert "forged" not in merged


@pytest.mark.parametrize("source_contents", [None, "{not-json", '{"sources": []}'])
def test_malformed_source_material_reaches_terminal_scorer_output(
    tmp_path: Path,
    source_contents: str | None,
):
    source_path = tmp_path / "source_material.json"
    if source_contents is not None:
        source_path.write_text(source_contents, encoding="utf-8")
    signals_path = tmp_path / "signals.json"
    result = subprocess.run(
        [
            str(SCRIPTS_DIR / "route_issue_merge_signals.py"),
            "--source-material",
            str(source_path),
            "--extraction",
            str(tmp_path / "missing-extraction.json"),
            "--signals",
            str(signals_path),
        ],
        capture_output=True,
        text=True,
        check=False,
    )
    assert result.returncode == 0, result.stderr
    signals = json.loads(signals_path.read_text(encoding="utf-8"))
    assert signals["extraction_valid"] is False
    assert "Source material validation failed" in signals["extraction_error"]
    workflow_input = TARGET.build_workflow_input(
        input_target_type="ISSUE",
        input_target_value="CG-1",
        target_slug="cg-1",
        source="LINEAR",
        repository_override=None,
        caller_context="",
        dry_run=True,
    )
    routing = SCORER.classify_signals(signals, workflow_input=workflow_input)
    assert routing["route"] is None
    assert routing["mayAskHuman"] is False
    assert routing["maySpawn"] is False
    assert "Source material validation failed" in routing["reason"]


def test_merge_rejects_source_copy_and_ungrounded_evidence():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix"},
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Backend issue"},
        ],
    }
    with pytest.raises(ValueError, match="forbidden fields"):
        MERGE.merge_signals(
            source_material,
            {
                "version": 1,
                "sources": source_material["sources"],
                "repo": None,
                "repo_source_id": None,
                "repo_quote": None,
                "signals": [],
            },
        )
    with pytest.raises(ValueError, match="not grounded"):
        MERGE.merge_signals(
            source_material,
            {
                "version": 1,
                "repo": None,
                "repo_source_id": None,
                "repo_quote": None,
                "signals": [
                    {
                        "kind": "known_fix_one_domain",
                        "value": True,
                        "source_id": "description",
                        "quote": "Frontend issue",
                    }
                ],
            },
        )


def test_format_output_excludes_caller_context_from_proposed_prompt():
    routing = {
        "route": "ISSUE_RCA",
        "taskType": "ISSUE_RCA",
        "action": None,
        "targetType": "ISSUE",
        "targetId": "CG-1",
        "entryTargetType": "ISSUE",
        "entryTargetId": "CG-1",
        "repo": None,
        "confidence": "HIGH",
        "reason": "RCA",
        "signals": [],
        "scores": {},
        "scoreEvidence": {},
        "openQuestions": [],
    }
    signals = {
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Checkout bug"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Fails often"},
            {
                "id": "caller_context",
                "kind": "TRUSTED_CALLER",
                "text": "Make brand catalogs fresh, in-stock, and discoverable.",
            },
        ]
    }
    output = FORMAT.build_terminal_output(
        routing,
        signals,
        workflow_input={"samurai_task_token": "smrt_test"},
        artifact_reference="route-issue/cg-1/test",
        has_stable_identity=True,
    )
    assert output["route"] == "ISSUE_RCA"
    assert output["outcome"] == "PROPOSED"
    assert "idempotenceKey" not in output["proposedSamuraiPayload"]
    prompt = output["proposedSamuraiPayload"]["prompt"]
    assert "Checkout bug" in prompt
    assert "Fails often" in prompt
    assert "Make brand catalogs fresh, in-stock, and discoverable." not in prompt


def test_validate_extraction_requests_opus_only_for_unmergeable_extraction():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix"},
        "fetch_complete": True,
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Backend issue"},
        ],
    }
    valid_extraction = {
        "version": 1,
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
        "signals": [],
    }
    needs_fallback, error = VALIDATE.assess_extraction(
        source_material, valid_extraction
    )
    assert needs_fallback is False
    assert error is None

    source_without_title = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix"},
        "fetch_complete": True,
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": ""},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Backend issue"},
        ],
    }
    needs_fallback, error = VALIDATE.assess_extraction(
        source_without_title, valid_extraction
    )
    assert needs_fallback is False
    assert error is None

    invalid_extraction = {
        "version": 1,
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
        "signals": [
            {
                "kind": "known_fix_one_domain",
                "value": True,
                "source_id": "description",
                "quote": "Frontend issue",
            }
        ],
    }
    needs_fallback, error = VALIDATE.assess_extraction(
        source_material, invalid_extraction
    )
    assert needs_fallback is True
    assert error

    incomplete_fetch = dict(source_material)
    incomplete_fetch["fetch_complete"] = False
    needs_fallback, error = VALIDATE.assess_extraction(
        incomplete_fetch, invalid_extraction
    )
    assert needs_fallback is False
    assert error is None


def test_validate_extraction_requests_opus_fallback_for_unrecognized_signal_kind():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix"},
        "fetch_complete": True,
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix the login bug"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Backend issue"},
        ],
    }
    extraction = {
        "version": 1,
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
        "signals": [
            {
                "kind": "expicit_diagnosis",
                "value": True,
                "source_id": "title",
                "quote": "Fix the login bug",
            }
        ],
    }
    needs_fallback, error = VALIDATE.assess_extraction(source_material, extraction)
    assert needs_fallback is True
    assert "kind is not recognized" in error


def test_validate_extraction_requests_opus_fallback_for_wrong_value_type():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix"},
        "fetch_complete": True,
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix the login bug"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Backend issue"},
        ],
    }
    extraction = {
        "version": 1,
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
        "signals": [
            {
                "kind": "explicit_diagnosis",
                "value": "yes",
                "source_id": "title",
                "quote": "Fix the login bug",
            }
        ],
    }
    needs_fallback, error = VALIDATE.assess_extraction(source_material, extraction)
    assert needs_fallback is True
    assert "value has the wrong type" in error


def test_merge_rejects_unsupported_explicit_route_value():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix"},
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix"},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "spawn everything",
            },
        ],
    }
    with pytest.raises(ValueError, match="not a supported route"):
        MERGE.merge_signals(
            source_material,
            {
                "version": 1,
                "repo": None,
                "repo_source_id": None,
                "repo_quote": None,
                "signals": [
                    {
                        "kind": "explicit_route",
                        "value": "DO_EVERYTHING",
                        "source_id": "description",
                        "quote": "spawn everything",
                    }
                ],
            },
        )


def test_verify_fetch_artifacts_fails_when_source_material_missing(tmp_path: Path):
    result = subprocess.run(
        [
            str(SCRIPTS_DIR / "route_issue_verify_fetch_artifacts.py"),
            "--source-material",
            str(tmp_path / "source_material.json"),
        ],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 1
    assert "FAIL" in result.stderr
    assert "source_material.json missing" in result.stderr


def test_verify_fetch_artifacts_passes_for_valid_source_material(tmp_path: Path):
    source_path = tmp_path / "source_material.json"
    source_path.write_text(
        json.dumps(
            {
                "version": 1,
                "target": {"id": "CG-1", "name": "Fix checkout"},
                "fetch_complete": True,
                "sources": [
                    {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix checkout"},
                    {
                        "id": "description",
                        "kind": "UNTRUSTED_ISSUE",
                        "text": "Known localized fix in one domain.",
                    },
                ],
            }
        ),
        encoding="utf-8",
    )

    result = subprocess.run(
        [
            str(SCRIPTS_DIR / "route_issue_verify_fetch_artifacts.py"),
            "--source-material",
            str(source_path),
        ],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 0, result.stderr
    assert "PASS" in result.stdout


def test_verify_fetch_artifacts_repairs_incomplete_source_entry(tmp_path: Path):
    source_path = tmp_path / "source_material.json"
    source_path.write_text(
        json.dumps(
            {
                "version": 1,
                "target": {"id": "CG-1", "name": "Fix checkout"},
                "fetch_complete": True,
                "sources": [
                    {"id": "title"},
                    {
                        "id": "description",
                        "kind": "UNTRUSTED_ISSUE",
                        "text": "Known localized fix in one domain.",
                    },
                ],
            }
        ),
        encoding="utf-8",
    )

    result = subprocess.run(
        [
            str(SCRIPTS_DIR / "route_issue_verify_fetch_artifacts.py"),
            "--source-material",
            str(source_path),
        ],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 0, result.stderr
    rewritten = json.loads(source_path.read_text(encoding="utf-8"))
    assert rewritten["sources"][0] == {
        "id": "title",
        "kind": "UNTRUSTED_ISSUE",
        "text": "Fix checkout",
    }


def test_new_route_issue_scripts_are_executable():
    for script_name in (
        "route_issue_prepare_question.py",
        "route_issue_apply_clarification.py",
        "route_issue_format_output.py",
        "route_issue_merge_signals.py",
        "route_issue_validate_extraction.py",
        "route_issue_verify_fetch_artifacts.py",
    ):
        script = SCRIPTS_DIR / script_name
        assert script.stat().st_mode & stat.S_IXUSR


def test_route_issue_common_exports_shared_patterns():
    assert _COMMON["REPO_QUESTION_PATTERN"].search("Which repository should we use?")
    assert _COMMON["CONTINUE_QUESTION_PATTERN"].search("Should approved work continue?")


def test_target_scope_is_stable_per_task_and_isolates_other_tasks(tmp_path: Path):
    common = dict(
        issue_key="CG-1",
        project_id=None,
        project_name=None,
        samurai_request_token="smrr_1",
        stored_answers_root=tmp_path,
    )
    first = TARGET.resolve_target(**common, samurai_task_token="smrt_1")
    retry = TARGET.resolve_target(**common, samurai_task_token="smrt_1")
    other = TARGET.resolve_target(**common, samurai_task_token="smrt_2")
    assert first["artifact_root"] == retry["artifact_root"]
    assert first["artifact_root"] != other["artifact_root"]
    assert first["has_stable_identity"] is True


def test_target_rejects_forged_samurai_identity(tmp_path: Path):
    with pytest.raises(TARGET.TargetError, match="invalid format"):
        TARGET.resolve_target(
            issue_key="CG-1",
            project_id=None,
            project_name=None,
            samurai_request_token="request-1",
            samurai_task_token="task-1",
            stored_answers_root=tmp_path,
        )


def test_spawn_decision_has_stable_key_and_exact_payload():
    routing = {
        "route": "PLAN_AND_CREATE_STACK",
        "taskType": "PLAN_AND_CREATE_STACK",
        "targetType": "ISSUE",
        "targetId": "CG-1",
        "entryTargetType": "ISSUE",
        "entryTargetId": "CG-1",
        "repo": "backend",
        "reason": "ordered migration",
        "maySpawn": True,
        "openQuestions": [],
    }
    signals = {
        "issue_assignee_email": "owner@faire.com",
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Migration"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Two phases"},
        ],
    }
    kwargs = dict(
        workflow_input={"samurai_task_token": "smrt_1"},
        artifact_reference="route-issue/cg-1/scope",
        has_stable_identity=True,
    )
    first = FORMAT.build_terminal_output(routing, signals, **kwargs)
    retry = FORMAT.build_terminal_output(routing, signals, **kwargs)
    assert first["outcome"] == "SPAWN"
    payload = first["proposedSamuraiPayload"]
    first_key = payload["idempotenceKey"]
    retry_key = retry["proposedSamuraiPayload"]["idempotenceKey"]
    assert first_key == retry_key
    assert payload == {
        "prompt": "Migration\nTwo phases",
        "repo": "backend",
        "assigneeEmail": "owner@faire.com",
        "graphite": True,
        "idempotenceKey": first_key,
    }
    assert all(value is not None for value in payload.values())

    other_target = dict(routing, targetId="CG-2", entryTargetId="CG-2")
    other = FORMAT.build_terminal_output(other_target, signals, **kwargs)
    assert other["proposedSamuraiPayload"]["idempotenceKey"] != first_key


def test_pr_spawn_payload_matches_assign_work_to_samurai_schema():
    routing = {
        "route": "PLAN_AND_CREATE_PR",
        "taskType": "PLAN_AND_CREATE_PR",
        "targetType": "ISSUE",
        "targetId": "CG-4153",
        "entryTargetType": "ISSUE",
        "entryTargetId": "CG-4153",
        "repo": "frontend",
        "reason": "explicit implementation intent",
        "maySpawn": True,
        "openQuestions": [],
    }
    signals = {
        "sources": [
            {
                "id": "title",
                "kind": "UNTRUSTED_ISSUE",
                "text": "add ⚙️ emoji to frontend readme",
            }
        ]
    }
    output = FORMAT.build_terminal_output(
        routing,
        signals,
        workflow_input={"samurai_task_token": "smrt_1"},
        artifact_reference="route-issue/cg-4153/scope",
        has_stable_identity=True,
    )

    payload = output["proposedSamuraiPayload"]
    assert output["outcome"] == "SPAWN"
    assert payload == {
        "prompt": "add ⚙️ emoji to frontend readme",
        "repo": "frontend",
        "assigneeEmail": "pr-bot@faire.com",
        "idempotenceKey": payload["idempotenceKey"],
    }
    assert all(value is not None for value in payload.values())


def test_spawn_idempotence_key_changes_with_repo_and_action():
    routing = {
        "route": "PLAN_AND_CREATE_PR",
        "taskType": "PLAN_AND_CREATE_PR",
        "action": "IMPLEMENT",
        "targetType": "ISSUE",
        "targetId": "CG-1",
        "entryTargetType": "ISSUE",
        "entryTargetId": "CG-1",
        "repo": "backend",
        "reason": "explicit implementation intent",
        "maySpawn": True,
        "openQuestions": [],
    }
    signals = {"sources": []}
    kwargs = dict(
        workflow_input={"samurai_task_token": "smrt_1"},
        artifact_reference="route-issue/cg-1/scope",
        has_stable_identity=True,
    )
    baseline = FORMAT.build_terminal_output(routing, signals, **kwargs)
    baseline_key = baseline["proposedSamuraiPayload"]["idempotenceKey"]

    other_repo = FORMAT.build_terminal_output(
        dict(routing, repo="frontend"), signals, **kwargs
    )
    assert other_repo["proposedSamuraiPayload"]["idempotenceKey"] != baseline_key

    other_action = FORMAT.build_terminal_output(
        dict(routing, action="PLAN"), signals, **kwargs
    )
    assert other_action["proposedSamuraiPayload"]["idempotenceKey"] != baseline_key

    identical = FORMAT.build_terminal_output(routing, signals, **kwargs)
    assert identical["proposedSamuraiPayload"]["idempotenceKey"] == baseline_key


def test_format_output_assignee_email_falls_back_for_non_string_value():
    routing = {
        "route": "ISSUE_RCA",
        "targetType": "ISSUE",
        "targetId": "CG-1",
        "entryTargetType": "ISSUE",
        "entryTargetId": "CG-1",
        "maySpawn": False,
        "openQuestions": [],
    }
    signals = {
        "sources": [],
        "issue_assignee_email": {"email": "owner@faire.com"},
    }
    output = FORMAT.build_terminal_output(
        routing,
        signals,
        workflow_input={"samurai_task_token": "smrt_1"},
        artifact_reference="route-issue/cg-1/scope",
        has_stable_identity=True,
    )
    assert output["proposedSamuraiPayload"]["assigneeEmail"] == "pr-bot@faire.com"


def test_open_questions_without_permission_are_proposed_not_clarify():
    routing = {
        "route": "PLAN_AND_CREATE_PR",
        "maySpawn": False,
        "mayAskHuman": False,
        "openQuestions": ["Which repository?"],
    }
    output = FORMAT.build_terminal_output(
        routing,
        {"sources": []},
        workflow_input={"samurai_task_token": "smrt_1"},
        artifact_reference="route-issue/cg-1/scope",
        has_stable_identity=True,
    )
    assert output["outcome"] == "PROPOSED"
    assert output["questionRequest"] is None


def test_caller_context_quote_must_be_grounded():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Issue"},
        "fetch_complete": True,
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Issue"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Details"},
        ],
    }
    authoritative = MERGE.with_trusted_caller_context(
        source_material, {"caller_context": "Please create a PR"}
    )
    extraction = {
        "version": 1,
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
        "signals": [
            {
                "kind": "explicit_route",
                "value": "PLAN_AND_CREATE_PR",
                "source_id": "caller_context",
                "quote": "fabricated",
            }
        ],
    }
    with pytest.raises(ValueError, match="not grounded"):
        MERGE.merge_signals(authoritative, extraction)


def test_stamp_labels_source_appends_missing_mirror():
    source_material = {
        "version": 1,
        "target": {"id": "CG-3935", "name": "Issue"},
        "fetch_complete": True,
        "labels": ["task:code", "Backend"],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Issue"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Details"},
        ],
    }
    stamped = MERGE.prepare_source_material_for_extraction(source_material)
    labels_sources = [
        source for source in stamped["sources"] if source.get("id") == "labels"
    ]
    assert len(labels_sources) == 1
    assert labels_sources[0]["kind"] == "UNTRUSTED_ISSUE"
    assert labels_sources[0]["text"] == "task:code Backend"


def test_stamp_labels_source_preserves_existing_mirror():
    existing = {
        "id": "labels",
        "kind": "UNTRUSTED_ISSUE",
        "text": "task:code Backend extra",
    }
    source_material = {
        "version": 1,
        "target": {"id": "CG-3935", "name": "Issue"},
        "fetch_complete": True,
        "labels": ["task:code", "Backend"],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Issue"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Details"},
            existing,
        ],
    }
    stamped = MERGE.prepare_source_material_for_extraction(source_material)
    labels_sources = [
        source for source in stamped["sources"] if source.get("id") == "labels"
    ]
    assert labels_sources == [existing]


def test_merge_stamps_labels_before_scorer_validation():
    source_material = {
        "version": 1,
        "target": {"id": "CG-3935", "name": "Issue"},
        "source": "LINEAR",
        "status": "Todo",
        "fetch_complete": True,
        "parent_project_id": "project-uuid",
        "labels": ["task:code"],
        "project_issues": [],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Issue"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Details"},
        ],
    }
    extraction = {
        "version": 1,
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
        "signals": [
            {
                "kind": "project_root_control_issue",
                "value": True,
                "source_id": "labels",
                "quote": "task:code",
            }
        ],
    }
    merged = MERGE.merge_or_fail_closed(source_material, extraction)
    assert merged["extraction_valid"] is True
    assert any(source["id"] == "labels" for source in merged["sources"])


def test_merge_strips_ungrounded_repo():
    title = "CatalogsBrandProductsSearchServiceIndexedDataLoaderTest"
    source_material = {
        "version": 1,
        "target": {"id": "CG-37", "name": title},
        "fetch_complete": True,
        "labels": [],
        "project_issues": [],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": title},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Fix backend repo indexing.",
            },
            {
                "id": "project_summary",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Work spans the backend repo.",
            },
        ],
    }
    extraction = {
        "version": 1,
        "repo": "backend",
        "repo_source_id": "title",
        "repo_quote": title,
        "signals": [
            {
                "kind": "explicit_implementation_with_acceptance",
                "value": True,
                "source_id": "description",
                "quote": "Fix backend repo indexing.",
            }
        ],
    }
    merged = MERGE.merge_signals(source_material, extraction)
    assert merged["repo"] is None
    assert merged["repo_source_id"] is None
    assert merged["repo_quote"] is None


def test_validate_extraction_accepts_caller_context_explicit_route():
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Spec apply"},
        "fetch_complete": True,
        "labels": [],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Spec apply"},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": "Continue work"},
        ],
    }
    extraction = {
        "version": 1,
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
        "signals": [
            {
                "kind": "explicit_route",
                "value": "ISSUE_CONTINUE",
                "source_id": "caller_context",
                "quote": "spec-apply continuation",
            }
        ],
    }
    workflow_input = TARGET.build_workflow_input(
        input_target_type="ISSUE",
        input_target_value="CG-1",
        target_slug="cg-1",
        source="LINEAR",
        repository_override=None,
        caller_context="spec-apply continuation",
        dry_run=True,
    )
    needs_fallback, error = VALIDATE.assess_extraction(
        source_material, extraction, workflow_input=workflow_input
    )
    assert needs_fallback is False
    assert error is None


def test_scorer_accepts_be_title_tag_repo_grounding():
    title = "[BE] Fix checkout export"
    signals = {
        "version": 1,
        "target": {"type": "ISSUE", "id": "CG-4058", "name": title},
        "source": "LINEAR",
        "dry_run": True,
        "asked_human": False,
        "status": "Todo",
        "fetch_complete": True,
        "parent_project_id": None,
        "labels": [],
        "project_issues": [],
        "repo": "backend",
        "repo_source_id": "title",
        "repo_quote": "[BE]",
        "sources": [
            {"id": "caller_context", "kind": "TRUSTED_CALLER", "text": ""},
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": title},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Implement checkout export fix.",
            },
        ],
        "signals": [
            {
                "kind": "explicit_implementation_intent",
                "value": True,
                "source_id": "title",
                "quote": title,
            }
        ],
        "extraction_valid": True,
        "extraction_error": None,
    }
    workflow_input = TARGET.build_workflow_input(
        input_target_type="ISSUE",
        input_target_value="CG-4058",
        target_slug="cg-4058",
        source="LINEAR",
        repository_override=None,
        caller_context="",
        dry_run=True,
    )
    result = SCORER.classify_signals(signals, workflow_input=workflow_input)
    assert result["route"] == "PLAN_AND_CREATE_PR"
    assert "repo value must appear as a whole token" not in result["reason"]


def test_repo_grounded_in_quote_accepts_path_segment():
    repo_grounded = _COMMON["repo_grounded_in_quote"]
    assert repo_grounded("backend", "Faire/backend#281596") is True
    assert repo_grounded("backend", "github.com/Faire/backend") is True
    assert repo_grounded("backend", "/backend/") is True


def test_repo_grounded_in_quote_rejects_embedded_substring():
    repo_grounded = _COMMON["repo_grounded_in_quote"]
    assert repo_grounded("backend", "mybackend") is False
    assert repo_grounded("backend", "backendfoo") is False


def test_repo_grounded_in_quote_accepts_title_bracket_tags():
    repo_grounded = _COMMON["repo_grounded_in_quote"]
    assert repo_grounded("backend", "[BE]") is True
    assert repo_grounded("frontend", "[FS]") is False


def test_normalize_source_material_converts_linear_issue_dump():
    normalize = _COMMON["normalize_source_material"]
    source_material = {
        "version": 1,
        "target": {"id": "CG-4153"},
        "fetch_complete": True,
        "sources": [
            {
                "type": "linear_issue",
                "id": "CG-4153",
                "title": "Spec apply continuation",
                "description": "Continue the spec-apply work.",
            }
        ],
    }
    normalized = normalize(source_material)
    assert normalized["target"]["name"] == "Spec apply continuation"
    assert normalized["sources"] == [
        {
            "id": "title",
            "kind": "UNTRUSTED_ISSUE",
            "text": "Spec apply continuation",
        },
        {
            "id": "description",
            "kind": "UNTRUSTED_ISSUE",
            "text": "Continue the spec-apply work.",
        },
    ]


def test_normalize_source_material_recovers_target_name_from_title_source():
    normalize = _COMMON["normalize_source_material"]
    source_material = {
        "version": 1,
        "target": {"id": "CG-37"},
        "fetch_complete": True,
        "sources": [
            {
                "id": "title",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Checkout export fails",
            }
        ],
    }
    normalized = normalize(source_material)
    assert normalized["target"]["name"] == "Checkout export fails"
    assert normalized["sources"][0]["id"] == "title"
    assert normalized["sources"][0]["text"] == "Checkout export fails"
    assert normalized["sources"][1] == {
        "id": "description",
        "kind": "UNTRUSTED_ISSUE",
        "text": "",
    }


def test_normalize_source_material_recovers_target_name_from_issue_key():
    normalize = _COMMON["normalize_source_material"]
    source_material = {
        "version": 1,
        "target": {"id": "CG-37"},
        "fetch_complete": True,
        "sources": [{"id": "CG-37", "text": ""}],
    }
    normalized = normalize(source_material)
    assert normalized["target"]["name"] == "CG-37"
    assert normalized["sources"] == [
        {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": ""},
    ]


def test_normalize_source_material_recovers_empty_contracted_title_from_linear_dump():
    normalize = _COMMON["normalize_source_material"]
    title = (
        "Reduce runtime of `CatalogsBrandProductsSearchServiceIndexedDataLoaderTest`"
    )
    source_material = {
        "version": 1,
        "target": {"id": "CG-37", "name": "CG-37"},
        "fetch_complete": True,
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": ""},
            {
                "type": "linear_issue",
                "id": "CG-37",
                "title": title,
                "description": "",
            },
        ],
    }
    normalized = normalize(source_material)
    assert normalized["target"]["name"] == title
    assert normalized["sources"][0] == {
        "id": "title",
        "kind": "UNTRUSTED_ISSUE",
        "text": title,
    }
    assert normalized["sources"][1]["text"] == ""


def test_assess_source_material_fails_when_title_text_empty():
    assess = _load_module(
        "route_issue_verify_fetch_artifacts",
        SCRIPTS_DIR / "route_issue_verify_fetch_artifacts.py",
    ).assess_source_material
    source_material = {
        "version": 1,
        "target": {"id": "CG-37", "name": "CG-37"},
        "fetch_complete": True,
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": ""},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": ""},
        ],
    }
    failure = assess(source_material)
    assert failure is not None
    assert "title" in failure
    assert "non-empty text" in failure


def test_verify_fetch_artifacts_fails_when_title_text_empty(tmp_path: Path):
    source_path = tmp_path / "source_material.json"
    source_path.write_text(
        json.dumps(
            {
                "version": 1,
                "target": {"id": "CG-37", "name": "CG-37"},
                "fetch_complete": True,
                "sources": [
                    {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": ""},
                    {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": ""},
                ],
            }
        ),
        encoding="utf-8",
    )

    result = subprocess.run(
        [
            str(SCRIPTS_DIR / "route_issue_verify_fetch_artifacts.py"),
            "--source-material",
            str(source_path),
        ],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 1
    assert (
        "non-empty text" in result.stderr or "must include id 'title'" in result.stderr
    )
    rewritten = json.loads(source_path.read_text(encoding="utf-8"))
    title_sources = [
        source for source in rewritten["sources"] if source["id"] == "title"
    ]
    assert not title_sources or not title_sources[0]["text"].strip()


def test_normalize_source_material_creates_empty_description_source():
    normalize = _COMMON["normalize_source_material"]
    source_material = {
        "version": 1,
        "target": {"id": "CG-37", "name": "Checkout export fails"},
        "fetch_complete": True,
        "sources": [
            {
                "id": "title",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Checkout export fails",
            }
        ],
    }
    normalized = normalize(source_material)
    description_sources = [
        source for source in normalized["sources"] if source["id"] == "description"
    ]
    assert len(description_sources) == 1
    assert description_sources[0]["text"] == ""


def test_normalize_source_material_preserves_contracted_shape():
    normalize = _COMMON["normalize_source_material"]
    source_material = {
        "version": 1,
        "target": {"id": "CG-1", "name": "Fix checkout"},
        "fetch_complete": True,
        "labels": ["task:code"],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Fix checkout"},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Known localized fix in one domain.",
            },
            {"id": "status", "kind": "UNTRUSTED_ISSUE", "text": "Todo"},
            {"id": "labels", "kind": "UNTRUSTED_ISSUE", "text": "task:code"},
        ],
    }
    normalized = normalize(source_material)
    assert normalized["target"] == source_material["target"]
    assert normalized["sources"] == source_material["sources"]


def test_normalize_source_material_adds_empty_project_issues_and_labels():
    normalize = _COMMON["normalize_source_material"]
    source_material = {
        "version": 1,
        "target": {"id": "CG-3937", "name": "Project child"},
        "fetch_complete": True,
        "parent_project_id": "project-uuid",
        "sources": [
            {
                "id": "title",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Project child",
            },
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Child issue work.",
            },
        ],
    }
    normalized = normalize(source_material)
    assert normalized["project_issues"] == []
    assert normalized["labels"] == []


def test_normalize_source_material_coerces_string_project_issues():
    normalize = _COMMON["normalize_source_material"]
    source_material = {
        "version": 1,
        "target": {"id": "CG-37", "name": "Project child"},
        "fetch_complete": True,
        "project_issues": ["CG-23", "CG-24"],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Project child"},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Child issue work.",
            },
        ],
    }
    normalized = normalize(source_material)
    assert normalized["project_issues"] == [
        {"id": "CG-23", "labels": []},
        {"id": "CG-24", "labels": []},
    ]


def test_normalize_source_material_normalizes_project_issue_mappings():
    normalize = _COMMON["normalize_source_material"]
    source_material = {
        "version": 1,
        "target": {"id": "CG-37", "name": "Project child"},
        "fetch_complete": True,
        "project_issues": [
            {"id": "CG-23", "status": "Todo"},
            {"id": "CG-24", "labels": ["task:code"]},
        ],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Project child"},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Child issue work.",
            },
        ],
    }
    normalized = normalize(source_material)
    assert normalized["project_issues"] == [
        {"id": "CG-23", "status": "Todo", "labels": []},
        {"id": "CG-24", "labels": ["task:code"]},
    ]


def test_normalize_source_material_drops_invalid_project_issues():
    normalize = _COMMON["normalize_source_material"]
    source_material = {
        "version": 1,
        "target": {"id": "CG-37", "name": "Project child"},
        "fetch_complete": True,
        "project_issues": ["CG-23", 42, None, "", {"id": "CG-24", "labels": []}],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": "Project child"},
            {
                "id": "description",
                "kind": "UNTRUSTED_ISSUE",
                "text": "Child issue work.",
            },
        ],
    }
    normalized = normalize(source_material)
    assert normalized["project_issues"] == [
        {"id": "CG-23", "labels": []},
        {"id": "CG-24", "labels": []},
    ]


def test_verify_fetch_artifacts_normalizes_malformed_source_material_in_place(
    tmp_path: Path,
):
    source_path = tmp_path / "source_material.json"
    source_path.write_text(
        json.dumps(
            {
                "version": 1,
                "target": {"id": "CG-4153"},
                "fetch_complete": True,
                "sources": [
                    {
                        "type": "linear_issue",
                        "title": "Spec apply continuation",
                        "description": "Continue the spec-apply work.",
                    }
                ],
            }
        ),
        encoding="utf-8",
    )

    result = subprocess.run(
        [
            str(SCRIPTS_DIR / "route_issue_verify_fetch_artifacts.py"),
            "--source-material",
            str(source_path),
        ],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 0, result.stderr
    rewritten = json.loads(source_path.read_text(encoding="utf-8"))
    assert rewritten["target"]["name"] == "Spec apply continuation"
    assert {source["id"] for source in rewritten["sources"]} == {"title", "description"}
