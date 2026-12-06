#!/usr/bin/env python3
"""Compute the next Semantic Version tag for manual release/pre-release workflows.

Rules (1:1 with overtone-darwin and overtone-gnome):
- Scans existing git tags matching vMAJOR.MINOR.PATCH[-prerelease].
- Finds the highest stable SemVer tag (or 0.0.0 if none exist yet), plus the
  highest active pre-release tag strictly greater than that stable base.
- Applies the requested SemVer bump (MAJOR, MINOR, PATCH) to the stable base:
    MAJOR -> (M+1, 0, 0)
    MINOR -> (M, m+1, 0)
    PATCH -> (M, m, p+1)
- For release_type == "pre-release":
    never moves backwards below an active pre-release series:
    target = max(bumped_core, active_prerelease_core).
    Finds the highest existing v<target>-<pre_id>.<N> tag and returns
    v<target>-<pre_id>.<N+1> (starting at 1 if none exist).
- For release_type == "release":
    before any stable release exists, never moves backwards below an active
    pre-release series (promoting e.g. v0.1.0-beta.1 -> v0.1.0 on PATCH/MINOR,
    or escalating to v1.0.0 on MAJOR). Once a stable release exists, bumps from
    latest_stable so stable PATCH hotfixes (e.g. v0.1.1 while v0.2.0-beta.1 is
    in flight) remain possible.
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
from dataclasses import dataclass

SEMVER_TAG_RE = re.compile(
    r"^v(?P<major>0|[1-9][0-9]*)\.(?P<minor>0|[1-9][0-9]*)\.(?P<patch>0|[1-9][0-9]*)"
    r"(?:-(?P<pre>[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?$"
)


@dataclass(frozen=True)
class SemVer:
    major: int
    minor: int
    patch: int
    prerelease: str | None = None

    @property
    def is_prerelease(self) -> bool:
        return self.prerelease is not None

    @property
    def version_string(self) -> str:
        base = f"{self.major}.{self.minor}.{self.patch}"
        return f"{base}-{self.prerelease}" if self.prerelease else base

    @property
    def tag(self) -> str:
        return f"v{self.version_string}"

    def sort_key(self) -> tuple:
        """SemVer 2.0.0 precedence sort key (stable > prerelease for same core)."""
        if self.prerelease is None:
            return (self.major, self.minor, self.patch, 1, ())
        parts = []
        for ident in self.prerelease.split("."):
            if ident.isdigit():
                parts.append((0, int(ident), ""))
            else:
                parts.append((1, 0, ident))
        return (self.major, self.minor, self.patch, 0, tuple(parts))


def parse_semver_tag(tag: str) -> SemVer | None:
    match = SEMVER_TAG_RE.match(tag.strip())
    if not match:
        return None
    return SemVer(
        major=int(match.group("major")),
        minor=int(match.group("minor")),
        patch=int(match.group("patch")),
        prerelease=match.group("pre"),
    )


def parse_semver_version(version: str) -> SemVer | None:
    raw = version.strip()
    return parse_semver_tag(raw if raw.startswith("v") else f"v{raw}")


def compute_next_version(
    existing_tags: list[str],
    release_type: str,
    bump: str,
    prerelease_id: str = "beta",
) -> SemVer:
    normalized_type = release_type.strip().lower()
    if normalized_type in ("release", "stable"):
        is_prerelease = False
    elif normalized_type in ("pre-release", "prerelease"):
        is_prerelease = True
    else:
        raise ValueError(
            f"Unsupported release_type '{release_type}'. Expected 'release' or 'pre-release'."
        )

    normalized_bump = bump.strip().upper()
    if normalized_bump not in ("MAJOR", "MINOR", "PATCH"):
        raise ValueError(f"Unsupported bump '{bump}'. Expected 'MAJOR', 'MINOR', or 'PATCH'.")

    if not re.fullmatch(r"[0-9A-Za-z-]+", prerelease_id):
        raise ValueError(f"Invalid prerelease identifier '{prerelease_id}'.")

    parsed = [v for t in existing_tags if (v := parse_semver_tag(t)) is not None]
    existing_tag_set = {v.tag for v in parsed}

    stable_versions = [v for v in parsed if not v.is_prerelease]
    latest_stable = (
        max(stable_versions, key=lambda v: v.sort_key()) if stable_versions else SemVer(0, 0, 0)
    )

    active_prereleases = [
        v for v in parsed if v.is_prerelease and v.sort_key() > latest_stable.sort_key()
    ]
    latest_active_prerelease = (
        max(active_prereleases, key=lambda v: v.sort_key()) if active_prereleases else None
    )

    if normalized_bump == "MAJOR":
        bumped_core = (latest_stable.major + 1, 0, 0)
    elif normalized_bump == "MINOR":
        bumped_core = (latest_stable.major, latest_stable.minor + 1, 0)
    else:
        bumped_core = (latest_stable.major, latest_stable.minor, latest_stable.patch + 1)

    if latest_active_prerelease is not None and (is_prerelease or not stable_versions):
        active_core = (
            latest_active_prerelease.major,
            latest_active_prerelease.minor,
            latest_active_prerelease.patch,
        )
        target = max(bumped_core, active_core)
    else:
        target = bumped_core

    if not is_prerelease:
        candidate = SemVer(*target)
    else:
        pre_re = re.compile(rf"^{re.escape(prerelease_id)}\.([1-9][0-9]*)$")
        max_n = 0
        for v in parsed:
            if (v.major, v.minor, v.patch) == target and v.prerelease:
                m = pre_re.match(v.prerelease)
                if m:
                    max_n = max(max_n, int(m.group(1)))
        candidate = SemVer(*target, prerelease=f"{prerelease_id}.{max_n + 1}")

    if candidate.tag in existing_tag_set:
        raise RuntimeError(f"Computed tag '{candidate.tag}' already exists.")

    return candidate


def list_git_tags() -> list[str]:
    result = subprocess.run(
        ["git", "tag", "--list"],
        check=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
    )
    return [line.strip() for line in result.stdout.splitlines() if line.strip()]


def main() -> int:
    parser = argparse.ArgumentParser(description="Compute next SemVer release tag from git tags.")
    parser.add_argument("release_type", help="'release' or 'pre-release'")
    parser.add_argument("bump", help="'MAJOR', 'MINOR', or 'PATCH'")
    parser.add_argument(
        "--prerelease-id", default="beta", help="Pre-release identifier (default: beta)"
    )
    parser.add_argument("--json", action="store_true", help="Emit JSON output")
    args = parser.parse_args()

    tags = list_git_tags()
    next_ver = compute_next_version(tags, args.release_type, args.bump, args.prerelease_id)

    if args.json:
        print(
            json.dumps(
                {
                    "tag": next_ver.tag,
                    "version": next_ver.version_string,
                    "prerelease": next_ver.is_prerelease,
                }
            )
        )
    else:
        print(next_ver.tag)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
