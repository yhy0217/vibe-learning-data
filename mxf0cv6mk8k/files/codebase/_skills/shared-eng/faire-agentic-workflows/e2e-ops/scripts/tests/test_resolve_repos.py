"""Unit tests for scripts/resolve_repos.py."""

from __future__ import annotations

import importlib.util
import json
import os
import subprocess
from pathlib import Path
from types import ModuleType

import pytest

SCRIPT = Path(__file__).resolve().parents[1] / "resolve_repos.py"
RESOLVE_REPOS_SCHEMA = SCRIPT.parents[1] / "contracts/resolve-repos.schema.json"


def _load_module(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
    *,
    isolate_repo_search: bool = False,
) -> ModuleType:
    monkeypatch.chdir(tmp_path)
    monkeypatch.syspath_prepend(str(SCRIPT.parent))
    for name in importlib.import_module("workflow_inputs").RUN_ID_ENV_NAMES:
        monkeypatch.delenv(name, raising=False)
    # Default HOME to an empty dir so the "$HOME/<repo>" candidate never wins
    # ahead of the relative candidates under the test cwd.
    monkeypatch.setenv("HOME", str(tmp_path / "home"))
    spec = importlib.util.spec_from_file_location("resolve_repos", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    if isolate_repo_search:
        monkeypatch.setattr(
            module,
            "DEFAULT_CANDIDATE_TEMPLATES",
            tuple(
                template
                for template in module.DEFAULT_CANDIDATE_TEMPLATES
                if not template.startswith("/")
            ),
        )
    return module


def _mk_repo(base: Path, name: str) -> Path:
    (base / name / ".git").mkdir(parents=True)
    return base / name


class _FakeGit:
    """Records git invocations; configurable shallow + checkout result."""

    def __init__(self, shallow: bool = False, checkout_ok: bool = True) -> None:
        self.calls: list[tuple[tuple[str, ...], str | None]] = []
        self.kwargs: list[dict] = []
        self.shallow = shallow
        self.checkout_ok = checkout_ok

    def __call__(
        self,
        cmd,
        cwd=None,
        capture_output=False,
        text=False,
        check=False,
        timeout=None,
        **kwargs,
    ):
        self.calls.append((tuple(cmd), cwd))
        self.kwargs.append(kwargs)
        rc, out = 0, ""
        if cmd[:2] == ["git", "rev-parse"]:
            out = "true" if self.shallow else "false"
        elif cmd[:2] == ["git", "checkout"] and "--detach" in cmd:
            rc = 0 if self.checkout_ok else 1
        return subprocess.CompletedProcess(cmd, rc, out, "")


def _resolution(tmp_path: Path) -> dict:
    return json.loads((tmp_path / "tmp" / "repo-resolution.json").read_text())


def test_resolves_local_and_infra_repos(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch, isolate_repo_search=True)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    _mk_repo(tmp_path, "crafting-terraform")  # platform-configs absent
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert module.main(["--repo-type", "backend"]) == 0

    res = _resolution(tmp_path)
    assert res["inputs"]["repo_type"] == "backend"
    assert res["shared_eng_path"] == str(SCRIPT.resolve().parents[3])
    assert res["repo_to_bisect_path"] == os.path.realpath(str(tmp_path / "backend"))
    assert res["repo_test_code_path"] == os.path.realpath(str(tmp_path / "frontend"))
    assert res["repo_backend_path"] == os.path.realpath(str(tmp_path / "backend"))
    assert res["infra_repo_paths"]["crafting_terraform"] == os.path.realpath(
        str(tmp_path / "crafting-terraform")
    )
    assert res["infra_repo_paths"]["platform_config"] is None


def test_resolution_output_matches_contract_keys(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    _mk_repo(tmp_path, "crafting-terraform")
    _mk_repo(tmp_path, "platform-configs")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert module.main(["--repo-type", "backend"]) == 0

    schema = json.loads(RESOLVE_REPOS_SCHEMA.read_text(encoding="utf-8"))
    res = _resolution(tmp_path)
    assert set(res) == set(schema["required"])
    assert set(res["inputs"]) == set(schema["properties"]["inputs"]["properties"])
    assert set(res["infra_repo_paths"]) == set(
        schema["properties"]["infra_repo_paths"]["required"]
    )


def test_resolves_platform_configs_repo(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    _mk_repo(tmp_path, "platform-configs")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert module.main(["--repo-type", "backend"]) == 0

    res = _resolution(tmp_path)
    assert res["infra_repo_paths"]["platform_config"] == os.path.realpath(
        str(tmp_path / "platform-configs")
    )


def test_repo_alias_resolves_to_repo_type(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert module.main(["--repo", "backend"]) == 0

    res = _resolution(tmp_path)
    assert res["inputs"]["repo_type"] == "backend"
    assert res["repo_to_bisect_path"] == os.path.realpath(str(tmp_path / "backend"))


def test_repo_type_takes_precedence_over_repo_alias(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert module.main(["--repo-type", "backend", "--repo", "frontend"]) == 0

    res = _resolution(tmp_path)
    assert res["inputs"]["repo_type"] == "backend"
    assert res["repo_to_bisect_path"] == os.path.realpath(str(tmp_path / "backend"))


def test_missing_repos_fall_back_to_root(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch, isolate_repo_search=True)
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert module.main(["--repo-type", "backend"]) == 0

    res = _resolution(tmp_path)
    assert res["repo_to_bisect_path"] == "/backend"
    assert res["repo_test_code_path"] == "/frontend"
    assert res["repo_backend_path"] == "/backend"
    assert res["infra_repo_paths"] == {
        "crafting_terraform": None,
        "platform_config": None,
    }


def test_commit_sha_triggers_detached_checkout(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    fake = _FakeGit()
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "backend", "--commit-sha", "abc123"]) == 0

    backend_path = os.path.realpath(str(tmp_path / "backend"))
    fetch_call = (("git", "fetch", "origin", "abc123"), backend_path)
    checkout_call = (("git", "checkout", "abc123", "--detach"), backend_path)
    assert fetch_call in fake.calls
    assert checkout_call in fake.calls
    assert fake.calls.index(fetch_call) < fake.calls.index(checkout_call)
    assert _resolution(tmp_path)["inputs"]["commit_sha"] == "abc123"


def test_frontend_default_still_resolves_backend_path_for_smoke(
    tmp_path, monkeypatch
) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "frontend")
    _mk_repo(tmp_path, "backend")
    fake = _FakeGit()
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "frontend"]) == 0

    frontend = os.path.realpath(str(tmp_path / "frontend"))
    backend = os.path.realpath(str(tmp_path / "backend"))
    res = _resolution(tmp_path)
    assert res["repo_to_bisect_path"] == frontend
    assert res["repo_backend_path"] == backend


def test_branch_triggers_checkout_and_pull(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    fake = _FakeGit()
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "backend", "--branch", "release/e2e"]) == 0

    backend_path = os.path.realpath(str(tmp_path / "backend"))
    assert (
        ("git", "fetch", "origin", "release/e2e"),
        backend_path,
    ) in fake.calls
    assert (("git", "checkout", "release/e2e"), backend_path) in fake.calls
    assert (
        ("git", "pull", "--ff-only", "origin", "release/e2e"),
        backend_path,
    ) in fake.calls
    assert _resolution(tmp_path)["inputs"]["branch"] == "release/e2e"


