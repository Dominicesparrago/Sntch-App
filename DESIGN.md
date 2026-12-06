# SNTCH Emerald Liquid Interface

This is the product design system for the native Android application. The authoritative reference is
[`sntch-final-visual-design.html`](user-resources/design-references/sntch-final-visual-design.html),
copied from the user-provided Downloads file on 2026-12-03 (SHA-256
`20d9d24a7575c60b54c211cff38e570054e7e202de69f935baaabe74238e4f76`). It is newer than
[`SNTCH_Approved_Final.html`](user-resources/design-references/SNTCH_Approved_Final.html), which
remains unchanged as a historical reference. The final HTML defines appearance and interaction
character; native Compose screens, platform navigation, accessibility, and real data flows define the
production experience.

## Visual identity

SNTCH uses an Emerald Liquid Interface: calm, bright green surfaces with translucent glass layers,
soft light, rounded controls, and restrained aurora effects. The original SNTCH mascot is bundled
locally and remains the character for onboarding and empty states. The interface should feel clear
and reassuring in classrooms, including in bright rooms and with no internet connection.

| Token | Value | Use |
|---|---|---|
| Primary | `#10B981` | Main actions, selected states, progress |
| Strong primary | `#064E3B` | Deep green panels, emphasis, navigation |
| Soft primary | `#A7F3D0` | Quiet highlights and progress tracks |
| Surface | `#ECFDF5` | Main app canvas |
| Text | `#022C22` | Primary text and icons |
| Border | `#065F46` | Defined controls and separators |
| Danger | `#DC2626` | Errors and destructive actions |

Use white and translucent white as supporting glass surfaces. Keep text contrast high; never use
color alone to communicate a state. Include a text label and a recognizable icon or shape.

## Type, layout, and components

- Use Roboto Condensed for the interface, with clear weight and size changes between page titles,
  section headings, body copy, supporting labels, and numeric values. Keep code-like classroom IDs
  and transfer identifiers in a legible monospace face.
- Match the reference scale: logo 44 sp/700; page title 28 sp/700 at 1.15 line height; secondary
  heading 22 sp/700; row/input/button text 17 sp; supporting text 14 sp/400 at about 1.4 line height;
  and compact section labels 15 sp/700. Keep line lengths and scaling responsive.
- Follow the final reference’s compact mobile rhythm: 20 dp content insets, 14 dp screen gaps, a 12 dp
  dashboard top inset, 48 dp form controls, 50 dp action buttons, 56 dp list rows, 8 dp field corners,
  and 12–16 dp card corners. Scale spacing where system font scaling or a smaller viewport needs more
  room.
- Use 8 dp input/message corners, 10 dp segmented-choice corners, 12 dp control/button corners,
  16 dp list corners, 18 dp feature bands, and 24 dp sheets; use pill shapes only for chips and the
  floating dock.
- Use a mobile-first single-column layout, safe-area insets, scrollable content, and a floating
  bottom navigation dock for the primary role destinations. Do not render a simulated phone frame
  or status bar in the application.
- Use rounded cards and containers to group related content. Reserve stronger glass, glow, and
  aurora treatments for key surfaces so they do not compete with classroom content.
- Controls must have clear labels, visible focus, useful validation, and touch targets of at least
  44 dp. Forms must keep entered values when validation fails.
- Empty, loading, offline, pending, confirmed, and error states must explain what happened and the
  next useful action. Distinguish locally saved, awaiting sync, hardware-confirmed, and
  teacher-confirmed records.

## Motion and accessibility

Preserve the mascot splash choreography, onboarding and registration progress, spring response of
the navigation indicator, floating dock, bottom-sheet movement, button feedback, and subtle aurora
effects. Motion should respond to user actions, remain interruptible during rapid navigation, and
avoid delaying access to content. Respect Android's system reduced-motion setting by removing
decorative movement and shortening or removing transitions.

The final HTML defines 120/180/260/350 ms fast/normal/slow/emphasized durations and standard,
enter, exit, emphasized, and elastic curves (`cubic-bezier(.2,0,0,1)`,
`(.16,1,.3,1)`, `(.4,0,1,1)`, `(.2,.8,.2,1)`, and `(.34,1.3,.64,1)`). Its list entrance rises
14 px and fades over 460 ms, beginning after 100 ms with 70 ms staggering for at most eight items.
Compose maps these to dp and system-aware transitions; reduced motion must remove decorative
movement rather than merely shortening an otherwise essential action.

Support Android font scaling, screen readers, keyboard and switch access, adequate contrast, and
non-color state cues. Do not make timed motion the only way to understand a change. Keep the app's
core flows available offline, and bundle the mascot and required visual assets locally.

## Product boundaries

The HTML preview is a visual reference, not an application shell. Do not ship its role shortcuts,
reset controls, mock hardware switch, temporary credentials, simulated status bar, or phone frame.
Show hardware state only from the real protocol adapter, and label software simulations clearly.
Keep the hardware administrator's account and destinations separate from academic teacher and
student workflows. Do not show answer keys in student activity packages.

## Reference-to-native reconciliation

- The preview’s top-level phone frame, fake status bar, role shortcuts, reset button, and hardware
  switch are reference controls and are not part of the native product.
- Registration and sign-in use only the role-specific academic ID (teacher ID or student/school ID)
  with the local passcode. Do not collect, display, suggest, or accept a separate username. Keep
  legacy username and age columns only for database compatibility; never use them as login aliases.
- A local-profile unlock must not expose cached controller records from another identity. Until
  profile-scoped cache access is implemented, treat local-profile data isolation as unverified.
- The HTML’s development preview controls, hardware status, administrator diagnostics, successful AI
  drafts, and sample images are demonstrations. Native screens must use verified protocol data or
  identify unavailable states; never ship simulated success as a real device or service result.
- The preview’s sample images are not production assets, but this does not remove the separate
  product requirement for teacher-selected local question media. Production media must be included
  in a bounded, integrity-checked activity package and rendered from the verified offline copy.
- The final reference includes eleven question-editor examples and additional student, teacher,
  recovery, and error-state examples in its development panel. These are acceptance references for
  real native state, not permission to alter the established controller wire format or expose answer
  keys in student packages. Gate any authoring type the current hardware contract cannot transfer.
