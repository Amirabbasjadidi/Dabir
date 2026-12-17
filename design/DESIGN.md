# Dabir design system

Generated with the ui-ux-pro-max skill (`--design-system "productivity task manager AI assistant calm"`,
variance 3, motion 3, density 5) and adapted for a bilingual RTL-first product. Every client (Android, web
app, admin panel) follows this file. The machine-readable tokens are in [`tokens.css`](tokens.css)
(web) and mirrored in `android/app/src/main/java/.../ui/theme/Theme.kt`.

## Direction

- **Style:** Minimalism / Swiss. Calm, content-first, lots of white space, one accent color. A secretary
  should feel quiet and reliable, not playful.
- **Primary hue:** teal (trust, calm, "done"). **Accent:** burnt orange, used only for "important" and
  persistent reminders, never for decoration.
- **No emoji as icons.** Web uses Lucide SVG icons (ISC), Android uses Material icons (Apache-2.0).
- **RTL first.** Persian is the default. Layouts use logical properties (`margin-inline-start`, Compose
  `start/end`). Direction-bearing icons (back, forward, send) are mirrored in RTL; clocks, checkmarks and
  media icons are not.

## Color tokens

All text/background pairs below meet WCAG AA (4.5:1 for body text, 3:1 for large text and icons).

| Token | Light | Dark | Use |
|---|---|---|---|
| `bg` | `#F7FAF9` | `#0B1513` | app background |
| `surface` | `#FFFFFF` | `#12201D` | cards, sheets |
| `surface-2` | `#EEF4F2` | `#1A2C28` | input fields, chips, hover |
| `text` | `#0F1F1C` | `#E6F0EE` | primary text |
| `text-muted` | `#4B5B58` | `#9FB3AE` | secondary text, captions |
| `border` | `#D5E0DD` | `#2A3D39` | dividers, outlines |
| `primary` | `#0F766E` | `#2DD4BF` | primary buttons, links, focus ring |
| `on-primary` | `#FFFFFF` | `#042F2E` | text on primary |
| `primary-soft` | `#CCFBF1` | `#134E4A` | selected states, user chat bubble |
| `on-primary-soft` | `#134E4A` | `#CCFBF1` | text on primary-soft |
| `accent` | `#C2410C` | `#FB923C` | important / persistent reminder |
| `danger` | `#B91C1C` | `#F87171` | delete, errors |
| `success` | `#15803D` | `#4ADE80` | done |
| `warning` | `#A16207` | `#FACC15` | overdue, HTTP-mode notices |

Theme modes: **light**, **dark**, **system** (default). The QR code is always black on white, even in dark
mode, with a 4-module quiet zone.

## Typography

- **Persian:** Vazirmatn (SIL OFL 1.1). **Latin:** Inter (SIL OFL 1.1) on the web; on Android the system Roboto,
  which Vazirmatn's Latin glyphs are derived from.
- Persian UI stack: `Vazirmatn, Inter, system-ui, sans-serif`. English UI stack:
  `Inter, Vazirmatn, system-ui, sans-serif` (Persian user content inside English UI still renders well).
- Fonts are self-hosted (Google Fonts may be unreachable from Iran).
- Scale (px / sp): caption 13, body 16, body-lg 18, title 20, headline 24, display 30. Line height 1.6 for
  Persian body text (taller glyphs), 1.5 for English. Weights 400 / 500 / 700 only.
- Persian UI shows Persian digits (۰–۹) and the Jalali calendar; English UI shows Latin digits and the
  Gregorian calendar by default (Jalali selectable).

## Spacing, shape, elevation

- Spacing scale: 4, 8, 12, 16, 24, 32, 48.
- Radius: 8 (chips, inputs), 12 (buttons), 16 (cards, sheets), full (FAB, avatar).
- Elevation: flat surfaces with a 1px `border`; only sheets and the FAB cast a soft shadow.
- Max content width on the web: 720px for the user app, 1080px for the admin panel.

## Touch and interaction

- Minimum touch target 48×48 dp/px, 8px between targets.
- The push-to-talk button is 72px, centered at the bottom, thumb-reachable.
- Every async action shows feedback within 100 ms (spinner or skeleton); destructive actions offer Undo
  (snackbar, 6 s) instead of a confirmation dialog.
- Visible focus ring: 2px `primary` outline, 2px offset. Never removed.

## Motion

- 150 ms for state changes, 200–250 ms for sheets and page transitions, ease-out on enter, faster exit.
- `prefers-reduced-motion` / Android "remove animations": no movement, only opacity.

## Components

- **Task row:** checkbox (48px target) · title · meta line (time in local calendar, category chip,
  recurrence icon, accent dot when important). Swipe or long-press for reschedule/delete on Android.
- **Confirmation card** (voice/photo): editable transcript at the top, list of proposed actions with
  toggles, then "Apply" (primary) and "Cancel".
- **Chat bubble:** user = `primary-soft`, assistant = `surface` with border; aligned to the inline end/start
  by direction.
- **Notice banner:** `warning` icon + text, used for "plain HTTP: live voice disabled" and Web Push limits.

## Anti-patterns (do not)

- Placeholder-only labels; errors only at the top of a form.
- Gray-on-gray text; raw hex values in components (always tokens).
- Horizontal scroll on 375 px wide screens; disabling zoom.
- Scaling the QR code with CSS or Compose; it is rendered at an integer number of pixels per module.

## Pre-delivery checklist

- [ ] Light and dark checked, both languages, RTL and LTR.
- [ ] Contrast 4.5:1 for text, 3:1 for icons.
- [ ] 48px targets, visible focus, labels on icon-only buttons.
- [ ] Reduced motion respected.
- [ ] Works at 375, 768, 1024, 1440 px.
