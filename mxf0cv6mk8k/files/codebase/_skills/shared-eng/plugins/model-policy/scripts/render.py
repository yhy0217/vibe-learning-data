#!/usr/bin/env python3
"""Render the model-policy skill from model-recommendations.json.

Usage:
  python3 scripts/render.py          # write generated files
  python3 scripts/render.py --check  # exit 1 if generated files are stale
"""

import json
import re
import sys
from pathlib import Path

PLUGIN_ROOT = Path(__file__).resolve().parent.parent
SOURCE_FILE = "model-recommendations.json"
OUTPUTS = {
    "templates/model-policy-skill.md.tmpl": "skills/model-policy/SKILL.md",
}
PLACEHOLDER = re.compile(r"\{\{\s*([\w.-]+)\s*\}\}")


def lookup(policy, dotted):
    value = policy
    for key in dotted.split("."):
        if isinstance(value, list):
            match = next(
                (
                    item
                    for item in value
                    if isinstance(item, dict) and item.get("id") == key
                ),
                None,
            )
            if match is None:
                raise KeyError(
                    f"{SOURCE_FILE} has no item with id={key!r} for {{{{{dotted}}}}}"
                )
            value = match
        elif isinstance(value, dict) and key in value:
            value = value[key]
        else:
            raise KeyError(f"{SOURCE_FILE} has no value for {{{{{dotted}}}}}")
    return str(value)


def render(template, policy):
    return PLACEHOLDER.sub(lambda match: lookup(policy, match.group(1)), template)


def main(argv):
    check = "--check" in argv
    policy = json.loads((PLUGIN_ROOT / SOURCE_FILE).read_text())
    stale = []
    for template_path, output_path in OUTPUTS.items():
        rendered = render((PLUGIN_ROOT / template_path).read_text(), policy)
        output = PLUGIN_ROOT / output_path
        if check:
            if not output.exists() or output.read_text() != rendered:
                stale.append(output_path)
            continue
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(rendered)
        print(f"wrote {output_path}")
    if stale:
        print(
            "Stale generated files (run scripts/render.py): " + ", ".join(stale),
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
