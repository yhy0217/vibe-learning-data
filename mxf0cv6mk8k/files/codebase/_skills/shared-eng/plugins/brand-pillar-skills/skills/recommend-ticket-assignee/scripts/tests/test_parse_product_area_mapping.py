from __future__ import annotations

import json
import sys
from pathlib import Path

import pytest

SCRIPT_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPT_DIR))

from parse_product_area_mapping import (  # noqa: E402
    build_report,
    parse_mapping_markdown,
)

FIXTURE = Path(__file__).parent / "fixtures" / "mapping_snippet.md"


def test_parse_mapping_markdown_reads_five_rows() -> None:
    rows = parse_mapping_markdown(FIXTURE.read_text())
    assert len(rows) == 5
    analytics = next(row for row in rows if row.product_area_enum == "BRAND_ANALYTICS")
    assert analytics.routable is True
    assert analytics.linear_team == "Catalog Growth"

    listing = next(
        row for row in rows if row.product_area_enum == "BRAND_LISTING_QUALITY"
    )
    assert listing.deprecated is True
    assert listing.routable is False

    missing = next(
        row for row in rows if row.product_area_enum == "BRAND_COMPONENTS_LIBRARY"
    )
    assert missing.team_match == "missing"
    assert missing.routable is False


def test_build_report_indexes_label_forms_and_marks_snippet_stale() -> None:
    report = build_report(FIXTURE.read_text())
    assert report["rowCount"] == 5
    assert report["routableCount"] == 2
    assert report["stale"] is True
    lookups = report["lookups"]
    assert lookups["BRAND_ANALYTICS"]["linear_team"] == "Catalog Growth"
    assert lookups["Brand Analytics"]["pod_enum"] == "FAIRE_POD_BRAND_CATALOG_GROWTH"
    assert lookups["Brand Analytics (Product Area)"]["routable"] is True
    assert lookups["brand analytics"]["product_area_enum"] == "BRAND_ANALYTICS"
    enums = {area["enum"] for area in report["validProductAreas"]}
    assert enums == {"BRAND_ANALYTICS", "CHECKOUT"}
    assert "BRAND_LISTING_QUALITY" not in enums


def test_missing_table_is_stale_with_empty_lookups() -> None:
    report = build_report("# No table here\n")
    assert report["rowCount"] == 0
    assert report["stale"] is True
    assert report["lookups"] == {}
    assert report["validProductAreas"] == []


def test_cli_writes_json(capsys: pytest.CaptureFixture[str]) -> None:
    from parse_product_area_mapping import main

    exit_code = main([str(FIXTURE)])
    assert exit_code == 0
    payload = json.loads(capsys.readouterr().out)
    assert payload["rowCount"] == 5
