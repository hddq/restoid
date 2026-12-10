# Web and React implementation recipes

There is no shared browser API that makes a web interface a native Jetpack Compose Material 3 Expressive implementation. Use semantic HTML, accessible interactions, responsive layout, and an explicit token mapping.

## 1. Define semantic design tokens

~~~css
:root {
  color-scheme: light;
  --md-primary: #405aa9;
  --md-on-primary: #ffffff;
  --md-surface: #faf8ff;
  --md-on-surface: #1a1b20;
  --md-surface-container: #efedf5;
  --md-outline: #777780;
  --md-radius-control: 1rem;
  --md-radius-card: 1.5rem;
  --md-space-1: 0.25rem;
  --md-space-2: 0.5rem;
  --md-space-3: 0.75rem;
  --md-space-4: 1rem;
}

[data-theme="dark"] {
  color-scheme: dark;
  --md-primary: #b8c7ff;
  --md-on-primary: #172b61;
  --md-surface: #121318;
  --md-on-surface: #e4e1e9;
  --md-surface-container: #202127;
  --md-outline: #92929c;
}
~~~

The values above are illustrative brand tokens, not official Material token values. Document how your palette was generated and test rendered contrast after all states and overlays are applied.

## 2. Use semantic controls and visible focus

~~~html
<section aria-labelledby="overview-title">
  <h1 id="overview-title">Your overview</h1>
  <p>Review the next item that needs your attention.</p>
  <button type="button">Review item</button>
</section>
~~~

~~~css
button {
  min-block-size: 3rem;
  padding-inline: 1.25rem;
  border: 0;
  border-radius: var(--md-radius-control);
  color: var(--md-on-primary);
  background: var(--md-primary);
  font: inherit;
}

button:focus-visible {
  outline: 3px solid var(--md-outline);
  outline-offset: 3px;
}

@media (prefers-reduced-motion: reduce) {
  *,
  *::before,
  *::after {
    scroll-behavior: auto !important;
    animation-duration: 0.01ms !important;
    animation-iteration-count: 1 !important;
    transition-duration: 0.01ms !important;
  }
}
~~~

Avoid replacing a semantic button with a clickable \`div\`. Ensure keyboard activation, accessible name, disabled behavior, and focus visibility.

## 3. Responsive hierarchy

Prefer content-driven layout and CSS grid/flex constraints. Use breakpoints based on when the content needs a new arrangement, not a specific device model. Test zoom, narrow windows, long labels, RTL, and high-contrast settings.

For React, keep controls controlled and stateful according to the project's patterns. Do not introduce a new component library just to imitate a screenshot. When using a third-party Material library, inspect its maintenance status, version, accessibility behavior, and actual M3E support.

## 4. Web release checks

- Validate WCAG 2.2 AA contrast and target-size criteria where applicable.
- Test keyboard-only operation and screen readers.
- Test \`prefers-reduced-motion\` and browser zoom.
- Confirm \`dir="rtl"\` layout and mixed-direction content.
- Test loading, empty, error, success, disabled, and focus states.
- Inspect at compact, medium, and expanded widths.

Sources: [WCAG 2.2](https://www.w3.org/TR/WCAG22/), [reduced motion](https://developer.mozilla.org/en-US/docs/Web/CSS/@media/prefers-reduced-motion), and [semantic HTML](https://developer.mozilla.org/en-US/docs/Glossary/Semantics#semantics_in_html).