def test_branch_and_commit_sha_fetches_both_before_detached_checkout(
    tmp_path, monkeypatch
) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    fake = _FakeGit()
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert (
        module.main(
            [
                "--repo-type",
                "backend",
                "--branch",
                "release/e2e",
                "--commit-sha",
                "abc123",
            ]
        )
        == 0
    )

    backend_path = os.path.realpath(str(tmp_path / "backend"))
    expected_calls = [
        (("git", "fetch", "origin", "release/e2e"), backend_path),
        (("git", "checkout", "release/e2e"), backend_path),
        (("git", "pull", "--ff-only", "origin", "release/e2e"), backend_path),
        (("git", "fetch", "origin", "abc123"), backend_path),
        (("git", "checkout", "abc123", "--detach"), backend_path),
    ]
    call_indexes = [fake.calls.index(call) for call in expected_calls]

    assert call_indexes == sorted(call_indexes)


def test_writes_canonicalized_profile_inputs(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    monkeypatch.setenv("OZ_RUN_ID", "oz-run-1")
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert (
        module.main(
            [
                "--repo-type",
                " backend ",
                "--commit-sha",
                "46bb0ee",
                "--branch",
                " release/e2e ",
                "--artifacts-s3-path",
                "faire-us-east-1-tools2-e2e-data/backend/46bb0ee/retailer-e2e",
                "--e2e-project",
                "retailer-e2e",
                "--trigger-from",
                "https://buildkite.com/faire/main-backend-e2e-retailer/builds/36098",
            ]
        )
        == 0
    )

    assert _resolution(tmp_path)["inputs"] == {
        "repo_type": "backend",
        "commit_sha": "46bb0ee",
        "branch": "release/e2e",
        "artifacts_s3_path": "faire-us-east-1-tools2-e2e-data/backend/46bb0ee/retailer-e2e",
        "artifacts_path": "./tmp",
        "e2e_project": "retailer-e2e",
        "trigger_from": "https://buildkite.com/faire/main-backend-e2e-retailer/builds/36098",
        "run_id": "oz-run-1",
    }


def test_placeholder_values_are_normalized_to_empty_inputs(
    tmp_path, monkeypatch
) -> None:
    module = _load_module(tmp_path, monkeypatch)
    monkeypatch.setenv("RUN_ID", "run-7")
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert (
        module.main(
            [
                "--repo-type",
                "backend",
                "--commit-sha",
                "None",
                "--branch",
                "null",
                "--artifacts-s3-path",
                "null",
                "--e2e-project",
                "",
                "--trigger-from",
                "none",
            ]
        )
        == 0
    )

    assert _resolution(tmp_path)["inputs"] == {
        "repo_type": "backend",
        "commit_sha": "",
        "branch": "",
        "artifacts_s3_path": "",
        "artifacts_path": "./tmp",
        "e2e_project": "",
        "trigger_from": "",
        "run_id": "run-7",
    }


def test_failed_checkout_falls_back_to_main(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    fake = _FakeGit(checkout_ok=False)
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "backend", "--commit-sha", "deadsha"]) == 0
    assert any(c[0] == ("git", "checkout", "main") for c in fake.calls), fake.calls


