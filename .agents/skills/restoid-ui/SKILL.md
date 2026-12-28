---
name: restoid-ui
description: Restoid's Jetpack Compose Material 3 Expressive (material3 1.5.0) UI architecture, component patterns, two-step bottom sheets, spacing, and spatial spring motion. Read this before creating or modifying any Restoid screen, form, dialog, or bottom sheet.
---

# Restoid Material 3 Expressive UI Guide (Compose Material3 1.5.0)

Restoid uses **Jetpack Compose Material 3 `1.5.0` stable** with `MaterialExpressiveTheme(motionScheme = MotionScheme.expressive())` in `ui/theme/Theme.kt`.

Always inspect a matching existing Restoid screen before writing new UI:
- Forms & segmented rows: `app/src/main/java/io/github/hddq/restoid/ui/schedules/SchedulesScreens.kt`
- Two-step bottom sheet with pinned CTA: `app/src/main/java/io/github/hddq/restoid/ui/components/FolderPickerSheet.kt`
- Shared M3E primitives: `app/src/main/java/io/github/hddq/restoid/ui/components/ExpressiveComponents.kt`
- Task lists & selectable chips: `app/src/main/java/io/github/hddq/restoid/ui/runtasks/RunTasksScreens.kt` and `TagComponents.kt`

## 1. Layout, Spacing, and Segmented Rows

- Screen and bottom-sheet horizontal padding is **`16.dp`**. Section spacing is **`16.dp`**.
- **Never place bare `OutlinedTextField`s or checkboxes directly on a screen or sheet background.** Group every form section with `ExpressiveSectionHeader` + `ExpressiveCardGroup` of `SegmentedListItem` rows:

```kotlin
Column(modifier = Modifier.fillMaxWidth()) {
    ExpressiveSectionHeader(title = stringResource(R.string.section_title))
    ExpressiveCardGroup {
        SegmentedListItem(
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
            colors = expressiveListItemColors()
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(stringResource(R.string.label_example)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SegmentedListItem(
            onClick = { onCheckedChange(!checked) },
            shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
            verticalAlignment = Alignment.CenterVertically,
            colors = expressiveListItemColors(),
            leadingContent = { Icon(Icons.Outlined.Key, contentDescription = null) },
            trailingContent = {
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    thumbContent = if (checked) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                    } else null
                )
            },
            content = { Text(stringResource(R.string.label_toggle)) }
        )
    }
}
```

- Render screen/hero `Icon`s directly—never wrap them in decorative rounded-square `*Container` boxes.
- Use `titleLargeEmphasized` for sheet titles and `titleSmallEmphasized` for card/section titles.
- **Pinned bottom CTA / bottom bar on screens (avoid doubled bottom margins):** Never stack `navigationBarsPadding()`, `WindowInsets.navigationBars`, or `DestinationScaffold`'s bottom `contentPadding` with extra `.padding(bottom = ...)`. Apply `.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets(bottom = 12.dp)))` — or `.exclude(WindowInsets.ime).union(WindowInsets(bottom = 12.dp))` on keyboard-aware screens (with `.imePadding()` on the outer `Column`) — plus top padding only (`padding(top = 8.dp)` or `padding(start = 16.dp, top = 16.dp, end = 16.dp)`), with **no extra bottom padding**.

## 2. Screen vs. Bottom Sheet

If the content *is* the user's goal, make it a screen; if it only *helps* finish the screen behind it, make it a sheet.

- **Sheet:** pickers and option toggles that feed the parent screen (types, hosts, destination, preset/tag pickers), read-only guides, a single action with context (ADB intent, permissions).
- **Screen** when any is true: creates/edits an entity (repository, schedule, preset); a real form (more than ~3–4 inputs, keyboard text fields, validation, async work like connection tests); losing input would hurt (sheets dismiss on swipe/scrim with no confirmation); needs its own sub-navigation, stacked dialogs, or top-bar actions (Delete, Run now); reachable on its own (deep link, notification).
- Reference screen form: `AddEditScheduleScreen` in `ui/schedules/SchedulesScreens.kt`.
- **Leaving composition is not closing a screen.** App lock removes the whole NavHost from composition (and config changes recreate it) while the back stack stays. Never reset or clear state in a screen's `onDispose`; reset it on an explicit user action, or in the route's `onDispose` only when its entry is gone from `navController.currentBackStack`. Likewise, resolve shared ViewModel owners by route (`getBackStackEntry(...)`), never via `previousBackStackEntry`/`currentDestination`, which describe the current top, not this entry.

## 3. Adaptive & Two-Step `ModalBottomSheet` Pattern

Every `ModalBottomSheet` must use the **two-step partially-expanded behavior** by default (never skip `SheetValue.PartiallyExpanded` and never use deprecated `rememberModalBottomSheetState`):

- **Prefer adaptive wrap-content (`fillMaxWidth()`)** for short or dynamic-height sheets (info cards, option/tag/preset/host pickers, toggle lists):
  - When content is ≤ 50% of screen height, Material 3 opens the sheet directly to its natural height (no forced half-screen gap).
  - When content exceeds 50% of screen height, Material 3 automatically opens half-screen (`PartiallyExpanded`), expands to full screen, and settles back to half-screen on downward swipe.
  - **CRITICAL (material3 1.5.0 touch-freeze fix):** On every wrap-content `ModalBottomSheet`, apply `modifier = modifier.statusBarsPadding()` and pass `contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal) }` (excluding `Top`). With the default `contentWindowInsets` (`Top + Bottom`), Material 3's internal `SheetWindowInsets` dynamically grows top padding as the sheet approaches the status bar; that resizes wrap-content sheets mid-fling, recalculates anchors, leaves `sheetState.isAnimationRunning` stuck `true`, and swallows every tap (scrolling still works; device-dependent, reproduced on Xiaomi, still present in material3 1.6.0-alpha02).
  - Keep any action button in normal column flow below the content (wrap the column in `verticalScroll(rememberScrollState())` so it stays reachable on small screens or large font scales).
