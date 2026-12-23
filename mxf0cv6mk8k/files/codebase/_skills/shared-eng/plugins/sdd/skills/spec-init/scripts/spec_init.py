#!/usr/bin/env python3

"""Create a new spec directory with date prefix and initial state."""

import argparse
import datetime
import json
import re
import subprocess  # nosec B404
import sys
from pathlib import Path

LOCAL_GITIGNORE_PATTERNS = {
    ".local/",
    "**/.local/",
    ".specs/**/.local/",
}


def generate_name(desc: str) -> str:
    """Convert description to kebab-case, truncated to 50 chars."""
    name = desc.lower()
    name = re.sub(r"[^a-z0-9]", "-", name)
    name = re.sub(r"-+", "-", name)
    name = name.strip("-")
    return name[:50]


def to_title_case(name: str) -> str:
    """Convert kebab-case to Title Case."""
    return " ".join(word.capitalize() for word in name.split("-"))


def get_git_email() -> str:
    result = subprocess.run(  # nosec B603 B607
        ["git", "config", "user.email"],
        capture_output=True,
        text=True,
    )
    return result.stdout.strip() if result.returncode == 0 else ""


def _gitignore_entries(gitignore: Path) -> set[str]:
    """Return normalized .gitignore entries without comments."""
    if not gitignore.exists():
        return set()

    return {
        line.strip()
        for line in gitignore.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.lstrip().startswith("#")
    }


def ensure_gitignore_pattern(
    gitignore: Path,
    pattern: str,
    comment: str,
    equivalent_patterns: set[str] | None = None,
) -> None:
    """Add a gitignore pattern unless an equivalent entry already exists."""
    patterns_to_check = equivalent_patterns or {pattern}
    if _gitignore_entries(gitignore).intersection(patterns_to_check):
        return

    if gitignore.exists():
        content = gitignore.read_text(encoding="utf-8")
        gitignore.write_text(
            content + f"\n# {comment}\n{pattern}\n",
            encoding="utf-8",
        )
        return

    gitignore.write_text(f"# {comment}\n{pattern}\n", encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser(description="Initialize a new SDD spec directory")
    parser.add_argument("--name", default="", help="Short kebab-case name")
    parser.add_argument("--description", required=True, help="Full description")
    parser.add_argument("--owner", default="", help="Owner email")
    parser.add_argument(
        "--type",
        default="product_feature",
        choices=["product_feature", "technical_initiative", "quick_change"],
        help="Spec type",
    )
    parser.add_argument(
        "--json", dest="json_output", action="store_true", help="Output JSON"
    )
    args = parser.parse_args()

    name = args.name or generate_name(args.description)
    owner = args.owner or get_git_email()

    date_prefix = datetime.date.today().strftime("%Y%m%d")
    spec_name = f"{date_prefix}-{name}"

    specs_root = Path(".specs")
    specs_root.mkdir(parents=True, exist_ok=True)

    gitignore = Path(".gitignore")
    ensure_gitignore_pattern(
        gitignore,
        ".specs/**/.local/",
        "SDD local exploration files (machine-specific, not committed)",
        equivalent_patterns=LOCAL_GITIGNORE_PATTERNS,
    )

    spec_dir = specs_root / spec_name

    if spec_dir.exists():
        print(f"Error: Spec directory already exists: {spec_dir}", file=sys.stderr)
        if args.json_output:
            print(
                json.dumps(
                    {"error": "Spec directory already exists", "path": str(spec_dir)}
                )
            )
        sys.exit(1)

    spec_dir.mkdir(parents=True)

    human_name = to_title_case(name)

    spec_data = {
        "version": "1.0",
        "id": spec_name,
        "type": args.type,
        "spec": {
            "name": human_name,
            "description": args.description,
            "jira_key": None,
            "jira_epic_url": None,
            "slack_channel": None,
        },
    }

    spec_file = spec_dir / "spec.json"
    spec_file.write_text(json.dumps(spec_data, indent=2) + "\n")

    if args.json_output:
        print(
            json.dumps(
                {
                    "success": True,
                    "spec_dir": str(spec_dir),
                    "spec_name": spec_name,
                    "spec_file": str(spec_file),
                }
            )
        )
    else:
        print("✓ Spec directory created")
        print("")
        print("Spec Details:")
        print(f"  Directory: {spec_dir}")
        print(f"  Name: {name}")
        print(f"  Date: {date_prefix}")
        print(f"  Owner: {owner}")
        print("")
        print("Created:")
        print(f"  {spec_file}")
        print("")
        print("Next step: Run /spec-draft prd to create PRD")


if __name__ == "__main__":
    main()
