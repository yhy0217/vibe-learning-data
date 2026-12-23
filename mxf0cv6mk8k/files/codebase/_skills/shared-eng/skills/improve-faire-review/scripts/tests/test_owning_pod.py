import http.client
import sys
import tempfile
import unittest
import urllib.error
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import owning_pod  # noqa: E402

PAYLOAD = {
    "AI_TOOLS": {"podName": "Compass", "slackChannel": "pod-compass"},
    "ORPHAN": {"podName": None, "slackChannel": None},
}


class OwningPodTests(unittest.TestCase):
    def _skill(self, frontmatter: str) -> Path:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        path = Path(tmp.name) / "SKILL.md"
        path.write_text(f"---\n{frontmatter}\n---\nbody\n")
        return path

    def test_pod_for_area_names_the_pod_or_none(self) -> None:
        self.assertEqual(
            owning_pod.pod_for_area(PAYLOAD, "AI_TOOLS"),
            owning_pod.OwningPod("AI_TOOLS", "Compass", "pod-compass"),
        )
        self.assertIsNone(owning_pod.pod_for_area(PAYLOAD, "ORPHAN"))
        self.assertIsNone(owning_pod.pod_for_area(PAYLOAD, "MISSING"))
        self.assertIsNone(owning_pod.pod_for_area([], "AI_TOOLS"))

    def test_owning_pod_reads_the_skills_product_area(self) -> None:
        skill = self._skill("name: s\nmetadata:\n  product_area: AI_TOOLS")
        with patch("owning_pod.fetch_ownership", return_value=PAYLOAD):
            self.assertEqual(owning_pod.owning_pod(skill).name, "Compass")

    def test_owning_pod_is_none_without_a_product_area(self) -> None:
        skill = self._skill("name: s")
        with patch("owning_pod.fetch_ownership") as fetch:
            self.assertIsNone(owning_pod.owning_pod(skill))
        fetch.assert_not_called()

    def test_owning_pod_fails_open_when_pr_bot_is_unreachable(self) -> None:
        skill = self._skill("name: s\nmetadata:\n  product_area: AI_TOOLS")
        with (
            patch(
                "owning_pod.fetch_ownership",
                side_effect=urllib.error.URLError("down"),
            ),
            patch("sys.stderr"),
        ):
            self.assertIsNone(owning_pod.owning_pod(skill))

    def test_owning_pod_fails_open_when_the_response_is_cut_short(self) -> None:
        skill = self._skill("name: s\nmetadata:\n  product_area: AI_TOOLS")
        with (
            patch(
                "owning_pod.fetch_ownership",
                side_effect=http.client.IncompleteRead(b"{"),
            ),
            patch("sys.stderr"),
        ):
            self.assertIsNone(owning_pod.owning_pod(skill))

    def test_manager_email_reads_the_pods_entry(self) -> None:
        proto = (
            'FAIRE_POD_COMPASS = 201 [\n    (pillar) = X,\n    (managerEmail) = "m@faire.com"\n  ];\n'
            "FAIRE_POD_OTHER = 202 [\n    (pillar) = X\n  ];\n"
        )
        self.assertEqual(
            owning_pod.manager_email(proto, "FAIRE_POD_COMPASS"), "m@faire.com"
        )
        self.assertIsNone(owning_pod.manager_email(proto, "FAIRE_POD_OTHER"))
        self.assertIsNone(owning_pod.manager_email(proto, "FAIRE_POD_MISSING"))

    def test_github_login_matches_the_exact_email(self) -> None:
        reply = {
            "result": '{"success": true, "results": [{"matches": ['
            '{"person": {"email": "other@faire.com", "github_username": "other"}},'
            '{"person": {"email": "M@faire.com", "github_username": "mgr-gh"}}]}]}'
        }
        with patch("owning_pod._pr_bot", return_value=reply):
            self.assertEqual(owning_pod.github_login("m@faire.com"), "mgr-gh")
        with patch("owning_pod._pr_bot", return_value={"results": [{"matches": []}]}):
            self.assertIsNone(owning_pod.github_login("m@faire.com"))

    def test_owning_pod_adds_the_managers_login(self) -> None:
        skill = self._skill("name: s\nmetadata:\n  product_area: AI_TOOLS")
        payload = {"AI_TOOLS": {**PAYLOAD["AI_TOOLS"], "podEnum": "FAIRE_POD_COMPASS"}}
        with (
            patch("owning_pod.fetch_ownership", return_value=payload),
            patch(
                "owning_pod.fetch_pod_proto",
                return_value='FAIRE_POD_COMPASS = 1 [(managerEmail) = "m@faire.com"];',
            ),
            patch("owning_pod.github_login", return_value="mgr-gh") as login,
        ):
            pod = owning_pod.owning_pod(skill)
        login.assert_called_once_with("m@faire.com")
        self.assertEqual(
            (pod.pod_enum, pod.manager_login), ("FAIRE_POD_COMPASS", "mgr-gh")
        )

    def test_manager_lookup_fails_open(self) -> None:
        with (
            patch("owning_pod.fetch_pod_proto", side_effect=OSError("no backend")),
            patch("sys.stderr"),
        ):
            self.assertIsNone(owning_pod.pod_manager_login("FAIRE_POD_COMPASS"))


if __name__ == "__main__":
    unittest.main()