- **Use `fillMaxSize()` + pinned CTA** for sheets that either (a) are always tall and need a permanently visible bottom CTA while scrolling (e.g. `FolderPickerSheet`, `ChangelogDialog`, `GuideBottomSheet`, `OperationLogFilterSheet`) or (b) **load a scrollable list asynchronously** (e.g. `RestoreMetadataSheet`). Do NOT use wrap-content for async-loaded list sheets: when the sheet opens in a short loading state (< 50% screen height), Material 3 drops the `PartiallyExpanded` anchor and settles at `Expanded`, so once the list loads the sheet snaps abruptly to full screen without animation.
- **Avoid doubled bottom margins below bottom-sheet CTAs/content:**
  - On wrap-content sheets, pass `contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal).union(WindowInsets(bottom = 12.dp)) }` and use `.padding(horizontal = 16.dp)` with **no extra `.padding(bottom = ...)`** on the inner `Column` — `union` guarantees at least `12.dp` when `navigationBars` is 0 while avoiding stacking `12.dp`–`32.dp` on top of the gesture/nav bar inset.
  - On `fillMaxSize()` sheets with a pinned CTA (`contentWindowInsets` excludes `Bottom`), apply `.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets(bottom = 12.dp)))` (or `.exclude(WindowInsets.ime).union(WindowInsets(bottom = 12.dp))` when keyboard-aware) + `.padding(top = 8.dp)` and **no extra `.padding(bottom = ...)`**.
- **Compact two-line `SegmentedListItem` rows:** Using `supportingContent` triggers Material 3's taller two-line minimum height and default vertical padding. For compact multi-line picker rows (e.g. timestamp + ID/label), put the lines inside `content = { Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { ... } }` with explicit `contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)`.
- **No dismiss-only buttons** ("Cancel", "Done", "Got it", "Close" — sheets dismiss via swipe, scrim tap, or back) and **no `HorizontalDivider` above the bottom button**. Only show a CTA when the sheet has an actual action (save, apply, copy, open docs).
- For always-tall sheets with a pinned CTA, use a single full-width `ButtonDefaults.MediumContainerHeight` primary CTA pinned to the visible bottom edge with `graphicsLayer { translationY = -sheetState.offsetOrZero() }`:

```kotlin
val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) }
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ExpressiveSectionHeader + ExpressiveCardGroup sections
        }

        val ctaHeight = ButtonDefaults.MediumContainerHeight
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = -sheetState.offsetOrZero() }
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .windowInsetsPadding(
                    WindowInsets.navigationBars.exclude(WindowInsets.ime).union(WindowInsets(bottom = 12.dp))
                )
                .padding(top = 8.dp)
        ) {
            Button(
                onClick = onConfirm,
                enabled = canConfirm,
                shapes = ButtonDefaults.shapesFor(ctaHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                modifier = Modifier.fillMaxWidth().heightIn(min = ctaHeight)
            ) {
                if (isBusy) {
                    LoadingIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.primary)
                } else {
                    Text(text = ctaLabel, style = ButtonDefaults.textStyleFor(ctaHeight))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private fun SheetState.offsetOrZero(): Float =
    runCatching { requireOffset() }.getOrDefault(0f).coerceAtLeast(0f)
```

## 4. Spatial Spring Motion & Expressive Components (1.5.0)

Always use `val motionScheme = MaterialTheme.motionScheme`—prefer spatial springs over abrupt snaps or `tween`:

- **Movement, size, scale:** `motionScheme.fastSpatialSpec()` / `motionScheme.defaultSpatialSpec()`.
- **Opacity & color:** `motionScheme.fastEffectsSpec()` / `motionScheme.defaultEffectsSpec()`.
- **Section & form transitions:**
  - `AnimatedContent` with `(fadeIn(motionScheme.fastEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec())).using(SizeTransform(clip = false, sizeAnimationSpec = { _, _ -> motionScheme.defaultSpatialSpec() }))`
  - `AnimatedVisibility` with `expandVertically(motionScheme.defaultSpatialSpec()) + fadeIn(motionScheme.fastEffectsSpec())`
  - `Modifier.animateContentSize(animationSpec = motionScheme.defaultSpatialSpec())` on dynamic card groups.
- **Selectable chips (`FilterChip` / `ExpressiveTagChip`):**
  - Use `FilterChipDefaults.shapes(shape = RoundedCornerShape(16.dp), selectedShape = RoundedCornerShape(10.dp), pressedShape = RoundedCornerShape(8.dp))`, show `Icons.Filled.Check` as `leadingIcon` only when `selected` (so width animates on selection), and attach `Modifier.animateContentSize(motionScheme.fastSpatialSpec())`.
  - Inside a `FlowRow`, use `horizontalArrangement = Arrangement.spacedBy(8.dp)` and `verticalArrangement = Arrangement.spacedBy((-4).dp)` to offset `FilterChip`'s 48dp touch-target vertical margin and keep wrapped rows compact.
- **Connected toggle controls:** Use `ButtonGroup` + `ToggleButton` with `Modifier.weight(1f).animateWidth(interactionSource)` and `ButtonGroupDefaults.connectedLeadingButtonShapes()` / `connectedTrailingButtonShapes()` (never a plain `Row` of `RadioButton`s).
- **Buttons & loading:** Pass `shapes = ButtonDefaults.shapes()` / `shapesFor(height)` / `IconButtonDefaults.shapes()`, and use `LoadingIndicator` for busy/loading states.
