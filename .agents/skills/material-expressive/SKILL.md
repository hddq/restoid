---
name: material-expressive-skill
description: Design, implement, modernize, and review production interfaces with Material 3 and Material 3 Expressive. Use for Material Design tasks, expressive components, Material theming, motion, adaptive layouts, cross-platform Material mapping, and Material-focused accessibility reviews.
license: MIT
compatibility: Agent Skills-compatible clients. No runtime dependencies. Inspect the target project and verify current platform APIs before implementation.
metadata:
  author: asimawdah
  version: "0.2.0"
---

# Material 3 Expressive

Create interfaces that work like coherent products, not screenshots that imitate a visual style. Material 3 Expressive expands Material 3 foundations with more ways to communicate hierarchy, state, and personality. It does not replace usability, accessibility, platform conventions, or the product's existing architecture.

## Non-negotiable principles

- **Task before treatment.** Understand the user, primary task, information hierarchy, and interaction before styling.
- **Semantics before spectacle.** Choose controls by behavior and meaning; preserve familiar navigation, selection, and destructive-action semantics.
- **Expression with a reason.** Each expressive treatment must improve hierarchy, recognition, feedback, or comprehension.
- **Platform truth.** Never invent APIs, dependencies, availability, or version requirements. Distinguish stable, experimental, preview, and community implementations.
- **Complete behavior.** Include loading, empty, error, success, disabled, focus, hover, pressed, selected, expanded, and recovery states as relevant.
- **Accessible by default.** Include screen-reader semantics, contrast, text scaling, keyboard/pointer/touch use, reduced motion, localization, and RTL.
- **Preserve the codebase.** Inspect architecture and conventions. Do not migrate frameworks, replace libraries, or upgrade dependencies as incidental design work.
- **Evidence over confidence.** Do not claim a visual audit, build, test, API verification, or accessibility pass without evidence.

## Operating modes

Identify the user's requested outcome and use the matching mode. A task can combine modes.

1. **Design:** create a brief, hierarchy, component choices, token plan, and key states before implementation.
2. **Implement:** inspect the project, build the requested experience, run available checks, and report what was actually verified.
3. **Modernize:** preserve behavior and architecture while incrementally improving hierarchy, consistency, accessibility, and expressive quality.
4. **Review:** inspect code and available screenshots, identify concrete issues with evidence, prioritize them, and fix them when asked.
5. **Explain:** answer a focused Material question with the target platform, version, stability, and official source.

Do not turn an implementation request into a report-only task. Do not rewrite unrelated screens or create a new design system unless required.

## Workflow

### 1. Inspect the target project

Read project instructions, README, dependency manifests, architecture, relevant screens, theme setup, navigation, state management, tests, and build scripts. Identify:

- Framework, language, target platforms, and minimum OS/runtime versions.
- Material library/package and exact version, including stable versus pre-release channel.
- Existing color, typography, shape, spacing, and elevation tokens.
- Reusable components, navigation, and state conventions.
- Build, formatter, linter, unit, widget/component, and UI test commands.
- Existing uncommitted work and constraints that must be preserved.

For a repository-wide reconnaissance, use the optional helper:

~~~bash
python scripts/analyze_project.py /path/to/project
~~~

The analyzer is a quick index, not a substitute for reading source files. It never edits the target project.

### 2. Understand the product task

Capture the primary user, user goal, success action, content hierarchy, important decisions, data relationships, brand constraints, supported windows/devices, input methods, permissions, failure paths, accessibility needs, localization, privacy, and performance constraints.

Use [the design brief](templates/design-brief.md) for substantial work. If information is missing, make a conservative assumption unless it materially changes architecture or safety.

### 3. Establish structure before styling

Separate navigation from actions, group content by meaning, identify the primary action, and choose a layout that fits the content. Prefer a few clear regions over a stack of nested cards. Design the empty, loading, error, and success states with the primary flow.

### 4. Define semantic foundations

Use the target library's supported theme roles for color, typography, shape, elevation, and spacing. Define complete light and dark schemes; consider dynamic color only where supported and appropriate to the product. Provide brand-preserving fallbacks. Check actual foreground/background pairings after runtime colors and state layers resolve.

Read [design foundations](references/design-foundations.md).

### 5. Apply an intentional expressive pass

Use a small number of expressive levers when they improve the task:

- Size and flexible composition to establish priority.
- Shape to distinguish roles, groups, or meaningful state.
- Semantic color to communicate hierarchy and status.
- Typography to create scannable hierarchy.
- Containment to clarify relationships.
- Motion to explain cause, continuity, progress, or state change.