def test_shallow_repo_is_unshallowed(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    fake = _FakeGit(shallow=True)
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "backend"]) == 0
    assert any(c[0] == ("git", "fetch", "--deepen=200") for c in fake.calls), fake.calls


def test_workspace_arg_anchors_output_dir(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())
    workspace = tmp_path / "ws"

    assert module.main(["--repo-type", "backend", "--workspace", str(workspace)]) == 0
    assert (workspace / "tmp" / "repo-resolution.json").exists()


def test_artifacts_path_none_defaults_to_tmp(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert module.main(["--repo-type", "backend", "--artifacts-path", "None"]) == 0

    assert _resolution(tmp_path)["inputs"]["artifacts_path"] == "./tmp"


def test_artifacts_path_is_preserved_when_provided(
    tmp_path, monkeypatch, capsys
) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())
    artifacts = tmp_path / "e2e-artifacts"

    assert (
        module.main(["--repo-type", "backend", "--artifacts-path", str(artifacts)]) == 0
    )

    assert json.loads(capsys.readouterr().out)["inputs"]["artifacts_path"] == str(
        artifacts
    )


def test_no_repo_type_is_error(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())
    with pytest.raises(SystemExit):
        module.main([])


def test_git_times_out_returns_none(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)

    def _raise_timeout(*_args, **_kwargs):
        raise subprocess.TimeoutExpired(cmd=["git"], timeout=1)

    monkeypatch.setattr(module.subprocess, "run", _raise_timeout)
    assert module._git(["fetch", "--unshallow"], str(tmp_path)) is None


