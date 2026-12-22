#!/usr/bin/env python3
"""Aggregate F-Droid download stats for a package from fdroid.gitlab.io/metrics.

Merges freshly fetched weekly logs into an existing stats JSON so that:
- Recent weeks are re-fetched on every run (picking up late mirror uploads).
- Older weeks (>52 weeks) are preserved after they roll off GitLab Pages.
"""

from __future__ import annotations

import argparse
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import sys
import urllib.error
import urllib.request

METRICS_BASE_URL = "https://fdroid.gitlab.io/metrics"
FDROIDDATA_META_URL = (
    "https://gitlab.com/fdroid/fdroiddata/-/raw/master/metadata/{package}.yml"
)
DEFAULT_SERVERS = [
    "http01.fdroid.net",
    "http02.fdroid.net",
    "http03.fdroid.net",
    "http04.fdroid.net",
    "originserver.f-droid.org",
    "fdroidorg6cooksyluodepej4erfctzk7rrjpjbbr6wx24jh3lqyfwyd.onion",
]
RECENT_WEEKS_TO_REFRESH = 8
USER_AGENT = "restoid-fdroid-stats/1.0"


def fetch_text(url: str, timeout: int = 30) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read().decode("utf-8")


def discover_servers() -> list[str]:
    """Return DEFAULT_SERVERS plus any newly added httpXX.fdroid.net fronters."""
    servers = list(DEFAULT_SERVERS)
    try:
        html = fetch_text(f"{METRICS_BASE_URL}/", timeout=15)
        for match in sorted(set(re.findall(r"http\d+\.fdroid\.net", html))):
            if match not in servers:
                servers.append(match)
    except Exception as exc:
        print(f"Warning: server discovery failed ({exc}); using defaults", file=sys.stderr)
    return servers


def fetch_version_map(package: str) -> dict[str, str]:
    """Map versionCode (str) -> versionName from fdroiddata metadata."""
    try:
        text = fetch_text(FDROIDDATA_META_URL.format(package=package), timeout=20)
        pairs = re.findall(r"versionName:\s*([^\s]+)\s+versionCode:\s*(\d+)", text)
        return {vc: vn for vn, vc in pairs}
    except Exception as exc:
        print(f"Warning: failed to fetch fdroiddata metadata ({exc})", file=sys.stderr)
        return {}


def fetch_server_index(server: str) -> list[str]:
    try:
        raw = json.loads(fetch_text(f"{METRICS_BASE_URL}/{server}/index.json", timeout=20))
    except urllib.error.HTTPError as exc:
        if exc.code == 404:
            return []
        raise
    return sorted(
        f[:-5] for f in raw if isinstance(f, str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}\.json", f)
    )


def fetch_week_hits(server: str, week: str, apk_regex: re.Pattern[str]) -> tuple[str, str, dict[str, int]]:
    data = json.loads(fetch_text(f"{METRICS_BASE_URL}/{server}/{week}.json", timeout=30))
    hits: dict[str, int] = {}
    for path, val in data.get("paths", {}).items():
        m = apk_regex.fullmatch(path)
        if not m:
            continue
        vc = m.group(1)
        count = val.get("hits", 0) if isinstance(val, dict) else int(val)
        if count > 0:
            hits[vc] = hits.get(vc, 0) + count
    return server, week, hits


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--package", default="io.github.hddq.restoid")
    parser.add_argument("--output", type=Path, default=Path("fdroid-downloads.json"))
    parser.add_argument(
        "--full",
        action="store_true",
        help="Re-fetch all available weeks instead of only the newest weeks.",
    )
    parser.add_argument("--workers", type=int, default=16)
    args = parser.parse_args()

    existing: dict = {}
    if args.output.exists():
        existing = json.loads(args.output.read_text(encoding="utf-8"))

    weeks: dict[str, dict[str, dict[str, int]]] = existing.get("weeks", {})
    full_fetch = args.full or not weeks

    servers = discover_servers()
    tasks: list[tuple[str, str]] = []
    for server in servers:
        dates = fetch_server_index(server)
        if not dates:
            continue
        selected = dates if full_fetch else dates[-RECENT_WEEKS_TO_REFRESH:]
        for week in selected:
            tasks.append((server, week))

    apk_regex = re.compile(rf"/repo/{re.escape(args.package)}_(\d+)\.apk")
    print(f"Fetching {len(tasks)} weekly files across {len(servers)} servers (full={full_fetch})...")

    failures = 0
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = [pool.submit(fetch_week_hits, s, w, apk_regex) for s, w in tasks]
        for fut in as_completed(futures):
            try:
                server, week, hits = fut.result()
            except Exception as exc:
                failures += 1
                print(f"Warning: fetch failed: {exc}", file=sys.stderr)
                continue
            if hits:
                weeks.setdefault(week, {})[server] = dict(sorted(hits.items(), key=lambda kv: int(kv[0])))
            elif week in weeks and server in weeks[week]:
                del weeks[week][server]
                if not weeks[week]:
                    del weeks[week]

    if tasks and failures == len(tasks):
        print("Error: all fetches failed", file=sys.stderr)
        return 1

    vc_totals: dict[str, int] = defaultdict(int)
    for server_map in weeks.values():
        for vc_map in server_map.values():
            for vc, count in vc_map.items():
                vc_totals[vc] += count

    version_map = fetch_version_map(args.package)
    release_totals: dict[str, int] = {}
    for vc, count in sorted(vc_totals.items(), key=lambda kv: int(kv[0])):
        release = version_map.get(vc, f"versionCode:{vc}")
        release_totals[release] = release_totals.get(release, 0) + count

    sorted_weeks = {
        week: dict(sorted(server_map.items()))
        for week, server_map in sorted(weeks.items())
    }
    sorted_vc_totals = dict(sorted(vc_totals.items(), key=lambda kv: int(kv[0])))
    total_downloads = sum(vc_totals.values())

    unchanged = (
        existing.get("package_id") == args.package
        and existing.get("total_downloads") == total_downloads
        and existing.get("releases") == release_totals
        and existing.get("version_codes") == sorted_vc_totals
        and existing.get("weeks") == sorted_weeks
    )
    updated_at = (
        existing["updated_at"]
        if unchanged and "updated_at" in existing
        else datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    )
    output = {
        "package_id": args.package,
        "updated_at": updated_at,
        "total_downloads": total_downloads,
        "releases": release_totals,
        "version_codes": sorted_vc_totals,
        "weeks": sorted_weeks,
    }

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {args.output}: total_downloads={output['total_downloads']} across {len(sorted_weeks)} weeks")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
