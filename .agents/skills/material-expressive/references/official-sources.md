# Official sources and version verification

Use official documentation as the source of truth for design behavior, API availability, accessibility requirements, and platform implementation. This index is not a substitute for checking current release notes.

**Last reviewed:** 2026-12-02  
**Version snapshot:** Jetpack Compose Material 3 stable 1.5.0; 1.6.0-alpha01 is pre-release. See [the API/version matrix](api-version-matrix.md).

## Material Design

- [Material Design 3](https://m3.material.io/) — foundations, components, and design guidance.
- [Material 3 Expressive](https://m3.material.io/) — start from the official Material site and follow the current Expressive guidance.
- [Build next-level UX with Material 3 Expressive](https://io.google/2025/explore/technical-session-24/) — Google I/O 2025 technical session.
- [Google Research: Usability Hasn't Peaked](https://research.google/pubs/usability-hasnt-peaked-exploring-how-expressive-design-overcomes-the-usability-plateau/) — research context. Treat findings as study results, not guaranteed outcomes for every product.

## Android and Jetpack Compose

- [Compose Material 3 guide](https://developer.android.com/develop/ui/compose/designsystems/material3) — integration and theming.
- [Compose Material 3 release notes](https://developer.android.com/jetpack/androidx/releases/compose-material3) — versions, changes, and API status.
- [Compose Material 3 API reference](https://developer.android.com/reference/kotlin/androidx/compose/material3/package-summary) — exact symbols and signatures.
- [Wear Compose Material 3](https://developer.android.com/jetpack/androidx/releases/wear-compose) — dedicated Wear library release notes.
- [Adaptive apps: get started](https://developer.android.com/develop/adaptive-apps/guides/get-started-with-adaptive-apps) — window and large-screen adaptation.
- [Android accessibility](https://developer.android.com/guide/topics/ui/accessibility/apps) — semantics, touch targets, and accessibility.

## Flutter

- [Flutter Material components](https://docs.flutter.dev/ui/design/material) — Flutter's Material implementation and guidance.
- [Flutter Material 3 Expressive tracking issue](https://github.com/flutter/flutter/issues/168813) — upstream status and implementation discussion.
- [Flutter packages repository](https://github.com/flutter/packages) — inspect the current \`material_ui\` package and its API.
- [Flutter M3 Expressive FAB implementation PR](https://github.com/flutter/packages/pull/13823) — an example of the upstream work in progress; a pull request is not proof of a released API.
- [pub.dev](https://pub.dev/) — community package source. Verify publisher, maintenance, version, license, compatibility, and API before adoption.

## Web and accessibility

- [WCAG 2.2](https://www.w3.org/TR/WCAG22/) — normative web accessibility standard.
- [Understanding Target Size (Minimum)](https://www.w3.org/WAI/WCAG22/Understanding/target-size-minimum) — WCAG 2.2 criterion 2.5.8.
- [MDN: prefers-reduced-motion](https://developer.mozilla.org/en-US/docs/Web/CSS/@media/prefers-reduced-motion) — browser motion preference.
- [MDN: HTML semantics](https://developer.mozilla.org/en-US/docs/Glossary/Semantics#semantics_in_html) — semantic HTML context.

## Agent Skill format

- [Agent Skills specification](https://agentskills.io/specification) — portable skill directory and metadata format.
- [Agent Skills project](https://github.com/agentskills/agentskills) — specification and ecosystem.

## Version verification procedure

For every version-sensitive implementation:

1. Read the version resolved by the target project; do not infer it from a copied snippet.
2. Open the official release notes for that exact library and current channel.
3. Check the API reference for the exact symbol, signature, overload, annotation, and deprecation state.
4. Check platform/minimum SDK and framework constraints.
5. Prefer stable APIs. If experimental APIs are necessary, document opt-in and migration risk.
6. Check migration notes before proposing an upgrade.
7. Record the version and date verified in the handoff.

Do not copy API names from a different platform, a blog post, a pull request, or an unreleased branch and present them as stable production APIs.
