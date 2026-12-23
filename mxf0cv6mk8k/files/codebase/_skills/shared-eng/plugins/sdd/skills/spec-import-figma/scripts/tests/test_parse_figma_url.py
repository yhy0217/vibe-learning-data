"""Tests for parse_figma_url.parse_figma_url()"""

import pytest
from parse_figma_url import parse_figma_url


class TestValidUrls:
    def test_design_url_with_node_id(self):
        url = "https://www.figma.com/design/hdcvpXRiAEVbVZPmEx7em8/?node-id=2002-6"
        result = parse_figma_url(url)
        assert result["file_key"] == "hdcvpXRiAEVbVZPmEx7em8"
        assert result["node_id"] == "2002:6"
        assert result["valid"] is True

    def test_design_url_without_node_id(self):
        url = "https://www.figma.com/design/ABC123/"
        result = parse_figma_url(url)
        assert result["file_key"] == "ABC123"
        assert result["node_id"] == ""
        assert result["valid"] is True

    def test_design_url_with_mode_dev(self):
        url = "https://www.figma.com/design/ABC123/?m=dev"
        result = parse_figma_url(url)
        assert result["file_key"] == "ABC123"
        assert result["mode"] == "dev"

    def test_design_url_with_mode_design(self):
        url = "https://www.figma.com/design/ABC123/?m=design"
        result = parse_figma_url(url)
        assert result["mode"] == "design"

    def test_design_url_with_mode_prototype(self):
        url = "https://www.figma.com/design/ABC123/?m=prototype"
        result = parse_figma_url(url)
        assert result["mode"] == "prototype"

    def test_file_path_works(self):
        url = "https://www.figma.com/file/XYZ789/some-file-name"
        result = parse_figma_url(url)
        assert result["file_key"] == "XYZ789"
        assert result["valid"] is True

    def test_file_path_with_node_id(self):
        url = "https://www.figma.com/file/XYZ789/?node-id=100-200"
        result = parse_figma_url(url)
        assert result["file_key"] == "XYZ789"
        assert result["node_id"] == "100:200"

    def test_mode_with_ampersand_separator(self):
        url = "https://www.figma.com/design/ABC123/?node-id=1-2&m=dev"
        result = parse_figma_url(url)
        assert result["mode"] == "dev"

    def test_no_mode_returns_empty_string(self):
        url = "https://www.figma.com/design/ABC123/"
        result = parse_figma_url(url)
        assert result["mode"] == ""

    def test_node_id_hyphen_converted_to_colon(self):
        url = "https://www.figma.com/design/ABC123/?node-id=9999-1"
        result = parse_figma_url(url)
        assert result["node_id"] == "9999:1"


class TestInvalidUrls:
    def test_invalid_url_raises_value_error(self):
        with pytest.raises(ValueError):
            parse_figma_url("https://www.example.com/not-figma")

    def test_empty_string_raises_value_error(self):
        with pytest.raises(ValueError):
            parse_figma_url("")

    def test_missing_file_key_segment_raises_value_error(self):
        with pytest.raises(ValueError):
            parse_figma_url("https://www.figma.com/proto/something")

    def test_random_string_raises_value_error(self):
        with pytest.raises(ValueError):
            parse_figma_url("not-a-url-at-all")
