"""Assert the agent wrote a structurally valid promptfooconfig.yaml to the sandbox."""

from typing import Any


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context["providerResponse"]["metadata"]
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})

    # Find any .yaml file written to the sandbox
    yaml_files = {k: v for k, v in sandbox_files.items() if k.endswith(".yaml")}
    if not yaml_files:
        return {
            "pass": False,
            "score": 0.0,
            "reason": f"No .yaml file written to sandbox. Files: {list(sandbox_files)}",
        }

    # Check the content of the first yaml file found
    content = next(iter(yaml_files.values()))
    checks = {
        "providers:": "providers:" in content,
        "tests:": "tests:" in content,
        # Skill template prescribes `id: python:../provider.py` — not the module path.
        # This is the clearest signal that skill guidance (not just model knowledge) drove the output.
        "python: provider id": "python:" in content,
    }
    failures = [name for name, ok in checks.items() if not ok]
    passed = len(failures) == 0
    yaml_path = next(iter(yaml_files))
    return {
        "pass": passed,
        "score": (len(checks) - len(failures)) / len(checks),
        "reason": (
            f"Config at {yaml_path!r} has required fields"
            if passed
            else f"Config at {yaml_path!r} missing: {failures}"
        ),
    }
