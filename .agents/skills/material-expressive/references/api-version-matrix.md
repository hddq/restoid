# Material 3 Expressive API and version matrix

**Reviewed:** 2026-12-02  
**Important:** This is a dated snapshot and verification starting point, not a promise that every API is available in a project's resolved dependency.

## Android — Jetpack Compose Material 3

The official release page lists \`androidx.compose.material3:material3:1.5.0\` as the stable release, updated November 18, 2026. It also lists \`1.6.0-alpha01\` as an alpha release. Use 1.5.0 as the current stable baseline at the review date unless the target project intentionally uses another version.

| Track | Version at review | Production guidance |
| --- | --- | --- |
| Compose Material 3 | 1.5.0 stable | Preferred baseline when compatible with the project |
| Compose Material 3 | 1.6.0-alpha01 | Pre-release; do not introduce into production by default |
| Wear Compose Material 3 | Separate artifact/release train | Use for Wear OS, not phone Compose Material 3 |

Always confirm the exact versions through the [official release notes](https://developer.android.com/jetpack/androidx/releases/compose-material3) and the project's Gradle version catalog/lockfiles.

### Expressive API families represented in 1.5.0 release notes

The 1.5.0 release notes describe the following expressive families and changes:

| Area | API family / symbols documented | Verification note |
| --- | --- | --- |
| Buttons | \`ToggleButton\`, \`ElevatedToggleButton\`, \`FilledTonalToggleButton\`, \`OutlinedToggleButton\` | Check overloads and \`ButtonSize\` signatures |
| Grouped actions | \`ButtonGroup\`, \`SplitButton\` | Verify layout and adaptive behavior |
| Chips | \`FilterChip\`, \`ElevatedFilterChip\`, \`InputChip\` shape-morphing overloads | Check current overload and state parameters |
| Menus | \`SelectableDropdownMenuItem\`, \`CheckableDropdownMenuItem\` | Use the API reference for semantics and supporting text |
| Time selection | \`VibrantTimePickerDialog\`, \`TimePicker\`, \`ScrollField\` | Check current naming and keyboard/screen-reader behavior |
| Progress | \`WavyLinearProgressIndicator\`, \`WavyCircularProgressIndicator\` | Confirm current names and finite/indeterminate progress handling |
| Loading | \`LoadingIndicator\`, \`ContainedLoadingIndicator\` | Listed as experimental in 1.5.0 release notes |
| Shapes | \`MaterialShapes\` and conversion helpers | Listed as experimental in 1.5.0 release notes |
| Search app bar | \`AppBarWithSearch\` | Listed as experimental in 1.5.0 release notes |
| Carousel | \`Modifier.carouselParallaxScrollEffect\` | Parallax/multi-aspect support is experimental |
| Sheets | Standalone static \`BottomSheet\` | Experimental; distinguish it from modal bottom sheets |

The names above are index terms from the current release notes, not full API signatures. Open the official API reference before writing code. The 1.6.0-alpha01 release also deprecates some legacy value/onValueChange text-field overloads in favor of state-based overloads; do not apply alpha migration advice to a stable 1.5.0 project without checking its exact API.

### Example dependency declaration

Use the project's version catalog when one exists. A direct Kotlin DSL example for the stable snapshot is:

~~~kotlin
dependencies {
    implementation("androidx.compose.material3:material3:1.5.0")
}
~~~

Do not automatically add alpha artifacts just because the release page includes them. Check Compose BOM alignment and related Compose dependencies before changing versions.

## Wear OS

Wear apps must use the dedicated Wear Compose Material 3 artifact and Wear-specific APIs. The phone Compose Material 3 artifact is not a substitute. Check the [Wear Compose release notes](https://developer.android.com/jetpack/androidx/releases/wear-compose) and [Wear Material 3 guide](https://developer.android.com/training/wearables/compose).

## Flutter

Flutter's M3 Expressive path is evolving in the decoupled \`flutter/packages\` Material packages. The Flutter tracking issue is [#168813](https://github.com/flutter/flutter/issues/168813). On December 2, 2026, [PR #13823](https://github.com/flutter/packages/pull/13823) is open and proposes opt-in M3 Expressive FloatingActionButton support in \`material_ui\`; it is evidence of active work, not a released API guarantee.

Rules for agents:

- Inspect the actual package imported by the project (\`package:flutter/material.dart\`, \`package:material_ui/material_ui.dart\`, or a community package).
- Check the package version and published API docs before using an Expressive-specific symbol.
- Do not infer that the Flutter SDK's standard Material widgets expose every Compose M3E component.
- Treat community packages as third-party dependencies. Evaluate maintenance, license, API stability, compatibility, accessibility, and transitive dependencies.
- When no supported native component exists, implement a clearly documented design adaptation with Flutter primitives; do not label it an official M3 Expressive component.

## Web, React Native, and SwiftUI

There is no universal M3 Expressive API shared across these platforms. Map semantic tokens and interaction principles into the project's actual component system. Use native controls and web standards, and document visual/behavioral differences.

## Change control

When the matrix is updated:

- Include the date checked and exact official URLs.
- Separate stable, beta, alpha, experimental, community, and proposal status.
- Do not call a GitHub PR a release.
- Add a short migration note when a previously documented API changes or is deprecated.
- Keep platform-specific APIs in their own references.
