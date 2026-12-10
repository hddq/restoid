#!/usr/bin/env python3
"""Calculate an evidence-based Material UI review score from JSON input."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

WEIGHTS = {
    "material_foundations": 20,
    "visual_hierarchy": 15,
    "expressive_intent": 15,
    "interaction_states": 10,
    "adaptive_layout": 10,
    "accessibility_localization": 10,
    "platform_correctness": 10,
    "verification": 10,
}
STATUS_FACTOR = {"pass": 1.0, "partial": 0.5, "fail": 0.0}


class ReviewInputError(ValueError):
    """Raised when the evidence document is incomplete or invalid."""


def calculate_score(document: dict[str, Any]) -> dict[str, Any]:
    checks = document.get("checks")
    if not isinstance(checks, dict):
        raise ReviewInputError("'checks' must be a JSON object.")

    missing = sorted(set(WEIGHTS) - set(checks))
    unknown = sorted(set(checks) - set(WEIGHTS))
    if missing:
        raise ReviewInputError(f"Missing review categories: {', '.join(missing)}")
    if unknown:
        raise ReviewInputError(f"Unknown review categories: {', '.join(unknown)}")

    earned = 0.0
    applicable = 0
    breakdown: dict[str, dict[str, Any]] = {}

    for category, weight in WEIGHTS.items():
        item = checks[category]
        if not isinstance(item, dict):
            raise ReviewInputError(f"'{category}' must be an object.")
        status = item.get("status")
        evidence = item.get("evidence")
        if status not in {"pass", "partial", "fail", "na"}:
            raise ReviewInputError(
                f"'{category}.status' must be pass, partial, fail, or na."
            )
        if not isinstance(evidence, str) or not evidence.strip():
            raise ReviewInputError(f"'{category}.evidence' must explain the finding.")

        points: float | None
        if status == "na":
            points = None
        else:
            applicable += weight
            points = weight * STATUS_FACTOR[status]
            earned += points

        breakdown[category] = {
            "status": status,
            "weight": weight,
            "points_earned": points,
            "evidence": evidence.strip(),
        }

    if applicable == 0:
        raise ReviewInputError("No applicable categories were scored; a score cannot be calculated.")

    score = round((earned / applicable) * 100, 1)
    if score >= 90:
        interpretation = "Strong evidence of release readiness; review blockers and risks."
    elif score >= 75:
        interpretation = "Good foundation; address remaining high-impact gaps."
    elif score >= 60:
        interpretation = "Significant issues remain."
    else:
        interpretation = "Not ready for release without substantial work."

    return {
        "project": document.get("project", "Unnamed project"),
        "reviewed_at": document.get("reviewed_at"),
        "platform": document.get("platform"),
        "library_version": document.get("library_version"),
        "score": score,
        "earned_weighted_points": round(earned, 2),
        "applicable_weight": applicable,
        "excluded_weight": 100 - applicable,
        "breakdown": breakdown,
        "interpretation": interpretation,
        "disclaimer": (
            "This score summarizes supplied evidence. It does not inspect the app, "
            "screenshots, source code, accessibility tree, or runtime behavior."
        ),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("evidence", type=Path, help="Path to a design-review evidence JSON file")
    args = parser.parse_args()

    try:
        document = json.loads(args.evidence.read_text(encoding="utf-8"))
        if not isinstance(document, dict):
            raise ReviewInputError("The evidence file must contain a JSON object.")
        result = calculate_score(document)
    except OSError as error:
        print(f"Error reading evidence: {error}", file=sys.stderr)
        return 2
    except json.JSONDecodeError as error:
        print(f"Invalid JSON: {error}", file=sys.stderr)
        return 2
    except ReviewInputError as error:
        print(f"Invalid review evidence: {error}", file=sys.stderr)
        return 2

    print(json.dumps(result, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
