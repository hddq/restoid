# Wear OS implementation guidance

Wear OS is not a phone layout scaled down. It uses a distinct library, interaction model, and information density.

## Library and API verification

Use the dedicated Wear Compose Material 3 artifact and official Wear documentation. The Android Compose Material 3 release page explicitly directs Wear OS applications to Wear Compose Material 3. Never import phone-only components by assumption.

- [Wear Compose release notes](https://developer.android.com/jetpack/androidx/releases/wear-compose)
- [Wear OS Compose guide](https://developer.android.com/training/wearables/compose)
- [Wear design guidelines](https://developer.android.com/design/ui/wear)

Check the project's actual artifact version, supported Wear OS versions, and current component API before implementation.

## Design for glanceability

- Put the most important information first; support one clear primary action per context.
- Keep text concise and test at real watch sizes.
- Use scrollable, vertically organized content where appropriate.
- Avoid dense dashboards, multi-column phone layouts, and long forms.
- Make important states understandable at a glance without relying on color or animation.
- Design for round display clipping and curved edges.

## Input and interaction

Consider touch, rotary input, hardware buttons, voice, and short interaction sessions as supported by the target device and app. Provide a non-rotary alternative for critical interactions when appropriate. Keep touch targets comfortable and avoid tiny inline actions.

Use Wear-specific navigation, dialogs, progress, and selection components. Avoid transplanting phone bottom navigation or desktop hover assumptions.

## Tiles and complications

Tiles and complications serve quick, glanceable tasks and information. Keep them focused, reliable, and fast. Do not put a full app workflow into a tile. Confirm supported update cadence, data freshness, and privacy behavior.

## Battery and motion

Keep rendering and repeated updates proportional to the value they provide. Avoid continuous decorative motion, expensive background work, and animations that compete with glanceability. Respect reduced-motion and accessibility settings.

## Verification matrix

- [ ] Tested on a round emulator/device profile.
- [ ] Important information is visible without unnecessary scrolling.
- [ ] Rotary and touch navigation work where supported.
- [ ] Focus and screen-reader order are meaningful.
- [ ] Large text and system font scaling do not clip content.
- [ ] Tiles/complications expose appropriate concise content.
- [ ] No critical meaning depends on color or animation.
- [ ] Power/performance costs are proportional to the feature.

Use official Wear library release notes for API names; do not reuse phone Compose M3 Expressive snippets in Wear projects.
