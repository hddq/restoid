#!/usr/bin/env python3
"""Read-only, dependency-free reconnaissance for common UI project types.

This is an indexing helper for an AI agent, not a complete parser or build-system
resolver. It never executes project code, installs packages, or reads .env files.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any

IGNORED_DIRS = {
    ".git", ".hg", ".svn", ".dart_tool", ".idea", ".gradle", ".next",
    ".nuxt", ".output", ".venv", "venv", "node_modules", "vendor",
    "build", "dist", "coverage", "Pods", "DerivedData", "__pycache__",
    ".terraform", "target",
}
SOURCE_SUFFIXES = {
    ".kt", ".kts", ".java", ".dart", ".swift", ".tsx", ".ts", ".jsx",
    ".js", ".css", ".scss", ".html", ".vue", ".svelte",
}
MAX_FILES = 6000
MAX_FILE_BYTES = 1_000_000
MAX_SIGNALS_PER_KIND = 30


def _read_text(path: Path) -> str:
    try:
        if path.stat().st_size > MAX_FILE_BYTES:
            return ""
        return path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return ""


def _walk_project(root: Path) -> tuple[list[Path], bool]:
    files: list[Path] = []
    truncated = False

    def walk(directory: Path) -> None:
        nonlocal truncated
        if truncated:
            return
        try:
            entries = sorted(directory.iterdir(), key=lambda item: item.name.lower())
        except OSError:
            return
        for entry in entries:
            if entry.is_dir():
                if entry.name not in IGNORED_DIRS and not entry.is_symlink():
                    walk(entry)
            elif entry.is_file():
                if entry.name == ".env" or entry.name.startswith(".env."):
                    continue
                files.append(entry)
                if len(files) >= MAX_FILES:
                    truncated = True
                    return

    walk(root)
    return files, truncated


def analyze_project(root: Path) -> dict[str, Any]:
    root = root.expanduser().resolve()
    if not root.exists() or not root.is_dir():
        raise ValueError(f"Project directory does not exist or is not a directory: {root}")

    files, truncated = _walk_project(root)
    relative = {path: path.relative_to(root).as_posix() for path in files}
    by_name: dict[str, list[Path]] = {}
    for path in files:
        by_name.setdefault(path.name, []).append(path)

    manifests: list[str] = []
    platforms: set[str] = set()
    frameworks: set[str] = set()
    dependencies: dict[str, str] = {}
    scripts: dict[str, str] = {}
    warnings: list[str] = []
    instruction_files: list[str] = []

    for name in ("AGENTS.md", "CONTRIBUTING.md", "README.md"):
        instruction_files.extend(relative[path] for path in by_name.get(name, []))

    for path in by_name.get("pubspec.yaml", []):
        manifests.append(relative[path])
        platforms.add("mobile")
        frameworks.add("Flutter")
        text = _read_text(path)
        for match in re.finditer(r"(?m)^\s{2}([A-Za-z0-9_]+):\s*([^#\s]+)", text):
            package, version = match.groups()
            if package not in {"sdk", "flutter"}:
                dependencies.setdefault(package, version.strip("'\""))
        if "flutter:" in text:
            frameworks.add("Dart")

    gradle_paths = [
        path for path in files
        if path.name in {"build.gradle", "build.gradle.kts", "libs.versions.toml"}
    ]
    for path in gradle_paths:
        text = _read_text(path)
        if "android" in text.lower() or "compose" in text.lower() or path.name == "libs.versions.toml":
            manifests.append(relative[path])
        if "androidx.compose" in text or "org.jetbrains.compose" in text:
            platforms.add("Android")
            frameworks.add("Jetpack Compose")
        patterns = (
            r"androidx\.compose\.material3:material3:([0-9A-Za-z.+-]+)",
            r"material3\s*=\s*[\"']([0-9A-Za-z.+-]+)[\"']",
            r"material3\s*=\s*\{\s*version\s*=\s*[\"']([0-9A-Za-z.+-]+)",
        )
        for pattern in patterns:
            match = re.search(pattern, text)
            if match:
                dependencies.setdefault("androidx.compose.material3:material3", match.group(1))

    for path in by_name.get("package.json", []):
        manifests.append(relative[path])
        try:
            package_data = json.loads(_read_text(path))
        except json.JSONDecodeError:
            warnings.append(f"Could not parse {relative[path]} as JSON.")
            continue
        if not isinstance(package_data, dict):
            continue
        deps = {}
        for group in ("dependencies", "devDependencies", "peerDependencies"):
            value = package_data.get(group, {})
            if isinstance(value, dict):
                deps.update(value)
        for package, version in deps.items():
            if isinstance(version, str):
                dependencies.setdefault(package, version)
        pkg_names = set(deps)
        if "react-native" in pkg_names:
            platforms.update({"Android", "iOS"})
            frameworks.add("React Native")
        elif "react" in pkg_names or "react-dom" in pkg_names:
            platforms.add("Web")
            frameworks.add("React")
        if "next" in pkg_names:
            frameworks.add("Next.js")
        if "vite" in pkg_names:
            frameworks.add("Vite")
        package_scripts = package_data.get("scripts", {})
        if isinstance(package_scripts, dict):
            for key, value in package_scripts.items():
                if isinstance(value, str):
                    scripts.setdefault(str(key), value)

    for path in files:
        if path.name == "Package.swift":
            manifests.append(relative[path])
            platforms.add("iOS/macOS")
            frameworks.add("Swift Package")
        elif path.name == "Podfile":
            manifests.append(relative[path])
            platforms.add("iOS")

    theme_signals: dict[str, list[str]] = {
        "compose": [], "flutter": [], "web_tokens": [], "swiftui": []
    }
    source_files = [path for path in files if path.suffix.lower() in SOURCE_SUFFIXES]
    for path in source_files:
        content = _read_text(path)
        rel = relative[path]
        suffix = path.suffix.lower()
        checks = (
            ("compose", suffix in {".kt", ".kts"} and
             ("MaterialTheme" in content or "androidx.compose.material3" in content)),
            ("flutter", suffix == ".dart" and
             any(signal in content for signal in ("ThemeData(", "ColorScheme.", "useMaterial3"))),
            ("web_tokens", suffix in {".css", ".scss", ".tsx", ".ts", ".jsx", ".js", ".html"}
             and any(signal in content for signal in ("--md-sys-", "--md-", "createTheme(", "ThemeProvider"))),
            ("swiftui", suffix == ".swift" and
             any(signal in content for signal in ("import SwiftUI", "ColorScheme", ".tint("))),
        )
        for key, matched in checks:
            if matched and len(theme_signals[key]) < MAX_SIGNALS_PER_KIND:
                theme_signals[key].append(rel)

    if any(path.name == "pubspec.yaml" for path in files):
        platforms.update({"Android", "iOS"})
    if any(path.name in {"settings.gradle", "settings.gradle.kts"} for path in files):
        platforms.add("Android")

    if truncated:
        warnings.append(f"Scan reached the {MAX_FILES}-file limit; results may be incomplete.")
    if not manifests:
        warnings.append("No common project manifest was detected; inspect the repository manually.")
    if not any(theme_signals.values()):
        warnings.append("No common UI theme setup signal was detected in scanned source files.")

    return {
        "project_root": str(root),
        "platforms": sorted(platforms),
        "frameworks": sorted(frameworks),
        "manifests": sorted(set(manifests)),
        "dependencies": dict(sorted(dependencies.items())),
        "theme_signals": theme_signals,
        "project_instructions": sorted(set(instruction_files)),
        "scripts": dict(sorted(scripts.items())),
        "files_inspected": len(files),
        "warnings": warnings,
        "limits": {
            "max_files": MAX_FILES,
            "max_file_bytes": MAX_FILE_BYTES,
            "generated_and_vendor_directories_skipped": sorted(IGNORED_DIRS),
            "environment_files_skipped": True,
        },
    }


def render_text(result: dict[str, Any]) -> str:
    lines = [
        f"Project: {result['project_root']}",
        f"Platforms: {', '.join(result['platforms']) or 'Unknown'}",
        f"Frameworks: {', '.join(result['frameworks']) or 'Unknown'}",
        f"Files inspected: {result['files_inspected']}",
        "",
        "Manifests:",
    ]
    lines.extend(f"  - {item}" for item in result["manifests"] or ["None detected"])
    lines.extend(["", "Dependencies:"])
    if result["dependencies"]:
        lines.extend(f"  - {name}: {version}" for name, version in result["dependencies"].items())
    else:
        lines.append("  - None detected")
    lines.extend(["", "Theme signals:"])
    for kind, paths in result["theme_signals"].items():
        lines.append(f"  {kind}: {', '.join(paths) if paths else 'None detected'}")
    lines.extend(["", "Project instructions:"])
    lines.extend(f"  - {item}" for item in result["project_instructions"] or ["None detected"])
    lines.extend(["", "Available package scripts:"])
    if result["scripts"]:
        lines.extend(f"  - {name}: {command}" for name, command in result["scripts"].items())
    else:
        lines.append("  - None detected")
    lines.extend(["", "Warnings:"])
    lines.extend(f"  - {item}" for item in result["warnings"] or ["None"])
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("project", type=Path, help="Path to the project to inspect")
    parser.add_argument("--format", choices=("json", "text"), default="json",
                        help="Output format (default: json)")
    args = parser.parse_args()
    try:
        result = analyze_project(args.project)
    except ValueError as error:
        print(f"Error: {error}", file=sys.stderr)
        return 2
    print(json.dumps(result, indent=2, ensure_ascii=False) if args.format == "json"
          else render_text(result))
    return 0


if __name__ == "__main__":
    sys.exit(main())