def test_checkout_uses_the_longer_timeout(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    seen: dict[tuple[str, ...], float | None] = {}

    def _record(cmd, cwd=None, timeout=None, **_kwargs):
        seen[tuple(cmd)] = timeout
        return subprocess.CompletedProcess(cmd, 0, "", "")

    monkeypatch.setattr(module.subprocess, "run", _record)
    assert module.main(["--repo-type", "backend", "--commit-sha", "abc123"]) == 0

    # Each call is also capped by the time left in the total budget.
    checkout = seen[("git", "checkout", "abc123", "--detach")]
    fetch = seen[("git", "fetch", "origin", "abc123")]
    assert fetch == module._FETCH_TIMEOUT_SECONDS
    assert fetch < checkout <= module._SLOW_GIT_TIMEOUT_SECONDS


def test_identity_is_written_before_fetches(tmp_path, monkeypatch) -> None:
    # A resolve that dies during the fetches must still leave an identified
    # record on disk, not an anonymous one.
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")

    def _die(_path):
        raise RuntimeError("simulated fetch kill")

    monkeypatch.setattr(module, "_unshallow_and_fetch", _die)

    with pytest.raises(RuntimeError):
        module.main(["--repo-type", "backend", "--commit-sha", "deadbeef"])

    res = _resolution(tmp_path)
    assert res["inputs"]["repo_type"] == "backend"
    assert res["inputs"]["commit_sha"] == "deadbeef"
    assert res["repo_to_bisect_path"] == os.path.realpath(str(tmp_path / "backend"))


def test_commit_sha_is_the_requested_input_even_when_checkout_fails(
    tmp_path, monkeypatch
) -> None:
    # inputs.commit_sha records the commit under investigation (an echo of the
    # input), not the repo's resulting HEAD, so a failed checkout does not change
    # it. Downstream reads it as the requested commit.
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit(checkout_ok=False))

    assert module.main(["--repo-type", "backend", "--commit-sha", "abc123"]) == 0

    assert _resolution(tmp_path)["inputs"]["commit_sha"] == "abc123"


def test_shallow_repo_bounds_the_commit_fetch(tmp_path, monkeypatch) -> None:
    # An unbounded fetch of an old commit on a shallow repo grafts its full
    # connecting history; --depth bounds it.
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    fake = _FakeGit(shallow=True)
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "backend", "--commit-sha", "abc123"]) == 0

    backend = os.path.realpath(str(tmp_path / "backend"))
    depth = f"--depth={module._FETCH_DEPTH}"
    assert (("git", "fetch", depth, "origin", "abc123"), backend) in fake.calls
    assert (("git", "fetch", "origin", "abc123"), backend) not in fake.calls


def test_full_repo_fetches_the_commit_unbounded(tmp_path, monkeypatch) -> None:
    # A non-shallow repo already has history; --depth would truncate it to shallow.
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    fake = _FakeGit(shallow=False)
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "backend", "--commit-sha", "abc123"]) == 0

    backend = os.path.realpath(str(tmp_path / "backend"))
    depth = f"--depth={module._FETCH_DEPTH}"
    assert (("git", "fetch", "origin", "abc123"), backend) in fake.calls
    assert (("git", "fetch", depth, "origin", "abc123"), backend) not in fake.calls


def test_git_never_waits_for_input(tmp_path, monkeypatch) -> None:
    # A credential or confirmation question must fail fast, not stall the run.
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    fake = _FakeGit()
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "backend", "--commit-sha", "abc123"]) == 0

    assert fake.kwargs
    for kwargs in fake.kwargs:
        assert kwargs["stdin"] == subprocess.DEVNULL
        assert kwargs["env"]["GIT_TERMINAL_PROMPT"] == "0"


def test_git_is_skipped_once_the_total_budget_is_spent(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    fake = _FakeGit()
    monkeypatch.setattr(module.subprocess, "run", fake)
    monkeypatch.setattr(module, "_deadline", module.time.monotonic() - 1)

    assert module._git(["fetch", "origin"], str(tmp_path)) is None
    assert fake.calls == []


def test_budget_seconds_zero_skips_every_git_call_but_still_resolves(
    tmp_path, monkeypatch, capsys
) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    fake = _FakeGit()
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "backend", "--budget-seconds", "0"]) == 0

    assert fake.calls == []
    assert json.loads(capsys.readouterr().out)["repo_to_bisect_path"].endswith(
        "backend"
    )


