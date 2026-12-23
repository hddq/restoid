#!/usr/bin/env python3
"""Generate XenForo/XDA BBCode release post from Restoid's changelog files.

Reads Highlights from fastlane/metadata/android/en-US/changelogs/<code*10+2>.txt
and Full Changelog from assets/full-changelogs/<tag>.md. Defaults to the current
version in app/build.gradle.kts, or accepts an explicit release tag (e.g. v1.3.0).
"""

from __future__ import annotations

import argparse
from pathlib import Path
import re
import subprocess
import sys

REPO_URL = "https://github.com/hddq/restoid"
GRADLE_REL_PATH = Path("app/build.gradle.kts")
FASTLANE_CHANGELOG_DIR = Path("fastlane/metadata/android/en-US/changelogs")
FULL_CHANGELOG_DIR = Path("assets/full-changelogs")

INLINE_TOKEN_RE = re.compile(
    r"`([^`]+)`|\[([^\]]+)\]\(([^)]+)\)"
)
BOLD_RE = re.compile(r"\*\*(.+?)\*\*")
ITALIC_RE = re.compile(r"(?<!\*)\*(?!\*)(.+?)(?<!\*)\*(?!\*)")
STRIKE_RE = re.compile(r"~~(.+?)~~")
HEADING_RE = re.compile(r"^(#{1,6})\s+(.*)$")
BULLET_RE = re.compile(r"^\s*[-*]\s+(.*)$")


def parse_gradle_version(text: str) -> tuple[str, int]:
    name_match = re.search(r'^\s*versionName\s*=\s*"([^"]+)"', text, re.MULTILINE)
    code_match = re.search(r"^\s*versionCode\s*=\s*(\d+)", text, re.MULTILINE)
    if not name_match or not code_match:
        raise ValueError("Could not parse versionName/versionCode from app/build.gradle.kts")
    return f"v{name_match.group(1)}", int(code_match.group(1))


def git_show(repo_root: Path, ref: str, rel_path: Path) -> str | None:
    result = subprocess.run(
        ["git", "-C", str(repo_root), "show", f"{ref}:{rel_path.as_posix()}"],
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        return None
    return result.stdout


def load_release_sources(repo_root: Path, requested_tag: str | None) -> tuple[str, str | None, str | None]:
    gradle_text = (repo_root / GRADLE_REL_PATH).read_text(encoding="utf-8")
    current_tag, current_code = parse_gradle_version(gradle_text)

    if requested_tag is None:
        tag = current_tag
        version_code: int | None = current_code
        use_git = False
    else:
        tag = requested_tag if requested_tag.startswith("v") else f"v{requested_tag}"
        use_git = tag != current_tag
        if use_git:
            tagged_gradle = git_show(repo_root, tag, GRADLE_REL_PATH)
            if tagged_gradle is None:
                raise ValueError(f"Git tag '{tag}' not found")
            _, version_code = parse_gradle_version(tagged_gradle)
        else:
            version_code = current_code

    highlights: str | None = None
    if version_code is not None:
        changelog_rel = FASTLANE_CHANGELOG_DIR / f"{version_code * 10 + 2}.txt"
        local_path = repo_root / changelog_rel
        if use_git:
            highlights = git_show(repo_root, tag, changelog_rel)
            if highlights is None and local_path.is_file():
                highlights = local_path.read_text(encoding="utf-8")
        elif local_path.is_file():
            highlights = local_path.read_text(encoding="utf-8")

    full_rel = FULL_CHANGELOG_DIR / f"{tag}.md"
    local_full = repo_root / full_rel
    if local_full.is_file():
        full_changelog: str | None = local_full.read_text(encoding="utf-8")
    elif use_git:
        full_changelog = git_show(repo_root, tag, full_rel)
    else:
        full_changelog = None

    return tag, highlights, full_changelog


def format_inline(text: str) -> str:
    placeholders: list[str] = []

    def stash(bbcode: str) -> str:
        idx = len(placeholders)
        placeholders.append(bbcode)
        return f"\x00{idx}\x00"

    def replace_token(match: re.Match[str]) -> str:
        if match.group(1) is not None:
            return stash(f"[ICODE]{match.group(1)}[/ICODE]")
        label = format_inline(match.group(2))
        url = match.group(3)
        return stash(f"[URL='{url}']{label}[/URL]")

    result = INLINE_TOKEN_RE.sub(replace_token, text)
    result = BOLD_RE.sub(r"[B]\1[/B]", result)
    result = ITALIC_RE.sub(r"[I]\1[/I]", result)
    result = STRIKE_RE.sub(r"[S]\1[/S]", result)

    for idx, value in enumerate(placeholders):
        result = result.replace(f"\x00{idx}\x00", value)
    return result


def markdown_to_bbcode(markdown: str) -> str:
    output: list[str] = []
    in_list = False
    after_heading = False

    def close_list() -> None:
        nonlocal in_list
        if in_list:
            output.append("[/LIST]")
            in_list = False

    for raw_line in markdown.strip().splitlines():
        line = raw_line.rstrip()
        if not line.strip():
            close_list()
            if output and output[-1] != "" and not after_heading:
                output.append("")
            continue

        heading_match = HEADING_RE.match(line)
        if heading_match:
            close_list()
            level = len(heading_match.group(1))
            title = format_inline(heading_match.group(2).strip())
            if level <= 2:
                output.append(f"[SIZE=4][B]{title}[/B][/SIZE]")
            else:
                output.append(f"[B]{title}[/B]")
            after_heading = True
            continue

        after_heading = False
        bullet_match = BULLET_RE.match(line)
        if bullet_match:
            if not in_list:
                output.append("[LIST]")
                in_list = True
            output.append(f"[*]{format_inline(bullet_match.group(1).strip())}")
            continue

        close_list()
        output.append(format_inline(line))

    close_list()
    return "\n".join(output)


def build_bbcode(tag: str, highlights: str | None, full_changelog: str | None) -> str:
    sections: list[str] = [f"[SIZE=5][B]{tag} released![/B][/SIZE]"]

    if highlights and highlights.strip():
        sections.append(f"[SIZE=4][B]Highlights[/B][/SIZE]\n{markdown_to_bbcode(highlights)}")

    if full_changelog and full_changelog.strip():
        sections.append(
            f'[SPOILER="Full Changelog"]\n{markdown_to_bbcode(full_changelog)}\n[/SPOILER]'
        )

    release_url = f"{REPO_URL}/releases/tag/{tag}"
    sections.append(f"[SIZE=5][B][URL='{release_url}']Download[/URL][/B][/SIZE]")
    return "\n\n".join(sections)


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Generate XDA BBCode changelog post for a Restoid release."
    )
    parser.add_argument(
        "tag",
        nargs="?",
        help="Release tag (e.g. v1.4.0 or 1.4.0). Defaults to versionName in app/build.gradle.kts.",
    )
    args = parser.parse_args()

    repo_root = Path(__file__).resolve().parent.parent
    try:
        tag, highlights, full_changelog = load_release_sources(repo_root, args.tag)
    except (OSError, ValueError) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1

    if not (highlights and highlights.strip()) and not (full_changelog and full_changelog.strip()):
        print(f"Error: No changelog files found for {tag}", file=sys.stderr)
        return 1

    print(build_bbcode(tag, highlights, full_changelog))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
