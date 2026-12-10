# Jetpack Compose implementation recipes

These examples target Android Jetpack Compose and use Material 3 concepts. They are starting patterns, not a substitute for checking the app's resolved Compose version and exact API signatures.

## 1. Theme from semantic roles

Keep app brand inputs separate from semantic roles. Generate or define a full scheme, then use theme roles inside components.

~~~kotlin
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val colorScheme = if (isSystemInDarkTheme()) {
        darkColorScheme(
            primary = Color(0xFFB8C7FF),
            secondary = Color(0xFFC3C5DD),
            tertiary = Color(0xFFE7B8D8)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF405AA9),
            secondary = Color(0xFF595D72),
            tertiary = Color(0xFF76536F)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        shapes = Shapes(),
        content = content
    )
}
~~~

This is a compact example, not a complete production palette. Check every foreground/background combination, surface role, error state, and disabled state. Prefer dynamic color only when the product permits it and the platform supports it; provide a predictable fallback.

## 2. Build hierarchy before adding decoration

~~~kotlin
@Composable
fun OverviewScreen(
    title: String,
    summary: String,
    onPrimaryAction: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(title) })
        }
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(summary, style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Your latest activity",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Card {
                Column(Modifier.padding(20.dp)) {
                    Text("Next step", style = MaterialTheme.typography.titleMedium)
                    Text("Review the item that needs your attention.")
                    Button(onClick = onPrimaryAction) {
                        Text("Review")
                    }
                }
            }
        }
    }
}
~~~

The hierarchy comes from content, type roles, spacing, and one useful container. Do not turn every text line or list row into a card.

## 3. Use expressive components only after version verification

The 1.5.0 release notes include expressive families such as \`ToggleButton\`, \`ButtonGroup\`, \`SplitButton\`, shape-morphing chip overloads, wavy progress indicators, and scrollable time picker variants. The release notes also mark some newer families (including \`LoadingIndicator\` and \`MaterialShapes\`) as experimental.

Before using one:

1. Confirm the app resolves Material 3 1.5.0 or a version that contains the API.
2. Open the API reference for the exact overload and required state.
3. Check experimental annotations and opt-in requirements.
4. Confirm keyboard, TalkBack, state, and reduced-motion behavior.
5. Add a small isolated implementation and test before spreading it through the app.

Do not paste an API signature from a release note without checking the linked API reference.

## 4. Motion as feedback

Prefer the component's built-in motion when it correctly communicates a state transition. For custom animation, define the state change and fallback first; avoid arbitrary spring constants presented as official Material tokens.

~~~kotlin
@Composable
fun ExpandableDetails() {
    var expanded by rememberSaveable { mutableStateOf(false) }

    Column {
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "Hide details" else "Show details")
        }
        AnimatedVisibility(visible = expanded) {
            Text("Additional details are now available.")
        }
    }
}
~~~

A complete implementation should also expose expanded/collapsed semantics where the selected component does not provide them automatically, and should respect system animation preferences.

## 5. Production checklist

- Read the project's version catalog, BOM, and resolved dependency graph.
- Use semantic roles rather than hard-coded colors inside every screen.
- Verify in light and dark themes and with font scaling.
- Test compact and expanded windows, RTL, and keyboard navigation.
- Test TalkBack semantics and focus order.
- Distinguish stable APIs from experimental APIs.
- Run the app's formatter, lint, tests, and build; report only checks actually run.

Official sources: [Compose Material 3 guide](https://developer.android.com/develop/ui/compose/designsystems/material3), [release notes](https://developer.android.com/jetpack/androidx/releases/compose-material3), and [API reference](https://developer.android.com/reference/kotlin/androidx/compose/material3/package-summary).
