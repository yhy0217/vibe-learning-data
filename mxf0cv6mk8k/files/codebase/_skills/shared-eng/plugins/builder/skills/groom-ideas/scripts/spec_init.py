#!/usr/bin/env python3
"""Generate spec-meta JSON for a new Amplified project (Linear is SoT; no .specs/ dir)."""

import argparse
import datetime
import json
import re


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


def build_spec_meta(
    *,
    name: str,
    description: str,
    tier: int,
    edd_required: bool,
    learning_xp: bool,
) -> dict:
    """Return spec-meta document body as a dict."""
    date_prefix = datetime.date.today().strftime("%Y%m%d")
    spec_id = f"{date_prefix}-{name}"
    human_name = to_title_case(name)
    return {
        "version": "2.0",
        "id": spec_id,
        "tier": tier,
        "edd_required": edd_required,
        "learning_xp": learning_xp,
        "spec": {
            "name": human_name,
            "description": description,
            "slack_channel": None,
        },
        "linear": {
            "team": None,
            "project": None,
            "checkpoints": {},
            "tasks": {},
        },
    }


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Generate spec-meta JSON for a new Amplified Linear project"
    )
    parser.add_argument("--name", default="", help="Short kebab-case name")
    parser.add_argument("--description", required=True, help="Full description")
    parser.add_argument(
        "--owner",
        default="",
        help="Owner email, resolved from Linear by the caller (informational)",
    )
    parser.add_argument(
        "--tier",
        type=int,
        default=1,
        choices=[1, 2, 3],
        help="Amplified complexity tier",
    )
    parser.add_argument(
        "--edd",
        dest="edd_required",
        action="store_true",
        help="Require an engineering design doc",
    )
    parser.add_argument(
        "--learning-xp",
        dest="learning_xp",
        action="store_true",
        help="Learning XP fast track",
    )
    parser.add_argument(
        "--json", dest="json_output", action="store_true", help="Output JSON only"
    )
    args = parser.parse_args()

    name = args.name or generate_name(args.description)
    owner = args.owner
    spec_data = build_spec_meta(
        name=name,
        description=args.description,
        tier=args.tier,
        edd_required=args.edd_required,
        learning_xp=args.learning_xp,
    )

    if args.json_output:
        print(
            json.dumps(
                {
                    "success": True,
                    "spec_id": spec_data["id"],
                    "spec_meta": spec_data,
                    "owner": owner,
                }
            )
        )
        return

    print("✓ spec-meta generated")
    print(f"  id: {spec_data['id']}")
    print(f"  name: {spec_data['spec']['name']}")
    print(f"  tier: {args.tier}")
    print(f"  owner: {owner}")
    print("")
    print(
        "Save as Linear project document titled `spec-meta` after creating the project."
    )


if __name__ == "__main__":
    main()
