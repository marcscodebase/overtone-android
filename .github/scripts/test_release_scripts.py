#!/usr/bin/env python3
"""Unit tests for Overtone Android release SemVer calculation and Gradle/Fastlane bumping."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from bump_version import (
    FDROID_CHANGELOG_MAX_CHARS,
    bump_all,
    format_fastlane_changelog,
    read_gradle_version,
)
from compute_next_version import compute_next_version

SAMPLE_BUILD_GRADLE_KTS = """\
android {
    namespace = "com.musicplayer"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.saier.overtone"
        minSdk = 31
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}
"""


class ComputeNextVersionTests(unittest.TestCase):
    def test_first_release_with_no_existing_tags(self) -> None:
        self.assertEqual(compute_next_version([], "release", "PATCH").tag, "v0.0.1")
        self.assertEqual(compute_next_version([], "release", "MINOR").tag, "v0.1.0")
        self.assertEqual(compute_next_version([], "release", "MAJOR").tag, "v1.0.0")
        self.assertEqual(compute_next_version([], "pre-release", "PATCH").tag, "v0.0.1-beta.1")
        self.assertEqual(compute_next_version([], "pre-release", "MINOR").tag, "v0.1.0-beta.1")
        self.assertEqual(compute_next_version([], "pre-release", "MAJOR").tag, "v1.0.0-beta.1")

    def test_bumps_from_stable_tag(self) -> None:
        tags = ["v0.1.0", "v0.2.0"]
        self.assertEqual(compute_next_version(tags, "release", "PATCH").tag, "v0.2.1")
        self.assertEqual(compute_next_version(tags, "release", "MINOR").tag, "v0.3.0")
        self.assertEqual(compute_next_version(tags, "release", "MAJOR").tag, "v1.0.0")
        self.assertEqual(compute_next_version(tags, "pre-release", "PATCH").tag, "v0.2.1-beta.1")
        self.assertEqual(compute_next_version(tags, "pre-release", "MINOR").tag, "v0.3.0-beta.1")
        self.assertEqual(compute_next_version(tags, "pre-release", "MAJOR").tag, "v1.0.0-beta.1")

    def test_increments_existing_beta_series_and_promotes_to_stable(self) -> None:
        tags = ["v0.2.0", "v0.3.0-beta.1", "v0.3.0-beta.2"]
        # Pre-release with PATCH or MINOR continues the active 0.3.0 beta series
        self.assertEqual(compute_next_version(tags, "pre-release", "PATCH").tag, "v0.3.0-beta.3")
        self.assertEqual(compute_next_version(tags, "pre-release", "MINOR").tag, "v0.3.0-beta.3")
        self.assertEqual(compute_next_version(tags, "release", "MINOR").tag, "v0.3.0")
        # Hotfix while 0.3.0 betas are in flight still bumps cleanly from 0.2.0
        self.assertEqual(compute_next_version(tags, "release", "PATCH").tag, "v0.2.1")
        self.assertEqual(compute_next_version(tags, "pre-release", "MAJOR").tag, "v1.0.0-beta.1")

    def test_pre_first_stable_never_downgrades_active_beta_series(self) -> None:
        tags = ["v0.1.0-beta.1"]
        self.assertEqual(compute_next_version(tags, "pre-release", "PATCH").tag, "v0.1.0-beta.2")
        self.assertEqual(compute_next_version(tags, "pre-release", "MINOR").tag, "v0.1.0-beta.2")
        self.assertEqual(compute_next_version(tags, "pre-release", "MAJOR").tag, "v1.0.0-beta.1")
        self.assertEqual(compute_next_version(tags, "release", "PATCH").tag, "v0.1.0")
        self.assertEqual(compute_next_version(tags, "release", "MINOR").tag, "v0.1.0")
        self.assertEqual(compute_next_version(tags, "release", "MAJOR").tag, "v1.0.0")

    def test_handles_double_digit_beta_numbers(self) -> None:
        tags = ["v0.2.0", "v0.3.0-beta.2", "v0.3.0-beta.10"]
        self.assertEqual(compute_next_version(tags, "pre-release", "MINOR").tag, "v0.3.0-beta.11")

    def test_ignores_non_semver_tags(self) -> None:
        tags = ["latest", "backup-2026", "v0.2.0"]
        self.assertEqual(compute_next_version(tags, "release", "PATCH").tag, "v0.2.1")


class BumpVersionTests(unittest.TestCase):
    def _make_repo(self) -> tempfile.TemporaryDirectory:
        tmp = tempfile.TemporaryDirectory()
        root = Path(tmp.name)
        (root / "app").mkdir(parents=True)
        (root / "app/build.gradle.kts").write_text(SAMPLE_BUILD_GRADLE_KTS, encoding="utf-8")
        return tmp

    def test_prerelease_bumps_gradle_without_creating_fastlane_changelog(self) -> None:
        with self._make_repo() as tmp_dir:
            root = Path(tmp_dir)
            result = bump_all(root, "0.3.0-beta.1", is_prerelease=True)

            self.assertEqual(result["version_code"], 3)
            self.assertEqual(result["version_name"], "0.3.0-beta.1")
            self.assertEqual(result["fastlane_changelog"], "")

            code, name = read_gradle_version((root / "app/build.gradle.kts").read_text(encoding="utf-8"))
            self.assertEqual(code, 3)
            self.assertEqual(name, "0.3.0-beta.1")
            self.assertFalse(
                (root / "fastlane/metadata/android/en-US/changelogs/3.txt").exists()
            )

    def test_stable_release_bumps_gradle_and_generates_fastlane_changelog(self) -> None:
        with self._make_repo() as tmp_dir:
            root = Path(tmp_dir)
            commits = [
                "chore(release): bump version to v0.3.0-beta.1",
                "feat(sync): improve Jellyfin sync reliability and caching (#10)",
                "fix(player): keep playback position on bit-perfect toggle (#8)",
                "chore(ci): rename workflows",
            ]
            result = bump_all(
                root,
                "0.3.0",
                is_prerelease=False,
                min_version_code=4,
                commit_subjects=commits,
            )

            self.assertEqual(result["version_code"], 5)
            self.assertEqual(result["version_name"], "0.3.0")
            self.assertEqual(
                result["fastlane_changelog"],
                "fastlane/metadata/android/en-US/changelogs/5.txt",
            )

            changelog = (root / "fastlane/metadata/android/en-US/changelogs/5.txt").read_text(
                encoding="utf-8"
            )
            self.assertLessEqual(len(changelog), FDROID_CHANGELOG_MAX_CHARS)
            self.assertIn("sync: Improve Jellyfin sync reliability and caching", changelog)
            self.assertIn("player: Keep playback position on bit-perfect toggle", changelog)
            self.assertNotIn("bump version", changelog)
            self.assertNotIn("(#10)", changelog)

    def test_preserves_existing_handwritten_fastlane_changelog(self) -> None:
        with self._make_repo() as tmp_dir:
            root = Path(tmp_dir)
            cl_dir = root / "fastlane/metadata/android/en-US/changelogs"
            cl_dir.mkdir(parents=True)
            custom = "- Hand-written release notes for v0.3.0\n"
            (cl_dir / "3.txt").write_text(custom, encoding="utf-8")

            result = bump_all(root, "0.3.0", is_prerelease=False, commit_subjects=[])
            self.assertEqual(result["version_code"], 3)
            self.assertEqual((cl_dir / "3.txt").read_text(encoding="utf-8"), custom)

    def test_rejects_existing_fastlane_changelog_over_500_chars(self) -> None:
        with self._make_repo() as tmp_dir:
            root = Path(tmp_dir)
            cl_dir = root / "fastlane/metadata/android/en-US/changelogs"
            cl_dir.mkdir(parents=True)
            (cl_dir / "3.txt").write_text("x" * 501, encoding="utf-8")

            with self.assertRaises(RuntimeError):
                bump_all(root, "0.3.0", is_prerelease=False, commit_subjects=[])

    def test_fastlane_changelog_respects_500_char_limit_with_many_commits(self) -> None:
        commits = [
            f"feat(module{i}): add a relatively long feature description number {i} for testing"
            for i in range(20)
        ]
        rendered = format_fastlane_changelog(commits, "0.3.0")
        self.assertLessEqual(len(rendered), FDROID_CHANGELOG_MAX_CHARS)
        self.assertTrue(rendered.startswith("- module0:"))

    def test_fastlane_changelog_fallback_when_no_user_commits(self) -> None:
        rendered = format_fastlane_changelog(
            ["chore(ci): update workflow", "chore(release): bump version to v0.3.0-beta.1"],
            "0.3.0",
        )
        self.assertEqual(rendered, "Overtone 0.3.0 release.\n")


if __name__ == "__main__":
    unittest.main()
