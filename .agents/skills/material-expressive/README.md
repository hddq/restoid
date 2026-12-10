<div align="center">

<p><img src="assets/expressive_icon.svg" width="88" alt="Material 3 Expressive icon"></p>

# Material 3 Expressive

**Give AI coding agents the judgment to design coherent, usable, production-minded interfaces.**

An Agent Skill for designing, implementing, modernizing, and reviewing Material 3 Expressive experiences across native and cross-platform projects.

<a href="https://github.com/asimawdah/material-expressive-skill/actions/workflows/validate.yml"><picture><source media="(max-width: 767px)" srcset="https://img.shields.io/github/actions/workflow/status/asimawdah/material-expressive-skill/validate.yml?style=flat-square&label=validate&color=6750A4&labelColor=1D1B20" /><img alt="Validation" src="https://img.shields.io/github/actions/workflow/status/asimawdah/material-expressive-skill/validate.yml?style=for-the-badge&label=validate&color=6750A4&labelColor=1D1B20" /></picture></a>
<a href="https://agentskills.io/"><picture><source media="(max-width: 767px)" srcset="https://img.shields.io/badge/Agent_Skills-compatible-625B71?style=flat-square&labelColor=1D1B20" /><img alt="Agent Skills compatible" src="https://img.shields.io/badge/Agent_Skills-compatible-625B71?style=for-the-badge&labelColor=1D1B20" /></picture></a>
<a href="LICENSE"><picture><source media="(max-width: 767px)" srcset="https://img.shields.io/badge/license-MIT-625B71?style=flat-square&labelColor=1D1B20" /><img alt="MIT License" src="https://img.shields.io/badge/license-MIT-625B71?style=for-the-badge&labelColor=1D1B20" /></picture></a>
<a href="https://m3.material.io/"><picture><source media="(max-width: 767px)" srcset="https://img.shields.io/badge/Material_3-Expressive-6750A4?style=flat-square&logo=materialdesign&logoColor=white&labelColor=1D1B20" /><img alt="Material 3 Expressive" src="https://img.shields.io/badge/Material_3-Expressive-6750A4?style=for-the-badge&logo=materialdesign&logoColor=white&labelColor=1D1B20" /></picture></a>

</div>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="assets/Introducing-Material-3-Expressive.jpg">
  <img src="assets/Introducing-Material-3-Expressive.jpg" width="100%" alt="A collection of colorful Material 3 Expressive interface concepts">
</picture>

> **Express with intent.** Improve hierarchy, recognition, feedback, and comprehension — never at the expense of semantics, accessibility, platform conventions, or product usability.


## <img src="assets/readme/m3e-icons/icon-run.png" width="32" height="32" align="absmiddle" alt=""> Install

Run the default installer and choose the agent or agents when prompted:

```bash
npx skills add asimawdah/material-expressive-skill
```

