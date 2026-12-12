#!/usr/bin/env python3
"""Bump Android versionCode/versionName in app/build.gradle.kts and manage F-Droid Fastlane changelogs.

- Increments `versionCode` strictly above both the current `app/build.gradle.kts` value and
  any existing SemVer release/pre-release tag (so APKs across branches never collide).
- Updates `versionName` to the computed SemVer string (without leading 'v').
- For stable releases (`--prerelease false`), ensures a valid F-Droid Fastlane changelog
  exists at `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` within the
  500-character F-Droid limit (preserving a hand-written file if already present, otherwise
  auto-generating a concise bulleted summary from Conventional Commits since the previous
  stable release).
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
from pathlib import Path

from compute_next_version import parse_semver_tag

VERSION_CODE_RE = re.compile(r"^(\s*versionCode\s*=\s*)([0-9]+)(\s*)$", re.MULTILINE)
VERSION_NAME_RE = re.compile(r'^(\s*versionName\s*=\s*")([^"]+)("\s*)$', re.MULTILINE)
CONVENTIONAL_RE = re.compile(
    r"^(?P<type>[a-z]+)(?:\((?P<scope>[^)]+)\))?(?P<breaking>!)?:\s*(?P<desc>.+)$"
)
AUTOMATED_RELEASE_COMMIT_RE = re.compile(r"^chore\(release\):\s*bump version to v", re.IGNORECASE)

FDROID_CHANGELOG_MAX_CHARS = 500
FASTLANE_CHANGELOGS_REL = Path("fastlane/metadata/android/en-US/changelogs")


def read_gradle_version(gradle_text: str) -> tuple[int, str]:
    code_match = VERSION_CODE_RE.search(gradle_text)
    name_match = VERSION_NAME_RE.search(gradle_text)
    if not code_match or not name_match:
        raise RuntimeError("Could not locate versionCode and versionName in app/build.gradle.kts")
    return int(code_match.group(2)), name_match.group(2)


def bump_gradle_version(
    gradle_path: Path,
    version_name: str,
    min_version_code: int = 0,
) -> tuple[int, str]:
    text = gradle_path.read_text(encoding="utf-8")
    current_code, _ = read_gradle_version(text)
    next_code = max(current_code, min_version_code) + 1

    updated, code_count = VERSION_CODE_RE.subn(rf"\g<1>{next_code}\g<3>", text, count=1)
    if code_count != 1:
        raise RuntimeError(f"Failed to update versionCode in {gradle_path}")

    updated, name_count = VERSION_NAME_RE.subn(rf"\g<1>{version_name}\g<3>", updated, count=1)
    if name_count != 1:
        raise RuntimeError(f"Failed to update versionName in {gradle_path}")

    gradle_path.write_text(updated, encoding="utf-8")

    verify_code, verify_name = read_gradle_version(gradle_path.read_text(encoding="utf-8"))
    if verify_code != next_code or verify_name != version_name:
        raise RuntimeError(
            f"Verification failed for {gradle_path}: got versionCode={verify_code}, versionName={verify_name}"
        )
    return verify_code, verify_name


def _run_git(repo_root: Path, *args: str) -> str:
    result = subprocess.run(
        ["git", "-C", str(repo_root), *args],
        check=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
    )
    return result.stdout.strip()


def find_highest_tag_version_code(repo_root: Path) -> int:
    """Inspect the latest stable and latest pre-release SemVer tags for their versionCode."""
    try:
        tags_raw = _run_git(repo_root, "tag", "--list")
    except subprocess.CalledProcessError:
        return 0

    parsed = [v for line in tags_raw.splitlines() if (v := parse_semver_tag(line)) is not None]
    if not parsed:
        return 0

    candidates = []
    stable = [v for v in parsed if not v.is_prerelease]
    if stable:
        candidates.append(max(stable, key=lambda v: v.sort_key()))
    prereleases = [v for v in parsed if v.is_prerelease]
    if prereleases:
        candidates.append(max(prereleases, key=lambda v: v.sort_key()))

    highest = 0
    for semver in candidates:
        try:
            content = _run_git(repo_root, "show", f"{semver.tag}:app/build.gradle.kts")
            code, _ = read_gradle_version(content)
            highest = max(highest, code)
        except (subprocess.CalledProcessError, RuntimeError):
            continue
    return highest


def find_previous_stable_tag(repo_root: Path, ref: str = "HEAD") -> str | None:
    try:
        tags_raw = _run_git(repo_root, "tag", "--merged", ref)
    except subprocess.CalledProcessError:
        return None

    stable_tags = []
    for line in tags_raw.splitlines():
        parsed = parse_semver_tag(line)
        if parsed is not None and not parsed.is_prerelease:
            stable_tags.append(parsed)
    if not stable_tags:
        return None
    return max(stable_tags, key=lambda v: v.sort_key()).tag


def collect_commit_subjects_since_stable(repo_root: Path) -> list[str]:
    prev_stable = find_previous_stable_tag(repo_root, "HEAD")
    rev_range = f"{prev_stable}..HEAD" if prev_stable else "HEAD"
    try:
        raw = _run_git(repo_root, "log", rev_range, "--no-merges", "--pretty=format:%s")
    except subprocess.CalledProcessError:
        return []
    return [line.strip() for line in raw.splitlines() if line.strip()]


def format_fastlane_changelog(
    commit_subjects: list[str],
    version_name: str,
    max_chars: int = FDROID_CHANGELOG_MAX_CHARS,
) -> str:
    """Format a concise F-Droid Fastlane changelog strictly within `max_chars`."""
    priority_entries: list[str] = []
    secondary_entries: list[str] = []

    for raw in commit_subjects:
        subject = raw.strip()
        if not subject or AUTOMATED_RELEASE_COMMIT_RE.match(subject):
            continue
        match = CONVENTIONAL_RE.match(subject)
        if match:
            ctype = match.group("type").lower()
            scope = match.group("scope")
            breaking = bool(match.group("breaking"))
            desc = match.group("desc").strip()
            # Drop trailing PR number like "(#10)" to keep F-Droid notes clean and compact.
            desc = re.sub(r"\s*\(#\d+\)$", "", desc).strip()
            if not desc:
                continue
            desc = desc[0].upper() + desc[1:] if len(desc) > 1 else desc.upper()
            bullet = f"- {scope}: {desc}" if scope else f"- {desc}"
            if breaking or ctype in ("feat", "fix", "perf"):
                priority_entries.append(bullet)
            elif ctype in ("refactor", "docs"):
                secondary_entries.append(bullet)
        else:
            cleaned = re.sub(r"\s*\(#\d+\)$", "", subject).strip()
            if cleaned:
                secondary_entries.append(f"- {cleaned}")

    entries = priority_entries or secondary_entries
    if not entries:
        fallback = f"Overtone {version_name} release.\n"
        return fallback[:max_chars]

    selected: list[str] = []
    # Reserve 1 char for trailing newline.
    budget = max_chars - 1
    current_len = 0
    for entry in entries:
        addition = len(entry) if not selected else len(entry) + 1
        if current_len + addition <= budget:
            selected.append(entry)
            current_len += addition
        elif not selected:
            # Even the first entry is longer than the budget; truncate cleanly with ellipsis.
            selected.append(entry[: max(1, budget - 3)].rstrip() + "...")
            break
        else:
            break

    result = "\n".join(selected) + "\n"
    if len(result) > max_chars:
        result = result[: max_chars - 1].rstrip() + "\n"
    return result


def ensure_fastlane_changelog(
    repo_root: Path,
    version_code: int,
    version_name: str,
    commit_subjects: list[str] | None = None,
) -> Path:
    changelog_dir = repo_root / FASTLANE_CHANGELOGS_REL
    changelog_dir.mkdir(parents=True, exist_ok=True)
    changelog_path = changelog_dir / f"{version_code}.txt"

    if changelog_path.is_file():
        existing = changelog_path.read_text(encoding="utf-8")
        if not existing.strip():
            raise RuntimeError(f"Existing F-Droid changelog {changelog_path} is empty.")
        if len(existing) > FDROID_CHANGELOG_MAX_CHARS:
            raise RuntimeError(
                f"{changelog_path} exceeds F-Droid {FDROID_CHANGELOG_MAX_CHARS}-character limit ({len(existing)} chars)."
            )
        return changelog_path

    subjects = (
        commit_subjects
        if commit_subjects is not None
        else collect_commit_subjects_since_stable(repo_root)
    )
    content = format_fastlane_changelog(subjects, version_name)
    if len(content) > FDROID_CHANGELOG_MAX_CHARS:
        raise RuntimeError(
            f"Generated F-Droid changelog exceeds {FDROID_CHANGELOG_MAX_CHARS} characters ({len(content)})."
        )
    changelog_path.write_text(content, encoding="utf-8")
    return changelog_path


def set_gradle_version(
    gradle_path: Path,
    version_code: int,
    version_name: str,
) -> tuple[int, str]:
    text = gradle_path.read_text(encoding="utf-8")
    updated, code_count = VERSION_CODE_RE.subn(rf"\g<1>{version_code}\g<3>", text, count=1)
    if code_count != 1:
        raise RuntimeError(f"Failed to update versionCode in {gradle_path}")
    updated, name_count = VERSION_NAME_RE.subn(rf"\g<1>{version_name}\g<3>", updated, count=1)
    if name_count != 1:
        raise RuntimeError(f"Failed to update versionName in {gradle_path}")
    gradle_path.write_text(updated, encoding="utf-8")
    verify_code, verify_name = read_gradle_version(gradle_path.read_text(encoding="utf-8"))
    if verify_code != version_code or verify_name != version_name:
        raise RuntimeError(
            f"Verification failed for {gradle_path}: got versionCode={verify_code}, versionName={verify_name}"
        )
    return verify_code, verify_name


def bump_all(
    repo_root: Path,
    version_name: str,
    is_prerelease: bool,
    min_version_code: int = 0,
    commit_subjects: list[str] | None = None,
) -> dict[str, object]:
    gradle_path = repo_root / "app/build.gradle.kts"
    version_code, verified_name = bump_gradle_version(
        gradle_path, version_name, min_version_code=min_version_code
    )

    wear_gradle_path = repo_root / "wear/build.gradle.kts"
    if wear_gradle_path.is_file():
        set_gradle_version(
            wear_gradle_path,
            version_code=20000 + version_code,
            version_name=verified_name,
        )

    fastlane_changelog_rel = ""
    if not is_prerelease:
        changelog_path = ensure_fastlane_changelog(
            repo_root,
            version_code=version_code,
            version_name=verified_name,
            commit_subjects=commit_subjects,
        )
        fastlane_changelog_rel = changelog_path.relative_to(repo_root).as_posix()

    return {
        "version_code": version_code,
        "version_name": verified_name,
        "fastlane_changelog": fastlane_changelog_rel,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Bump Overtone Android version files.")
    parser.add_argument("--repo-root", default=".", help="Repository root directory")
    parser.add_argument("--version", required=True, help="SemVer string without leading 'v'")
    parser.add_argument("--prerelease", required=True, choices=["true", "false"])
    parser.add_argument("--json", action="store_true", help="Emit JSON metadata")
    args = parser.parse_args()

    repo_root = Path(args.repo_root).resolve()
    highest_tag_code = find_highest_tag_version_code(repo_root)
    result = bump_all(
        repo_root=repo_root,
        version_name=args.version.strip(),
        is_prerelease=(args.prerelease == "true"),
        min_version_code=highest_tag_code,
    )

    if args.json:
        print(json.dumps(result))
    else:
        print(
            f"versionCode={result['version_code']} versionName={result['version_name']}"
            + (
                f" changelog={result['fastlane_changelog']}"
                if result["fastlane_changelog"]
                else ""
            )
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
