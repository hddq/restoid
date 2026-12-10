# Flutter implementation recipes and support status

Flutter can reproduce many Material 3 design principles, but its package/API coverage must be checked independently from Jetpack Compose.

## Support status — reviewed 2026-12-02

Flutter's Material libraries are being decoupled into packages. The upstream [M3 Expressive tracking issue](https://github.com/flutter/flutter/issues/168813) describes the rollout path. The [open FloatingActionButton PR](https://github.com/flutter/packages/pull/13823) adds an opt-in \`StyleVariant.material3Expressive\` path to the \`material_ui\` package; it is not proof that this API is released in the stable Flutter SDK or on pub.dev.

Agents must:

- Inspect imports and the actual package version.
- Check the published package API and changelog, not just a repository branch or PR.
- Identify whether an API is official, pre-release, experimental, or community-maintained.
- Never assume Compose names, component variants, or motion APIs exist in Dart.
- Prefer Flutter's supported Material widgets when no verified Expressive API exists.
- Use a custom adaptation only when needed, and label it honestly.

## 1. Establish a Material 3 baseline

The following uses broadly available Flutter Material APIs. It creates a semantic color scheme and turns on Material 3; it does not claim to expose every M3 Expressive component.

~~~dart
import 'package:flutter/material.dart';

class App extends StatelessWidget {
  const App({super.key});

  @override
  Widget build(BuildContext context) {
    final colorScheme = ColorScheme.fromSeed(
      seedColor: const Color(0xFF405AA9),
      brightness: Brightness.light,
    );

    return MaterialApp(
      theme: ThemeData(
        useMaterial3: true,
        colorScheme: colorScheme,
      ),
      darkTheme: ThemeData(
        useMaterial3: true,
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFF405AA9),
          brightness: Brightness.dark,
        ),
      ),
      home: const Scaffold(
        body: Center(child: Text('Material 3 baseline')),
      ),
    );
  }
}
~~~

Use the app's existing theme architecture if it already defines brand roles, typography, and component themes. Do not replace it with this sample.

## 2. Create a documented expressive adaptation

When a native Expressive component is not available in the project's resolved package, combine existing widgets while preserving expected interaction and semantics.

~~~dart
class PriorityAction extends StatelessWidget {
  const PriorityAction({
    super.key,
    required this.label,
    required this.onPressed,
  });

  final String label;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;

    return FilledButton.icon(
      onPressed: onPressed,
      icon: const Icon(Icons.arrow_forward),
      label: Text(label),
      style: FilledButton.styleFrom(
        minimumSize: const Size(0, 56),
        padding: const EdgeInsets.symmetric(horizontal: 24),
        shape: const StadiumBorder(),
        backgroundColor: colors.primary,
        foregroundColor: colors.onPrimary,
      ),
    );
  }
}
~~~

This is a custom composition of standard Flutter Material widgets, not a claim that Flutter ships an Expressive \`PriorityAction\`. Validate the chosen size and shape against actual content, touch target requirements, and brand rules.

## 3. Motion and adaptive behavior

Use Flutter animation widgets or implicit animations for meaningful state changes. Do not invent a Material spring scheme in Dart. Respect platform accessibility settings and allow state changes to be understood without movement.

Use \`LayoutBuilder\`, adaptive navigation, and content constraints based on available width. Keep state, focus, and entered form values when the window changes. Test Android, iOS, desktop, and web separately when those targets are supported.

## 4. Before adopting a community package

Check publisher identity, release activity, license, null-safety, minimum SDK, supported Flutter/Dart versions, accessibility semantics, web/desktop behavior, issue health, and transitive dependencies. Pin a compatible version and add a proof-of-concept test before adopting it across the product.

Sources: [Flutter Material guidance](https://docs.flutter.dev/ui/design/material), [Flutter issue #168813](https://github.com/flutter/flutter/issues/168813), [flutter/packages](https://github.com/flutter/packages), [pub.dev](https://pub.dev/).
