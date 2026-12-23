from __future__ import annotations

import json
import shutil
import subprocess
import sys
import uuid
from pathlib import Path

ENGINE_DIR = Path(__file__).resolve().parents[2]
FIXTURE = ENGINE_DIR / "fixtures" / "findings" / "review-retries.json"
MERGE_FINDINGS = (
    ENGINE_DIR.parent / "pr-ops" / "reviews" / "scripts" / "merge_findings.py"
)


def test_merge_findings_keeps_the_engine_join_key(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    findings_dir.mkdir()
    shutil.copy(FIXTURE, findings_dir / FIXTURE.name)
    changed_lines = tmp_path / "changed_lines.json"
    changed_lines.write_text(json.dumps({"files": {"src/app.ts": [2]}}))
    surviving_out = tmp_path / "graded" / "surviving_findings.json"
    filtered_out = tmp_path / "graded" / "filtered_findings.json"

    result = subprocess.run(
        [
            sys.executable,
            str(MERGE_FINDINGS),
            "--findings-dir",
            str(findings_dir),
            "--diff-path",
            str(tmp_path / "pr.diff"),
            "--changed-lines-path",
            str(changed_lines),
            "--surviving-out",
            str(surviving_out),
            "--filtered-out",
            str(filtered_out),
        ],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 0, result.stderr
    assert json.loads(result.stdout) == {
        "surviving_count": 1,
        "filtered_count": 1,
        "skipped_skill_files": 0,
    }
    trace = json.loads(FIXTURE.read_text())["engine_trace"]
    [surviving] = json.loads(surviving_out.read_text())["findings"]
    [filtered] = json.loads(filtered_out.read_text())["findings"]
    assert surviving["engine_trace"] == trace
    assert filtered["engine_trace"] == trace
    assert surviving["skill_id"] == "review-retries"
    assert surviving["source_skill"] == "review-retries"
    assert surviving["rule_card"] == "review-retries:no-literal-retries"
    assert uuid.UUID(surviving["id"]).version == 4