Select every detected agent if you want to install the skill for all of them. See the [complete supported-agent list](https://github.com/vercel-labs/skills/blob/main/docs/agents.md).


## <img src="assets/readme/m3e-icons/icon-features.png" width="32" height="32" align="absmiddle" alt=""> What it brings

<table>
<tr>
<td width="50%">

### <img src="assets/readme/m3e-icons/feature-parts.png" width="28" height="28" align="absmiddle" alt=""> Design with purpose

Turn a product task into a hierarchy, component plan, token strategy, responsive structure, and complete set of states.

</td>
<td width="50%">

### <img src="assets/readme/m3e-icons/feature-flow.png" width="28" height="28" align="absmiddle" alt=""> Build in the real codebase

Inspect existing architecture, dependencies, themes, navigation, and conventions before changing a single surface.

</td>
</tr>
<tr>
<td>

### <img src="assets/readme/m3e-icons/symbol-notes.png" width="28" height="28" align="absmiddle" alt=""> Verify platform truth

Distinguish stable, experimental, preview, community, and cross-platform implementations. Never assume API parity.

</td>
<td>

### <img src="assets/readme/m3e-icons/icon-credits.png" width="28" height="28" align="absmiddle" alt=""> Review with evidence

Check hierarchy, interaction, accessibility, responsive behavior, and implementation quality from source or supplied screenshots.

</td>
</tr>
</table>

## <img src="assets/readme/m3e-icons/icon-how.png" width="32" height="32" align="absmiddle" alt=""> From task to interface



Clarify the goal, inspect the project, shape and implement a platform-aware solution, then verify its accessibility and behavior.

<img src="assets/readme/m3e-icons/symbol-prompt.png" width="24" height="24" align="absmiddle" alt=""> **Ask for a task, not just a look:**

```text
Modernize this dashboard for a tablet and desktop.
Preserve our architecture, verify the active Material APIs,
and improve hierarchy without changing the core task.
```

The skill can:

- Design new screens and complete flows.
- Implement or modernize an existing interface.
- Adapt layouts for phones, tablets, foldables, desktop windows, and wearables.
- Handle loading, empty, error, success, disabled, focus, pressed, selected, and recovery states.
- Include keyboard, pointer, touch, text scaling, reduced motion, localization, and RTL.
- Run project and design checks available in this repository.

## Ask naturally

```text
Design an expressive Material 3 dashboard for a personal finance app.
```

```text
Implement this Jetpack Compose screen using stable Material 3 Expressive APIs.
```

```text
Modernize this Flutter screen without introducing unsupported Material APIs.
```

```text
Review this screenshot and source for hierarchy, accessibility, and platform consistency.
```

```text
Adapt this flow for compact, medium, and expanded window sizes.
```

The root [SKILL.md](SKILL.md) is the decision engine. Focused references are loaded only when needed to keep default context small.

## <img src="assets/readme/m3e-icons/icon-how.png" width="32" height="32" align="absmiddle" alt=""> How it works

1. **Understand** the user, task, hierarchy, constraints, and available platform APIs.
2. **Structure** navigation, content, and actions before adding expressive treatment.
3. **Ground** decisions in the target project's semantic tokens and real components.
4. **Express** with size, shape, color, type, containment, and motion only when they help.
5. **Complete** interaction, failure, responsive, accessibility, localization, and recovery states.
6. **Verify** with available checks, reporting only what was actually measured or tested.

## <img src="assets/readme/m3e-icons/icon-features.png" width="32" height="32" align="absmiddle" alt=""> Platform coverage

| Target | Guidance |
| --- | --- |
| Android / Jetpack Compose | Native implementation path; verify exact artifact, API stability, and platform constraints. |
| Wear OS | Separate wearable-first library and interaction model. |
| Android Views | Use supported Material Components APIs; Compose support does not imply View parity. |
| Flutter | Verify the resolved package and its actual M3 Expressive coverage. |
| Web | Use semantic HTML, accessible controls, responsive CSS, and mapped theme tokens. |
| Other platforms | Adapt the principles to native controls and the project's real component library. |

This is a design and implementation skill, not a component library. It does not bundle UI packages or claim that every expressive component exists on every platform.



The device views are illustrative. Shared design intent does not mean identical components or API availability across platforms.

## <img src="assets/readme/m3e-icons/icon-run.png" width="32" height="32" align="absmiddle" alt=""> Tools included

### Project analyzer

Index project manifests, frameworks, UI and theme signals, dependencies, and scripts.

```bash
python scripts/analyze_project.py /path/to/project
python scripts/analyze_project.py /path/to/project --format text
```

The analyzer is read-only and is a reconnaissance aid, not a substitute for source or dependency inspection.

### Evidence-based design score

Supply statuses and evidence for each review category:

```bash
python scripts/score_design.py templates/design-review-evidence.json
```

Missing evidence is never treated as a pass.

## <img src="assets/readme/m3e-icons/icon-seealso.png" width="32" height="32" align="absmiddle" alt=""> Documentation

<table>
<tr>
<td width="33%" valign="top">

**Foundations**

- [Skill workflow](SKILL.md)
- [Expressive principles](references/expressive-principles.md)
- [Design foundations](references/design-foundations.md)
- [Components and patterns](references/components-and-patterns.md)
- [API and version matrix](references/api-version-matrix.md)

</td>
<td width="34%" valign="top">

**Implement**

- [Jetpack Compose recipes](references/compose-recipes.md)
- [Flutter recipes](references/flutter-recipes.md)
- [Web recipes](references/web-recipes.md)
- [Wear OS guidance](references/wear-os-guidance.md)
- [Implementation workflow](references/implementation-workflow.md)

</td>
<td width="33%" valign="top">

**Review**

- [Visual review](references/visual-review.md)
- [Design scoring](references/design-scoring.md)
- [Adaptive layouts](references/adaptive-layouts.md)
- [Motion and feedback](references/motion-and-feedback.md)
- [Accessibility and i18n](references/accessibility-and-internationalization.md)
- [Review checklist](references/review-checklist.md)

</td>
</tr>
</table>

- [Project analysis](references/project-analysis.md)
- [Official sources](references/official-sources.md)
- [Visual gallery and reference links](examples/visual-gallery.md)

## Validate locally

Requires Python 3.10+ and no third-party Python dependencies.

```bash
python scripts/validate_skill.py
python -m unittest discover -s tests -v
```

GitHub Actions runs the same validation and tests on pushes and pull requests.

## <img src="assets/readme/m3e-icons/icon-credits.png" width="32" height="32" align="absmiddle" alt=""> Source policy

Official Material guidance, library release notes, API references, and platform documentation are the sources of truth. Version facts in the matrix include a review date and must be rechecked before implementation.

Material Design and related names are trademarks of Google. This independent project is not affiliated with or endorsed by Google.

## <img src="assets/readme/m3e-icons/icon-contribute.png" width="32" height="32" align="absmiddle" alt=""> Contributing

Read [CONTRIBUTING.md](CONTRIBUTING.md). Corrections to version claims should include an official source and the date checked.

## <img src="assets/readme/m3e-icons/icon-license.png" width="32" height="32" align="absmiddle" alt=""> License

MIT. See [LICENSE](LICENSE).