def test_a_call_is_capped_by_the_time_left(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    seen: list[float | None] = []

    def _record(cmd, cwd=None, timeout=None, **_kwargs):
        seen.append(timeout)
        return subprocess.CompletedProcess(cmd, 0, "", "")

    monkeypatch.setattr(module.subprocess, "run", _record)
    monkeypatch.setattr(module, "_deadline", module.time.monotonic() + 5)

    module._git(["fetch", "origin"], str(tmp_path), timeout=600)
    assert seen[0] is not None and seen[0] <= 5


def test_workspace_checkout_is_a_candidate_before_the_root_fallback(
    tmp_path, monkeypatch
) -> None:
    module = _load_module(tmp_path, monkeypatch)

    candidates = module._candidates("backend")

    assert "/workspace/backend" in candidates
    assert candidates.index("/workspace/backend") < candidates.index("/backend")


def test_workspace_arg_is_searched_before_cwd_relative_candidates(
    tmp_path, monkeypatch
) -> None:
    module = _load_module(tmp_path, monkeypatch)
    workspace = tmp_path / "ws"

    candidates = module._candidates("backend", str(workspace))

    assert candidates[0] == str(workspace / "analyze" / "backend")
    assert candidates[1] == str(workspace / "backend")
    assert candidates.index(str(workspace / "backend")) < candidates.index("backend")


def test_workspace_arg_finds_repos_when_cwd_does_not(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    workspace = tmp_path / "ws"
    _mk_repo(workspace, "backend")
    _mk_repo(workspace, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert module.main(["--repo-type", "backend", "--workspace", str(workspace)]) == 0

    res = json.loads((workspace / "tmp" / "repo-resolution.json").read_text())
    assert res["repo_to_bisect_path"] == os.path.realpath(str(workspace / "backend"))
    assert res["repo_test_code_path"] == os.path.realpath(str(workspace / "frontend"))


def test_commit_is_checked_out_before_the_infra_repos_are_fetched(
    tmp_path, monkeypatch
) -> None:
    # If the budget runs out, it must run out on the infra repos, not the commit.
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    _mk_repo(tmp_path, "crafting-terraform")
    fake = _FakeGit()
    monkeypatch.setattr(module.subprocess, "run", fake)

    assert module.main(["--repo-type", "backend", "--commit-sha", "abc123"]) == 0

    backend = os.path.realpath(str(tmp_path / "backend"))
    terraform = os.path.realpath(str(tmp_path / "crafting-terraform"))
    checkout = fake.calls.index((("git", "checkout", "abc123", "--detach"), backend))
    terraform_fetch = fake.calls.index((("git", "fetch", "origin"), terraform))
    assert checkout < terraform_fetch


def test_resolution_is_also_written_to_an_explicit_artifacts_path(
    tmp_path, monkeypatch
) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())
    artifacts = tmp_path / "run-artifacts"

    assert (
        module.main(["--repo-type", "backend", "--artifacts-path", str(artifacts)]) == 0
    )

    assert (artifacts / "repo-resolution.json").exists()


def test_artifacts_path_alone_leaves_no_tmp_dir_in_the_current_directory(
    tmp_path, monkeypatch
) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())
    artifacts = tmp_path / "run-artifacts"

    assert (
        module.main(["--repo-type", "backend", "--artifacts-path", str(artifacts)]) == 0
    )

    assert not (tmp_path / "tmp").exists()


def test_workspace_and_artifacts_path_both_get_the_file(tmp_path, monkeypatch) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())
    workspace = tmp_path / "ws"
    artifacts = tmp_path / "run-artifacts"

    assert (
        module.main(
            [
                "--repo-type",
                "backend",
                "--workspace",
                str(workspace),
                "--artifacts-path",
                str(artifacts),
            ]
        )
        == 0
    )

    assert (workspace / "tmp" / "repo-resolution.json").exists()
    assert (artifacts / "repo-resolution.json").exists()


def test_unwritable_output_is_a_warning_not_a_crash(
    tmp_path, monkeypatch, capsys
) -> None:
    module = _load_module(tmp_path, monkeypatch)
    _mk_repo(tmp_path, "backend")
    _mk_repo(tmp_path, "frontend")
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())
    blocker = tmp_path / "not-a-dir"
    blocker.write_text("a file where the artifacts directory should be")

    assert (
        module.main(["--repo-type", "backend", "--artifacts-path", str(blocker)]) == 0
    )

    captured = capsys.readouterr()
    assert "WARNING: could not write" in captured.err
    assert json.loads(captured.out)["inputs"]["repo_type"] == "backend"


def test_missing_required_repo_is_warned_about(tmp_path, monkeypatch, capsys) -> None:
    module = _load_module(tmp_path, monkeypatch, isolate_repo_search=True)
    monkeypatch.setattr(module.subprocess, "run", _FakeGit())

    assert module.main(["--repo-type", "backend"]) == 0

    assert "WARNING: bisect repo not found" in capsys.readouterr().err