Do not maximize every lever. Settings, dense data, forms, admin tools, and long reading surfaces usually benefit from restraint. Record the user benefit and fallback for each major treatment.

Read [expressive principles](references/expressive-principles.md).

### 6. Choose components by behavior and platform support

Select a component because its semantics and interaction fit the task, not because it looks novel in a showcase. Prefer official components where available. Use custom components only for real gaps and preserve labels, roles, states, focus, input behavior, and recovery.

Read [components and patterns](references/components-and-patterns.md).

### 7. Verify APIs and versions before coding

Use [the API/version matrix](references/api-version-matrix.md) as a dated starting point, then verify the exact symbol, signature, annotation, artifact, version, and minimum platform constraint against current official documentation and the project's resolved dependencies.

- Prefer stable APIs for production.
- Use experimental APIs only when the user accepts the risk; isolate them and document the trade-off.
- Never copy Compose API names or parameters into Flutter, Web, React Native, SwiftUI, or Views.
- Never present a community package as an official platform API.
- Do not upgrade dependencies just to access a design feature without explaining compatibility and migration cost.

### 8. Adapt to the actual window and platform

Measure available app/window bounds. Adapt pane count, navigation, density, and hierarchy based on available space, not device-model detection. Preserve selection, scroll position, focus, and in-progress input during resize or fold changes.

Read [adaptive layouts](references/adaptive-layouts.md) and the relevant platform guide. Wear OS requires its own interaction and layout model; do not treat it as a small phone.

### 9. Specify interaction and motion

For each transition, identify its trigger, meaning, affected elements, timing, interruption behavior, and reduced-motion fallback. Prefer the least interruptive feedback that makes the result clear. Do not delay task completion for decorative animation.

Read [motion and feedback](references/motion-and-feedback.md).

### 10. Implement incrementally

Build in this order unless the product requires otherwise:

1. Navigation and screen structure.
2. Primary content and information hierarchy.
3. Main actions, forms, and data/state transitions.
4. Secondary controls and supporting information.
5. Loading, empty, error, success, permission, and offline states.
6. Expressive treatments and motion.
7. Responsive/adaptive behavior and accessibility refinements.

Reuse existing architecture and tokens. Keep dependencies minimal. Do not add placeholder interactions, fake data, or decorative controls that do nothing.

### 11. Verify the result

Run relevant formatter, linter, unit/component tests, build/type checks, and UI tests. Review light/dark themes, compact/expanded windows, large text, RTL, keyboard/pointer/touch, screen-reader semantics, and reduced motion when applicable.

Use [the review checklist](references/review-checklist.md). If screenshots are available, review the exact viewport and state; do not infer runtime visuals from source code alone.

For a structured, evidence-based review, use [visual review](references/visual-review.md) and [the scoring rubric](references/design-scoring.md). Only score criteria supported by supplied evidence; an unavailable screenshot or unrun check is not a pass.

### 12. Hand off honestly

Summarize implemented changes, key design decisions, platform/API versions verified, commands actually run and their results, known limitations, and remaining risks. Use [the implementation handoff](templates/implementation-handoff.md).

## Reference routing

Load only what the task needs:

| Task | Reference |
| --- | --- |
| Expressive design decisions | `references/expressive-principles.md` |
| Tokens, themes, color, type, shape, elevation | `references/design-foundations.md` |
| Component selection and interaction patterns | `references/components-and-patterns.md` |
| Motion, loading, and feedback | `references/motion-and-feedback.md` |
| Window adaptation and foldables | `references/adaptive-layouts.md` |
| Accessibility, RTL, localization, input | `references/accessibility-and-internationalization.md` |
| Android/Compose examples | `references/compose-recipes.md` |
| Flutter status and implementation | `references/flutter-recipes.md` |
| Web implementation | `references/web-recipes.md` |
| Wear OS | `references/wear-os-guidance.md` |
| Current API/version claims | `references/api-version-matrix.md` and `references/official-sources.md` |
| Screenshot/code review | `references/visual-review.md` |
| Project reconnaissance | `references/project-analysis.md` |
| Evidence-based quality score | `references/design-scoring.md` |
| End-to-end implementation | `references/implementation-workflow.md` |
| Final audit | `references/review-checklist.md` |

## Quality bar

A result is ready only when the user can identify the primary task, Material foundations are semantic, expressive treatments have a reason, interactions and failure paths work, the layout fits supported windows, accessibility/localization are considered, and platform APIs are verified. When a requirement cannot be met, state the limitation and provide the safest platform-appropriate alternative. Never claim complete cross-platform parity without evidence.
