#!/usr/bin/env python3
"""Parse the Linear Product Area → Pod → Linear Team markdown table.

Reads mapping-document markdown (file or stdin) and prints JSON with:

- ``rowCount`` / ``routableCount``
- ``stale`` when the table looks too small to be the live catalog
- ``lookups`` keyed by enum, label, ``<Label> (Product Area)``, and
  case-insensitive variants
- ``validProductAreas`` — the closed vocabulary for inference (routable rows)

Do not invent rows. If the table is missing or empty, emit ``stale: true`` and
an empty lookup map so the caller can stop rather than guess.
"""

from __future__ import annotations

import argparse
import json
import sys
from dataclasses import asdict, dataclass
from pathlib import Path

TABLE_HEADER = "Product Area Enum"
MIN_EXPECTED_ROWS = 100


@dataclass(frozen=True)
class ProductAreaMapping:
    product_area_enum: str
    product_area_label: str
    pod_enum: str
    linear_team: str
    team_match: str
    slack_channel: str
    pillar: str
    deprecated: bool
    exclude_linear: bool

    @property
    def routable(self) -> bool:
        return (
            not self.exclude_linear
            and not self.deprecated
            and self.team_match.lower() == "matched"
        )

    def as_lookup_value(self) -> dict[str, object]:
        payload = asdict(self)
        payload["routable"] = self.routable
        return payload


def _parse_bool(raw: str) -> bool:
    return raw.strip().lower() == "true"


def _split_row(line: str) -> list[str]:
    stripped = line.strip()
    if stripped.startswith("|"):
        stripped = stripped[1:]
    if stripped.endswith("|"):
        stripped = stripped[:-1]
    return [cell.strip() for cell in stripped.split("|")]


def parse_mapping_markdown(markdown: str) -> list[ProductAreaMapping]:
    """Extract mapping rows from the Product Area → Pod → Linear Team table."""
    rows: list[ProductAreaMapping] = []
    in_table = False
    for line in markdown.splitlines():
        if not in_table:
            if line.startswith("|") and TABLE_HEADER in line:
                in_table = True
            continue
        if not line.startswith("|"):
            break
        cells = _split_row(line)
        if len(cells) < 9:
            continue
        if cells[0] in {TABLE_HEADER, "--"} or set(cells[0]) <= {"-"}:
            continue
        rows.append(
            ProductAreaMapping(
                product_area_enum=cells[0],
                product_area_label=cells[1],
                pod_enum=cells[2],
                linear_team=cells[3],
                team_match=cells[4],
                slack_channel=cells[5],
                pillar=cells[6],
                deprecated=_parse_bool(cells[7]),
                exclude_linear=_parse_bool(cells[8]),
            )
        )
    return rows


def build_lookups(rows: list[ProductAreaMapping]) -> dict[str, dict[str, object]]:
    """Index every row by enum, label, Linear label form, and case-folded keys."""
    lookups: dict[str, dict[str, object]] = {}
    for row in rows:
        value = row.as_lookup_value()
        linear_label = f"{row.product_area_label} (Product Area)"
        keys = [
            row.product_area_enum,
            row.product_area_label,
            linear_label,
        ]
        for key in keys:
            lookups[key] = value
            folded = key.casefold()
            lookups.setdefault(folded, value)
    return lookups


def build_report(markdown: str) -> dict[str, object]:
    rows = parse_mapping_markdown(markdown)
    routable = [row for row in rows if row.routable]
    stale = len(rows) < MIN_EXPECTED_ROWS
    return {
        "rowCount": len(rows),
        "routableCount": len(routable),
        "stale": stale,
        "staleReason": (
            f"Only {len(rows)} table rows (expected at least {MIN_EXPECTED_ROWS}). "
            "Do not invent mappings."
            if stale
            else None
        ),
        "lookups": build_lookups(rows),
        "validProductAreas": [
            {
                "enum": row.product_area_enum,
                "label": row.product_area_label,
                "podEnum": row.pod_enum,
                "linearTeam": row.linear_team,
                "pillar": row.pillar,
            }
            for row in routable
        ],
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Parse Product Area mapping markdown into lookup JSON."
    )
    parser.add_argument(
        "path",
        nargs="?",
        help="Markdown file to parse. Reads stdin when omitted.",
    )
    args = parser.parse_args(argv)
    if args.path:
        markdown = Path(args.path).read_text()
    else:
        markdown = sys.stdin.read()
    json.dump(build_report(markdown), sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
