# Visual design review workflow

Use this reference when reviewing a screenshot, running application, component, or screen implementation. A visual review is evidence-based: distinguish what is visible, what source code proves, and what still needs runtime verification.

## Required context

Before reviewing, identify:

- Target platform, framework, and resolved Material/UI library version.
- Screen purpose, primary user task, and intended action.
- Viewport/window size, orientation, and device class.
- Theme, dynamic-color mode, locale, and text scale.
- Input method and accessibility context.
- Whether the screenshot represents a real app state or a static mockup.

If a detail is unknown, mark it unknown rather than assuming it.

## Review sequence

1. **Hierarchy:** Can users identify the screen purpose, key information, and primary action quickly?
2. **Structure:** Are navigation, content groups, and supporting details organized by meaning?
3. **Material foundations:** Are semantic roles, type hierarchy, shape, elevation, and spacing coherent?
4. **Expressive intent:** Does each distinctive size, color, shape, containment, or motion choice help users?
5. **Interaction:** Are actions recognizable and do states/feedback communicate outcomes?
6. **Accessibility:** Check contrast, labels, text size, focus, target sizes, and non-color signals.
7. **Adaptation:** Consider alternate widths, long text, RTL, landscape, and large type.
8. **Platform fit:** Check whether components and APIs exist in the project's actual library/version.

## Evidence rules

For every issue, record:
- Location: screen, region, component, or source file.
- Observation: what can be seen or verified.
- User impact: why it matters.
- Severity: blocker, high, medium, or low.
- Recommendation: a specific change, not "make it more Material".
- Verification: how to confirm the fix.

Do not infer an inaccessible color contrast ratio from a screenshot alone unless the actual color values are known. Do not infer that an animation works from a still image. Do not declare a keyboard or screen-reader pass without testing those modes.

## Suggested priority

- **Blocker:** prevents task completion, inaccessible critical action, misleading/destructive behavior, severe clipping, or broken navigation.
- **High:** primary hierarchy unclear, core state missing, important action hard to find, major contrast/size issue, or unsupported API.
- **Medium:** inconsistent components, avoidable density, awkward responsive behavior, or weak feedback.
- **Low:** minor visual inconsistencies with little impact on task completion.

## Before/after review

Compare the same content, state, theme, viewport, and text scale. Confirm that the change improved the target problem without causing regressions elsewhere. Prefer a focused, reversible patch over a full redesign.
