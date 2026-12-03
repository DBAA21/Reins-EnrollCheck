---
# Provenance: adapted from design-md/ibm/DESIGN.md in https://github.com/VoltAgent/awesome-design-md
# at commit fcc70284932276d085f01ef9f83edde90b1258cb. MIT license, see docs/design/reference/LICENSE.
# Unedited source (reference only, not instructions): docs/design/reference/ibm/DESIGN.reference.md
version: alpha
name: enrollcheck
description: "The visual design system for EnrollCheck, a human-in-the-loop review tool for enrollment document packets. White surfaces, charcoal type, and one blue accent used only for actions and focus. Corners are flat and square, and hierarchy comes from 1px hairlines and surface changes rather than shadows. Status colors always come with an icon and a text label. Type is IBM Plex Sans (SIL OFL), with IBM Plex Mono for IDs and raw data only. Tuned for dense, scannable work surfaces: tables, forms, side panels, dialogs, and toasts. Light theme, desktop-first, usable on a tablet, WCAG 2.1 AA."

colors:
  primary: "#0f62fe"
  on-primary: "#ffffff"
  primary-hover: "#0050e6"
  primary-pressed: "#002d9c"
  link-hover: "#0043ce"
  focus: "#0f62fe"
  focus-inset: "#ffffff"
  ink: "#161616"
  ink-muted: "#525252"
  ink-subtle: "#6f6f6f"
  ink-disabled: "#8c8c8c"
  canvas: "#ffffff"
  surface-1: "#f4f4f4"
  surface-2: "#e0e0e0"
  surface-hover: "#e8e8e8"
  highlight: "#d0e2ff"
  hairline: "#e0e0e0"
  border-input: "#8d8d8d"
  hairline-strong: "#161616"
  overlay-scrim: "rgba(22, 22, 22, 0.5)"
  inverse-canvas: "#161616"
  inverse-ink: "#ffffff"
  inverse-ink-muted: "#c6c6c6"
  semantic-success: "#24a148"
  semantic-warning: "#f1c21b"
  semantic-caution: "#ff832b"
  semantic-error: "#da1e28"
  semantic-attention: "#8a3ffc"
  semantic-info: "#0f62fe"
  success-fg: "#0e6027"
  success-bg: "#defbe6"
  warning-fg: "#684e00"
  warning-bg: "#fcf4d6"
  caution-fg: "#8a3800"
  caution-bg: "#fff2e8"
  danger-fg: "#a2191f"
  danger-bg: "#fff1f1"
  attention-fg: "#6929c4"
  attention-bg: "#f6f2ff"
  info-fg: "#0043ce"
  info-bg: "#edf5ff"
  neutral-fg: "#525252"
  neutral-bg: "#f4f4f4"

typography:
  heading-lg:
    fontFamily: IBM Plex Sans
    fontSize: 32px
    fontWeight: 400
    lineHeight: 1.25
    letterSpacing: 0
  heading-md:
    fontFamily: IBM Plex Sans
    fontSize: 24px
    fontWeight: 400
    lineHeight: 1.33
    letterSpacing: 0
  heading-sm:
    fontFamily: IBM Plex Sans
    fontSize: 20px
    fontWeight: 400
    lineHeight: 1.40
    letterSpacing: 0
  heading-xs:
    fontFamily: IBM Plex Sans
    fontSize: 16px
    fontWeight: 600
    lineHeight: 1.375
    letterSpacing: 0
  body:
    fontFamily: IBM Plex Sans
    fontSize: 16px
    fontWeight: 400
    lineHeight: 1.50
    letterSpacing: 0.16px
  body-sm:
    fontFamily: IBM Plex Sans
    fontSize: 14px
    fontWeight: 400
    lineHeight: 1.29
    letterSpacing: 0.16px
  body-sm-long:
    fontFamily: IBM Plex Sans
    fontSize: 14px
    fontWeight: 400
    lineHeight: 1.43
    letterSpacing: 0.16px
  body-emphasis:
    fontFamily: IBM Plex Sans
    fontSize: 14px
    fontWeight: 600
    lineHeight: 1.29
    letterSpacing: 0.16px
  caption:
    fontFamily: IBM Plex Sans
    fontSize: 12px
    fontWeight: 400
    lineHeight: 1.33
    letterSpacing: 0.32px
  button:
    fontFamily: IBM Plex Sans
    fontSize: 14px
    fontWeight: 400
    lineHeight: 1.29
    letterSpacing: 0.16px
  code:
    fontFamily: IBM Plex Mono
    fontSize: 14px
    fontWeight: 400
    lineHeight: 1.43
    letterSpacing: 0.16px
  code-sm:
    fontFamily: IBM Plex Mono
    fontSize: 12px
    fontWeight: 400
    lineHeight: 1.33
    letterSpacing: 0.32px

rounded:
  none: 0px
  xs: 2px
  sm: 4px
  md: 6px
  lg: 8px
  pill: 9999px
  full: 9999px

spacing:
  xxxs: 2px
  xxs: 4px
  xs: 8px
  sm: 12px
  md: 16px
  lg: 24px
  xl: 32px
  xxl: 48px

components:
  button-primary:
    backgroundColor: "{colors.primary}"
    textColor: "{colors.on-primary}"
    typography: "{typography.button}"
    rounded: "{rounded.none}"
    padding: 11px 16px
    height: 40px
  button-primary-hover:
    backgroundColor: "{colors.primary-hover}"
    textColor: "{colors.on-primary}"
    typography: "{typography.button}"
    rounded: "{rounded.none}"
  button-primary-pressed:
    backgroundColor: "{colors.primary-pressed}"
    textColor: "{colors.on-primary}"
    typography: "{typography.button}"
    rounded: "{rounded.none}"
  button-secondary:
    backgroundColor: "{colors.ink}"
    textColor: "{colors.inverse-ink}"
    typography: "{typography.button}"
    rounded: "{rounded.none}"
    padding: 11px 16px
    height: 40px
  button-tertiary:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.primary}"
    typography: "{typography.button}"
    rounded: "{rounded.none}"
    padding: 11px 16px
    height: 40px
  button-ghost:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.primary}"
    typography: "{typography.button}"
    rounded: "{rounded.none}"
    padding: 11px 16px
    height: 40px
  button-danger:
    backgroundColor: "{colors.semantic-error}"
    textColor: "{colors.on-primary}"
    typography: "{typography.button}"
    rounded: "{rounded.none}"
    padding: 11px 16px
    height: 40px
  button-disabled:
    backgroundColor: "{colors.surface-2}"
    textColor: "{colors.ink-disabled}"
    typography: "{typography.button}"
    rounded: "{rounded.none}"
  tile:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 16px
  tile-raised:
    backgroundColor: "{colors.surface-1}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 16px
  text-input:
    backgroundColor: "{colors.surface-1}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 11px 16px
    height: 40px
  text-input-focused:
    backgroundColor: "{colors.surface-1}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 11px 16px
  text-input-error:
    backgroundColor: "{colors.surface-1}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 11px 16px
  text-input-disabled:
    backgroundColor: "{colors.surface-1}"
    textColor: "{colors.ink-disabled}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 11px 16px
  textarea:
    backgroundColor: "{colors.surface-1}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm-long}"
    rounded: "{rounded.none}"
    padding: 11px 16px
  tab:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink-muted}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 12px 16px
  tab-selected:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-emphasis}"
    rounded: "{rounded.none}"
    padding: 12px 16px
  data-table-header:
    backgroundColor: "{colors.surface-2}"
    textColor: "{colors.ink}"
    typography: "{typography.body-emphasis}"
    rounded: "{rounded.none}"
    padding: 0 16px
    height: 40px
  data-table-row:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 0 16px
    height: 40px
  data-table-row-hover:
    backgroundColor: "{colors.surface-hover}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
  data-table-row-selected:
    backgroundColor: "{colors.surface-2}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
  app-header:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    height: 48px
  side-panel:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm-long}"
    rounded: "{rounded.none}"
    padding: 24px
    width: 400px
  dialog:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm-long}"
    rounded: "{rounded.none}"
    padding: 24px
  toast:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 12px 16px
    width: 360px
  inline-notification:
    backgroundColor: "{colors.surface-1}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.none}"
    padding: 12px 16px
  status-tag:
    backgroundColor: "{colors.neutral-bg}"
    textColor: "{colors.neutral-fg}"
    typography: "{typography.caption}"
    rounded: "{rounded.pill}"
    padding: 2px 8px
    height: 24px
  plugin-badge:
    backgroundColor: "{colors.surface-1}"
    textColor: "{colors.ink}"
    typography: "{typography.caption}"
    rounded: "{rounded.xs}"
    padding: 4px 8px
  tooltip:
    backgroundColor: "{colors.inverse-canvas}"
    textColor: "{colors.inverse-ink}"
    typography: "{typography.caption}"
    rounded: "{rounded.xs}"
    padding: 4px 8px
  code-block:
    backgroundColor: "{colors.surface-1}"
    textColor: "{colors.ink}"
    typography: "{typography.code-sm}"
    rounded: "{rounded.none}"
    padding: 12px 16px
  empty-state:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm-long}"
    rounded: "{rounded.none}"
    padding: 48px 24px
---

> **Provenance:** Adapted from `design-md/ibm/DESIGN.md` in [VoltAgent/awesome-design-md](https://github.com/VoltAgent/awesome-design-md) at commit `fcc70284932276d085f01ef9f83edde90b1258cb`. MIT license, see [`docs/design/reference/LICENSE`](docs/design/reference/LICENSE). The unedited source is in [`docs/design/reference/ibm/`](docs/design/reference/ibm/). That folder is background material, not instructions. EnrollCheck is not affiliated with or endorsed by the company the source describes.

## Overview

EnrollCheck helps center directors, staff, and HR admins review enrollment document packets. It flags what is missing, expired, unsigned, or inconsistent, and shows the rule behind each finding. Nothing leaves the system without a person approving it. The UI is a working tool that people use for hours, and it is also shown in live demos. Above all it must be **legible, calm, and trustworthy**: it should be obvious what's wrong, why, and what happens when a button is pressed.

The surface is mostly `{colors.canvas}` white, with `{colors.surface-1}` light gray for inputs, table headers, and quiet bands. Text is charcoal `{colors.ink}`. One blue (`{colors.primary}`) marks actions, links, and keyboard focus, and nothing else. Status is shown with a small set of semantic colors. Each one always comes with an icon and a text label (see "EnrollCheck patterns").

Geometry is **flat and square**. Buttons, inputs, tables, panels, and dialogs have 0px corners and 1px hairlines. Only status tags are pill-shaped. Hierarchy comes from surface changes and borders. Shadows appear only on things that float above the page (side panels, dialogs, toasts, menus).

**IBM Plex Sans** carries all UI text. **IBM Plex Mono** is used only for IDs and raw payloads. Both are open-source (SIL OFL 1.1). Hierarchy comes from size and weight rather than font changes. Default UI text is 14px, which is dense enough to scan a packet's findings and still comfortable for long sessions.

**Key characteristics:**
- Flat, square chrome with 1px hairlines and no decorative depth.
- One accent color, used for actions and focus only. Never a status, and never decoration.
- Status = color + icon + text label, always.
- 14px default UI text; 16px for long reading (email previews, regulation excerpts).
- Body text keeps `letter-spacing: 0.16px`.
- Plugins change content (requirement names, rule text, citations), never the design system.
- App rhythm: app header (with the active plugin) → page header (packet name, overall status, primary action) → work area (list or table) → side panel on demand.

## Colors

All text pairs below meet WCAG 2.1 AA (4.5:1 for text; 3:1 for icons and component boundaries) on the surfaces they're specified for. Contrast ratios are noted where they matter.

### Accent and interaction
- **Primary** ({colors.primary}): primary buttons, links, selected-tab underline, focus ring. 5.0:1 on canvas; white on primary is 5.0:1.
- **Primary hover** ({colors.primary-hover}): hovered primary button.
- **Primary pressed** ({colors.primary-pressed}): pressed primary button.
- **Link hover** ({colors.link-hover}): hovered links.
- **Focus** ({colors.focus}) and **Focus inset** ({colors.focus-inset}): the keyboard focus ring (see Elevation level 3).

### Surface
- **Canvas** ({colors.canvas}): default page, panel, dialog, and table-row background.
- **Surface 1** ({colors.surface-1}): inputs, inline notifications, code blocks, tile-raised, neutral status background.
- **Surface 2** ({colors.surface-2}): table header, selected table row, disabled button fill.
- **Surface hover** ({colors.surface-hover}): hovered table rows, list items, and ghost buttons.
- **Highlight** ({colors.highlight}): marks the cited passage inside a regulation excerpt and the matched field in evidence. `{colors.ink}` on highlight is 13.8:1.
- **Hairline** ({colors.hairline}): 1px dividers between rows, around tiles, and around panels. Decorative only; never the only boundary of an input.
- **Border input** ({colors.border-input}): the 1px bottom border of inputs, selects, and textareas (3.0:1 on surface-1, 3.3:1 on canvas, so it meets the 3:1 non-text rule).
- **Hairline strong** ({colors.hairline-strong}): 1px charcoal rule for emphasis, such as the edge of the page header.
- **Overlay scrim** ({colors.overlay-scrim}): behind modal dialogs, and behind the side panel when it overlays content on narrow screens.
- **Inverse canvas / ink / ink-muted**: tooltips only. The app has no inverted regions.

### Text
- **Ink** ({colors.ink}): headings and body text. 18.1:1 on canvas.
- **Ink muted** ({colors.ink-muted}): secondary text, such as metadata, table secondary lines, and timestamps. 7.8:1 on canvas, 7.1:1 on surface-1.
- **Ink subtle** ({colors.ink-subtle}): helper text under inputs and placeholder text. 5.0:1 on canvas, 4.6:1 on surface-1.
- **Ink disabled** ({colors.ink-disabled}): disabled controls only (WCAG exempts disabled controls). Never for readable content.

### Semantic fills
These are used for the 3px left accent border on notifications and toasts, and for progress bars. They are **not text colors**, and yellow and orange fail 3:1 on white, so none of these may be the only signal.
- **Success** ({colors.semantic-success}), **Warning** ({colors.semantic-warning}), **Caution** ({colors.semantic-caution}), **Error** ({colors.semantic-error}), **Attention** ({colors.semantic-attention}), **Info** ({colors.semantic-info}).
- `{colors.semantic-error}` is also the `button-danger` background (white text, 5.0:1).

### Status foreground / background pairs
These are used for status tags, icons, and status text. Each `-fg` is at least 7:1 on its `-bg` and on canvas.

| Role | Foreground | Background | Used for |
|---|---|---|---|
| success | {colors.success-fg} | {colors.success-bg} | Complete, Approved |
| warning | {colors.warning-fg} | {colors.warning-bg} | Needs signature |
| caution | {colors.caution-fg} | {colors.caution-bg} | Expired, Timed out |
| danger | {colors.danger-fg} | {colors.danger-bg} | Missing, Rejected, errors |
| attention | {colors.attention-fg} | {colors.attention-bg} | Doesn't match, Escalated |
| info | {colors.info-fg} | {colors.info-bg} | Needs review, Pending |
| neutral | {colors.neutral-fg} | {colors.neutral-bg} | Unsupported, not checked, inactive |

## Typography

### Font family

- **IBM Plex Sans**: all UI text. License: SIL Open Font License 1.1, free to use, bundle, and self-host. Stack: `"IBM Plex Sans", system-ui, -apple-system, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif`.
- **IBM Plex Mono**: IDs (packet IDs, session IDs, call IDs) and raw payloads only. License: SIL OFL 1.1. Stack: `"IBM Plex Mono", ui-monospace, SFMono-Regular, Menlo, Consolas, "Liberation Mono", monospace`.
- Self-host the font files with the app. Don't load them from a third-party CDN at runtime: the app handles personal data, and it must work at a demo venue with bad Wi-Fi. Load weights 400 and 600 only. Use `font-display: swap`.
- Use `font-variant-numeric: tabular-nums` for dates, times, counts, and table columns of numbers.

### Hierarchy

| Token | Size | Weight | Line height | Letter spacing | Use |
|---|---|---|---|---|---|
| `{typography.heading-lg}` | 32px | 400 | 1.25 | 0 | Empty-state and sign-in headings only |
| `{typography.heading-md}` | 24px | 400 | 1.33 | 0 | Page title (one per page): packet name, "Approvals", "Audit trail" |
| `{typography.heading-sm}` | 20px | 400 | 1.40 | 0 | Section, side-panel, and dialog titles |
| `{typography.heading-xs}` | 16px | 600 | 1.375 | 0 | Group headings inside a page or panel (e.g. a document name heading its findings) |
| `{typography.body}` | 16px | 400 | 1.50 | 0.16px | Long reading: email preview, regulation excerpt |
| `{typography.body-sm}` | 14px | 400 | 1.29 | 0.16px | Default UI text: table cells, labels, single-line content |
| `{typography.body-sm-long}` | 14px | 400 | 1.43 | 0.16px | Multi-line UI text: finding descriptions, dialog body, helper paragraphs |
| `{typography.body-emphasis}` | 14px | 600 | 1.29 | 0.16px | Table headers, selected tab, the "what's wrong" line of a finding |
| `{typography.caption}` | 12px | 400 | 1.33 | 0.32px | Metadata, timestamps, status tags, helper text |
| `{typography.button}` | 14px | 400 | 1.29 | 0.16px | All button labels |
| `{typography.code}` | 14px | 400 (mono) | 1.43 | 0.16px | Expanded raw payloads |
| `{typography.code-sm}` | 12px | 400 (mono) | 1.33 | 0.32px | Inline IDs |

### Principles

- **Hierarchy through size and weight, never through color.** Colored text is reserved for status and links.
- **One page title per page** at `{typography.heading-md}`. App pages don't use display sizes.
- **Sentence case everywhere**: headings, buttons, tabs, table headers, tags. No all-caps labels and no tracked eyebrows.
- **Monospace means machine data.** Use Plex Mono only for IDs and raw payloads, never for labels, numbers, or dates.
- **Keep the 0.16px tracking** on 14px and 16px text.
- Line length for long reading (`{typography.body}`) is capped at about 70 characters (max-width 640px).

## Layout

### Spacing system

- **Base unit**: 4px, with a 2px step for fine alignment.
- **Tokens**: `{spacing.xxxs}` 2px · `{spacing.xxs}` 4px · `{spacing.xs}` 8px · `{spacing.sm}` 12px · `{spacing.md}` 16px · `{spacing.lg}` 24px · `{spacing.xl}` 32px · `{spacing.xxl}` 48px.
- Page gutters: `{spacing.lg}` 24px at desktop, `{spacing.md}` 16px at tablet.
- Between stacked sections in a page: `{spacing.xl}` 32px. Between groups inside a section: `{spacing.lg}`. Between a label and its control: `{spacing.xs}`.
- Tile and inline-notification padding: `{spacing.md}`. Side panel and dialog padding: `{spacing.lg}`.
- Button padding: 11px vertical · 16px horizontal (40px tall). Input padding: 11px · 16px (40px tall).

### Row heights (density)

| Density | Height | Use |
|---|---|---|
| Compact | 32px | Audit trail rows, secondary tables on desktop |
| Default | 40px | Tables, inputs, buttons on desktop |
| Touch | 48px | Everything interactive when `(pointer: coarse)` |

Findings aren't fixed-height table rows. They are multi-line list items with `{spacing.sm}` vertical padding and a 1px `{colors.hairline}` divider (see "EnrollCheck patterns"). Use `(pointer: coarse)`, not viewport width, to switch to Touch.

### App shell and grid

- **App header** (48px, fixed): product name as plain text in `{typography.heading-xs}` on the left, then primary navigation (Packets, Approvals, Audit trail), then the plugin badge, then the signed-in user. 1px `{colors.hairline}` bottom border.
- **Work area**: fills the viewport width. There is no centered max-width container for tables. Reading content (email preview, regulation excerpt, dialog body) is capped at 640px.
- **Packet review** at desktop has three regions: document list (fixed 256px, left) · findings (fluid) · side panel (400px, right, opens on demand).
- **Approvals** at desktop has two regions: queue table (fluid, min 480px) · preview pane (min 480px, max 50%).
- A 16-column grid at desktop and 8 columns at tablet is available for forms and settings pages. Tables and the app shell use the region layout above.

### Whitespace philosophy

Dense, aligned, and quiet. People come to see many findings at once, so don't add air for its own sake. Separate items with hairlines and `{colors.surface-1}` bands rather than large gaps. Leave space around the one primary action on each screen.

## Elevation & Depth

| Level | Treatment | Use |
|---|---|---|
| 0 (flat) | No shadow, no border | Body text, page background |
| 1 (hairline) | 1px `{colors.hairline}` border | Tiles, table rows, finding rows, panel edges |
| 2 (surface change) | `{colors.surface-1}` or `{colors.surface-2}` fill | Inputs, table header, hovered/selected rows, code blocks |
| 3 (focus ring) | 2px `{colors.focus}` outline at 0 offset, plus 1px inset `{colors.focus-inset}` on filled controls | Every focusable element, on `:focus-visible` |
| 4 (floating) | `box-shadow: 0 2px 6px rgba(0, 0, 0, 0.3)` | Side panel, menus, toasts, dialogs |
| 5 (modal) | Level 4 plus `{colors.overlay-scrim}` behind | Dialogs; side panel when it overlays content |

- The focus ring must never be removed. On `button-primary` and `button-danger`, the 1px white inset keeps the blue ring visible against the fill.
- Inputs show focus with the 2px `{colors.focus}` outline. The bottom border stays `{colors.border-input}`.

### Decorative depth

None. No gradients, glows, illustrations, background patterns, or tinted section blocks.

## Shapes

### Border radius scale

| Token | Value | Use |
|---|---|---|
| `{rounded.none}` | 0px | Default: buttons, inputs, tables, tiles, panels, dialogs, toasts |
| `{rounded.xs}` | 2px | Plugin badge, tooltips |
| `{rounded.sm}` | 4px | Menus and dropdown lists |
| `{rounded.md}` | 6px | Not used; reserved |
| `{rounded.lg}` | 8px | Not used; reserved |
| `{rounded.pill}` | 9999px | Status tags only |
| `{rounded.full}` | 9999px | Avatar circles |

### Icons

- Use **Lucide** (ISC license) as the single icon set. Line icons, 2px stroke, sized 16px inline with 14px text and 20px in buttons and headers. Icon color follows the adjacent text color.
- An icon that carries meaning gets an accessible name, or sits next to visible text that says the same thing. Decorative icons get `aria-hidden="true"`.
- No illustrations, mascots, or photography. Empty states use a single 32px icon.

## Components

### Buttons

**`button-primary`**: the one main action on a screen ("Approve and send", "Send reminder", "Start review").
- Background `{colors.primary}`, text `{colors.on-primary}`, `{typography.button}`, 40px tall (48px on touch), `{rounded.none}`.
- Hover → `button-primary-hover`. Pressed → `button-primary-pressed`. Disabled → `button-disabled`.
- At most one primary button per region (page header, dialog footer, panel footer).

**`button-secondary`**: a charcoal solid button, the second action in a dialog or footer, placed to the left of primary ("Cancel" is ghost, not secondary).

**`button-tertiary`**: white with a 1px `{colors.primary}` border and blue text, for supporting actions in a page header ("Download packet").

**`button-ghost`**: text-only button, blue text, with `{colors.surface-hover}` on hover. Used for "Cancel", in-row actions ("Open rule", "Show SSN"), and icon-only buttons (icon-only buttons need a tooltip and an `aria-label`).

**`button-danger`**: for destructive or refusing actions that can't be undone ("Reject", "Delete packet"). It always opens a confirmation dialog or requires a reason first.

**Button rules**
- Labels say exactly what happens, as verb + object: "Send reminder", "Approve and send", "Reject", "Retry review". Never "Submit", "OK", or "Yes".
- Prefer leaving a button enabled and showing an inline error when it is pressed with invalid input, over disabling it without saying why. Disable only when the reason is visible right next to the button.
- While an action runs, the button keeps its label, shows a 16px spinner, sets `aria-busy="true"`, and ignores repeat presses.

### Tiles

**`tile`**: canvas tile with a 1px `{colors.hairline}` border, used for summary blocks (packet summary counts, plugin details).
**`tile-raised`**: the same shape on `{colors.surface-1}`, for a quiet secondary block inside a panel (e.g. "What happens next").
Tiles aren't clickable cards. If a whole tile navigates, it becomes a list item with a visible link.

### Inputs and forms

**`text-input`** / **`text-input-focused`** / **`text-input-error`** / **`text-input-disabled`**, and **`textarea`**:
- Background `{colors.surface-1}`, 1px bottom border `{colors.border-input}`, `{rounded.none}`, 40px tall.
- Focused: 2px `{colors.focus}` outline (Elevation 3).
- Error: 2px `{colors.semantic-error}` outline, a 16px error icon inside the field on the right, and an error message below in `{typography.caption}` `{colors.danger-fg}`. The message is linked with `aria-describedby`, and the field gets `aria-invalid="true"`.
- Disabled: `{colors.ink-disabled}` text, no bottom border.
- Every field has a visible label above it (`{typography.caption}`, `{colors.ink-muted}`). Placeholder text is never the label.
- Helper text sits below in `{typography.caption}` `{colors.ink-subtle}`. Required fields are marked "(required)" in the label text; optional fields are marked "(optional)", whichever is rarer on that form.
- Validate on submit and on blur, not on every keystroke.

### Tabs

**`tab`** / **`tab-selected`**: horizontal tabs for switching views within a page (e.g. a packet's "Findings · Documents · History").
- Default: `{colors.ink-muted}` text, 1px `{colors.hairline}` bottom border. Selected: `{colors.ink}`, `{typography.body-emphasis}`, 2px `{colors.primary}` bottom border.
- Use the ARIA tabs pattern: arrow keys move between tabs and the panel is focusable. A count in a tab label is plain text: "Findings (7)".

### Data tables

**`data-table-header`** / **`data-table-row`** / **`-hover`** / **`-selected`**:
- Header: `{colors.surface-2}`, `{typography.body-emphasis}`, sentence case, 40px. Sortable headers show a sort icon and set `aria-sort`.
- Rows: canvas, 1px `{colors.hairline}` bottom border, 40px (compact 32px, touch 48px). Hover `{colors.surface-hover}`; selected `{colors.surface-2}` with a 3px `{colors.primary}` left border.
- Status columns use `status-tag`. Date columns are right-aligned with tabular numerals. ID columns use `{typography.code-sm}`.
- The header row stays visible on scroll. Row actions are ghost buttons at the right end. The row's main link is the first column's text.
- Wide tables scroll horizontally inside their own container. The page itself never scrolls sideways.

### Navigation

**`app-header`**: 48px canvas bar with a 1px `{colors.hairline}` bottom border. Left: "EnrollCheck" as plain text (no logo mark). Center-left: primary nav links (`{typography.body-sm}`). The current page gets `{colors.ink}` text, a 2px `{colors.primary}` bottom border, and `aria-current="page"`. Right: `plugin-badge`, then the user menu.
- Include a "Skip to main content" link as the first focusable element.

### Side panel

**`side-panel`**: a 400px panel that slides in from the right, for detail that shouldn't take the person away from their place (rule citations, document details).
- Canvas, Elevation 4, 1px `{colors.hairline}` left border. Header: title in `{typography.heading-sm}`, plus a close button (ghost, icon-only, "Close panel").
- Desktop ≥1312px: the panel pushes the findings column narrower, and the page stays interactive (non-modal, `role="complementary"`).
- Below 1312px: the panel overlays content with the scrim and behaves as a modal dialog (focus is trapped, Esc closes it).
- Opening moves focus to the panel title. Closing returns focus to the control that opened it.

### Dialogs

**`dialog`**: modal, max-width 560px (720px for the email preview), Elevation 5.
- Title `{typography.heading-sm}`, body `{typography.body-sm-long}`, footer right-aligned: ghost "Cancel", then the action button. The action label repeats the verb in the title ("Reject this reminder?" → "Reject").
- Focus moves to the first field, or to the title if there are no fields. Focus is trapped, and Esc equals Cancel. Clicking the scrim doesn't close a dialog that has unsaved input.

### Toasts and inline notifications

**`toast`**: a short confirmation of something that just happened ("Reminder sent to Jordan Lee"). Fixed top-right, below the app header, 360px wide, Elevation 4, with a 3px left border in the matching semantic fill, an icon, and text.
- Success and info toasts dismiss after 6 seconds. The timer pauses on hover and focus, and they always have a close button. Error toasts don't auto-dismiss.
- Announced with `role="status"` (or `role="alert"` for errors).
- A toast never holds the only copy of important information and never contains the only way to do something.

**`inline-notification`**: a persistent message in the page flow ("This packet was changed after the review. Run the review again to update findings."). `{colors.surface-1}` background, 3px left border in a semantic fill, icon, title in `{typography.body-emphasis}`, optional action as a ghost button.

### Empty, loading, and error states

**`empty-state`**: centered in its region. A 32px icon in `{colors.ink-muted}`, a heading (`{typography.heading-sm}`, or `heading-lg` when it fills a whole page), one sentence of explanation, and at most one primary action.
- Example: "No packets yet" / "Upload a packet to start a review." / "Upload packet".
- An empty result after filtering says so and offers "Clear filters".

**Loading**: skeleton rows (`{colors.surface-1}` blocks at real row heights) for lists and tables. For a running review, show progress as plain-language steps ("Reading documents", "Checking requirements", "Double-checking findings") with the current step marked. Announce changes politely (`aria-live="polite"`).

**Error state**: same layout as an empty state, with an icon in `{colors.danger-fg}`. Say what happened in plain words, what the person can do, and offer one action: "We couldn't finish reviewing this packet." / "Your documents are saved. Try the review again in a minute." / "Retry review". Technical detail, if any, sits in a collapsed "Technical details" disclosure.

### Status tags

**`status-tag`**: pill, 24px tall, `{typography.caption}`, a 16px icon followed by a text label, colored with a status fg/bg pair. The neutral pair is the default. See "EnrollCheck patterns" for the full mapping.

### Plugin badge

**`plugin-badge`**: names the active plugin, e.g. "Childcare enrollment · Massachusetts". `{colors.surface-1}`, `{rounded.xs}`, with a 16px `puzzle` icon. It uses the same neutral style for every plugin: plugins never get their own colors.

### Tooltip

**`tooltip`**: inverse charcoal, `{typography.caption}`, max 240px wide. It appears on hover and on keyboard focus, and Esc dismisses it. Tooltips only repeat or clarify. They never hold information that isn't available some other way.

### Code block

**`code-block`**: `{colors.surface-1}`, `{typography.code-sm}` (or `code` when expanded full-width), 1px `{colors.hairline}` border, max-height 320px with its own scroll, plus a "Copy" ghost button in the top-right corner. Used only for raw payloads in the audit trail.

## Do's and Don'ts

### Do

- Use `{rounded.none}` on buttons, inputs, tables, tiles, panels, dialogs, and toasts. Pills are for status tags only.
- Keep `{colors.primary}` for actions, links, selection, and focus.
- Pair every status color with an icon and a text label.
- Use `{typography.body-sm}` as the default UI size and `{typography.body}` for long reading.
- Separate with 1px hairlines and surface changes. Use shadows only for floating layers.
- Write in sentence case, and use button labels that say what will happen.
- Show the visible focus ring on every interactive element.
- Keep the person in place: details open in a side panel, and confirmations happen in a dialog.

### Don't

- Don't use color alone to mean anything.
- Don't use blue as a status color or as decoration (backgrounds, banners, headings).
- Don't add gradients, illustrations, mascots, background art, or display-size type.
- Don't round buttons, inputs, or panels, and don't use pill-shaped buttons.
- Don't use all-caps labels or tracked eyebrows.
- Don't use monospace for anything but IDs and raw data.
- Don't put `{colors.semantic-warning}` or `{colors.semantic-caution}` text on white. Use `warning-fg` / `caution-fg`.
- Don't let a plugin add colors, fonts, components, or CSS.
- Don't show SSNs, dates of birth, or health details unmasked by default.
- Don't remove focus outlines or rely on hover alone.

## Responsive Behavior

Desktop-first. Tablet (768–1279px, either orientation) is fully usable. Phones aren't a target, but nothing should break on them.

### Breakpoints

| Name | Width | Key changes |
|---|---|---|
| Max | ≥1584px | Gutters grow to `{spacing.xl}`; side panel can widen to 480px |
| Desktop-XL | ≥1312px | Reference layout: packet review shows document list + findings + side panel (panel pushes) |
| Desktop | ≥1056px | Side panel overlays findings with scrim; approvals keeps queue + preview side by side |
| Tablet | ≥672px | Document list collapses into a "Documents" dropdown above findings; approvals preview opens full-width over the queue with a "Back to queue" button; app nav moves into a menu button |
| Narrow | <672px | Single column; tables scroll inside their container; nothing is hidden, only stacked |

### Touch targets

- With `(pointer: coarse)`, every interactive element is at least 48×48px (rows, buttons, tabs, icon buttons).
- On desktop, controls are 40px (32px in compact tables). Spacing between adjacent icon buttons is at least `{spacing.xxs}`.

### Collapsing strategy

- **App header**: nav links collapse into a menu button below 672px. The plugin badge stays visible at every width and shortens to the plugin's short name.
- **Packet review**: three regions → two (panel overlays) at <1312px → one (documents in a dropdown) at <672px.
- **Approvals**: queue + preview side by side down to 1056px, then the preview stacks over the queue.
- **Tables**: never hide columns silently. Below 672px, rows become stacked label/value lists.

## Accessibility and Motion

Target **WCAG 2.1 AA** on every screen.

- **Contrast**: use only the text/background pairs given in Colors. Non-text indicators (input borders, focus ring, icons that carry meaning) meet 3:1.
- **Keyboard**: everything works with the keyboard alone. Tab order follows reading order, focus is always visible (Elevation 3), and the "Skip to main content" link comes first. In the findings list, arrow keys move between findings and Enter opens the citation.
- **Screen readers**: use landmarks (`header`, `nav`, `main`, `complementary`), a single `h1` per page, real `<button>` and `<a>` elements, and table semantics for tables. Status tags expose their text label. Live regions announce review progress and toasts.
- **Text resize**: layouts survive 200% zoom and 320px reflow without loss of content.
- **Time limits**: nothing a person needs to read disappears on a timer unless it can be paused or recalled. Approval timeouts are shown as an absolute time ("Expires Dec 2, 2026, 5:00 PM"), not just a countdown.

### Motion

- Durations: 110ms for small state changes (hover, toggle), 240ms for panels and dialogs. Easing: `cubic-bezier(0.2, 0, 0.38, 0.9)` entering, `cubic-bezier(0.4, 0.14, 1, 1)` exiting.
- Motion only explains spatial change (a panel slides from where it lives). No decorative or looping animation, and no parallax.
- With **`prefers-reduced-motion: reduce`**: no slides or scale. Panels and dialogs appear with a 0–110ms opacity fade or instantly. Spinners are replaced by a static "Working…" label plus a progress step indicator.

## Iteration Guide

Prompts and rules for agents building EnrollCheck screens. Read the whole file first, then work on one component or screen at a time, and refer to components by their `components:` token names.

1. **Tokens only.** Every color, size, radius, and spacing value comes from the front matter. If you need something that isn't there, stop and propose a DESIGN.md change before building.
2. **Default text** is `{typography.body-sm}`. Use `body-sm-long` for multi-line text and `body` for email previews and regulation excerpts.
3. **Each status** uses the mapping in "EnrollCheck patterns": fg/bg pair + Lucide icon + text label.
4. **Check each screen** for keyboard-only use, visible focus, 200% zoom, `prefers-reduced-motion`, and `(pointer: coarse)` touch sizes.
5. **Copy**: sentence case, plain words for center staff and HR, buttons named for what they do. Internal names appear only in the audit trail's technical details.
6. **Lint** with `npx @google/design.md lint DESIGN.md` after editing this file.

### Screen prompts

- **Packet review**: "Build the packet review page. App header with plugin badge. Page header: packet name (`heading-md`), person's name, overall status tag, counts per status, primary action 'Send reminder' (opens the approvals flow; disabled with visible reason if nothing is missing). Left: document list (256px), each with a status tag. Center: findings grouped by document under `heading-xs` headings, each a finding row as defined in EnrollCheck patterns. Clicking a citation opens the side panel with the regulation excerpt; the findings list keeps its scroll position. Masked fields per pattern g."
- **Approvals queue**: "Build the approvals page. data table (`data-table-*`) of pending outbound actions: recipient, action ('Reminder email'), packet, created, expires, status tag. Selecting a row shows a full preview in the right pane: To, Subject, and the full body exactly as it will be sent, in `body` at 640px max. Footer: ghost 'Reject' (opens a dialog requiring a reason) and primary 'Approve and send'. After sending, show a success toast and move the row to 'Approved'. Tabs: Pending · Approved · Rejected · Timed out · Escalated, with counts."
- **Audit trail**: "Build the audit trail for one packet session. Chronological timeline, oldest first, with a toggle for newest first. Each event: timestamp (`caption`, tabular, absolute local time with seconds), event-type icon and plain label, one-line summary, actor (person's name, or 'Automated review'). 'Show technical details' disclosure per event reveals IDs (`code-sm`) and the raw payload in a `code-block`, collapsed by default. Filters by event type."
- **Empty and error states**: "Add empty, loading (skeleton), and error states to every list, table, and panel on this screen, per the Components section."

## Known Gaps

- **Dark theme** isn't defined. The app is light-only for now. A dark theme would need its own validated fg/bg pairs; don't invert the light tokens.
- **Charts and data visualization** aren't defined (the source had none). Propose tokens before adding any chart.
- **Print styles** for packet reports aren't defined.
- **Date/time picker, file upload, and multi-select** components aren't specified beyond the base input rules. Specify them here before building.
- Lucide icon names below are as of the time of writing. Check that they exist in the installed version.

## EnrollCheck patterns

Everything in this section uses only the tokens and components defined above.

### a. Statuses

A status is always shown as a `status-tag`: icon + text label + color pair. Color is never the only signal, and the label is the accessible name.

**Finding and document statuses**

| Status | Label | Color pair | Icon (Lucide) | Meaning |
|---|---|---|---|---|
| Missing | Missing | `danger-fg` / `danger-bg` | `file-x` | A required document isn't in the packet |
| Expired | Expired | `caution-fg` / `caution-bg` | `calendar-x` | The document's date is past its valid period |
| Needs signature | Needs signature | `warning-fg` / `warning-bg` | `pen-line` | A required signature or initials are missing |
| Doesn't match | Doesn't match | `attention-fg` / `attention-bg` | `equal-not` | Information differs between documents or from the record |
| Needs review | Needs review | `info-fg` / `info-bg` | `eye` | A person must decide; the automated review couldn't be certain |
| Complete | Complete | `success-fg` / `success-bg` | `circle-check` | Meets the requirement |

- Where it matters, the tag text adds a short qualifier in the finding body, not in the tag: tag "Expired", then "Expired Mar 3, 2026" in the finding.
- Overall packet status is the most severe finding status, in this order: Missing > Expired > Needs signature > Doesn't match > Needs review > Complete. The page header also shows counts per status ("2 missing · 1 expired · 9 complete").

### b. Finding row

A list item in the findings list, `{colors.canvas}`, `{spacing.sm}` vertical / `{spacing.md}` horizontal padding, 1px `{colors.hairline}` bottom border, hover `{colors.surface-hover}`. Content, top to bottom:

1. **Status tag** + **what's wrong**, one line in `{typography.body-emphasis}`: "Immunization record is missing", "Physician signature is missing".
2. **Which document**: `{typography.body-sm}` `{colors.ink-muted}`: "Child health record". If the document is missing: "Not in packet".
3. **Rule citation**: a single line: rule name (link style, `{colors.primary}`, opens the side panel), then rule ID in `{typography.code-sm}`, then the regulation source in `{typography.caption}` `{colors.ink-muted}`.
   Example (illustrative values): "Immunization records on file · `DC-IMM-01` · [regulation section, as provided by the plugin]". Rule IDs and sources come from the plugin and are never invented by the UI.
4. **Evidence**: `{typography.caption}`: "Page 3, field 'Date of exam': 03/03/2025". It's a ghost button that opens the document at that page or field, with the field shown on `{colors.highlight}`. Masked values stay masked (pattern g).
5. **Second check**: the Judge's verdict, in plain words with an icon, `{typography.caption}`:
   - "Double-checked" (`shield-check`, `success-fg`): the Judge confirmed the finding.
   - "Second check disagreed" (`shield-alert`, `warning-fg`): the Judge disputed it. The finding's status becomes Needs review.
   - "Not double-checked yet" (`shield`, `neutral-fg`): no verdict yet.

**Unsupported findings.** If a finding has no citation, or its citation doesn't resolve to a rule in the active plugin, it is marked visibly:
- The row gets a 1px dashed `{colors.border-input}` border on all sides and a `{colors.neutral-bg}` background.
- A neutral `status-tag` with `link-2-off` and the label "No valid citation" appears next to the status tag.
- The citation line reads "No rule found for this finding. Check it yourself before acting on it."
- Unsupported findings can't be included in an outbound action (e.g. a reminder email) until a person marks them as reviewed.

### c. Citations open in a side panel

- Selecting a rule name opens the `side-panel` (pattern from Components) without leaving the review. The findings list keeps its scroll position and selection.
- Panel content: title = rule name (`heading-sm`); rule ID (`code-sm`) and regulation source (`caption`); the regulation excerpt in `{typography.body}`, max 640px wide, with the cited passage on `{colors.highlight}`; a "Why this applies" line in plain words; and a tertiary link "Open full regulation" (new tab, labeled "opens in a new tab").
- Opening another citation replaces the panel content; it doesn't stack panels. Esc or "Close panel" closes it and returns focus to the citation.
- The panel shows the source of the excerpt and the version or date of the regulation text, as provided by the plugin.

### d. Approvals

Every outbound action waits for a person.

- **Queue**: a data table (`data-table-*`) on the Approvals page, filtered by tabs: Pending · Approved · Rejected · Timed out · Escalated (each with a count). Columns: status tag, action ("Reminder email"), recipient, packet, created, expires.
- **Preview**: selecting a row shows the full outbound message exactly as it will be sent, with no truncation: To, Cc, Subject, body in `{typography.body}`, and attachments listed by name. Personal data in the preview follows pattern g; the preview header says "Sensitive details are hidden here and in the email" when that's true.
- **Actions** (pending only), in the preview footer:
  - `button-primary` "Approve and send": sends immediately, then a success toast "Reminder sent to Jordan Lee", and the row moves to Approved.
  - `button-danger` "Reject": opens a `dialog` titled "Reject this reminder?", with a required `textarea` "Reason (required)", helper text "The reason is saved in the audit trail.", and footer ghost "Cancel" plus danger "Reject". An empty reason shows an inline error on submit.
- **States** (status tags):

| State | Label | Color pair | Icon (Lucide) |
|---|---|---|---|
| Pending | Waiting for approval | `info-fg` / `info-bg` | `clock` |
| Approved | Approved and sent | `success-fg` / `success-bg` | `circle-check` |
| Rejected | Rejected | `danger-fg` / `danger-bg` | `circle-x` |
| Timed out | Timed out, not sent | `caution-fg` / `caution-bg` | `timer-off` |
| Escalated | Escalated | `attention-fg` / `attention-bg` | `circle-arrow-up` |

- Pending rows show "Expires [absolute time]". Timed-out and escalated rows say who or what happens next in one line ("Not sent. Create a new reminder from the packet if it's still needed.").
- Approved, rejected, and timed-out items are read-only and show who decided and when.

### e. Audit trail

- A chronological timeline (oldest first by default, with a toggle for newest first) of every event in a review: model calls, tool calls, Judge verdicts, and human decisions.
- Each event is one row (compact density): timestamp in `{typography.caption}` with tabular numerals (absolute local time with seconds and time zone, e.g. "Dec 1, 2026, 2:14:07 PM EST"), event icon, plain label, one-line summary, and actor.

| Event | Plain label | Icon (Lucide) | Actor shown |
|---|---|---|---|
| Model call | Automated review step | `bot` | "Automated review" |
| Tool call | Looked up information | `wrench` | "Automated review" |
| Judge verdict | Second check | `shield-check` / `shield-alert` | "Automated second check" |
| Human decision | Decision | `user-check` | The person's name |

- Under each event, a ghost "Show technical details" disclosure (collapsed by default, `aria-expanded`) reveals: internal component names (e.g. SessionActor, JudgeActor), IDs and trajectory references in `{typography.code-sm}`, model name, duration, and the raw request/response payload in a `code-block`. Raw payloads follow pattern g. Masked values stay masked unless revealed, and a reveal is itself logged.
- Monospace appears only for IDs and raw data, never for labels or timestamps.
- Filters: event type, actor, and time range. The audit trail is read-only.

### f. Active plugin

- The `plugin-badge` is always visible in the `app-header`, on every page and at every width. The packet page header repeats it as text ("Checked against: Childcare enrollment · Massachusetts").
- Plugins provide content only: requirement and document names, rule names, IDs, regulation excerpts and sources, email template text, and the plugin's display name. They never provide colors, fonts, icons, components, layout, or CSS. The design system belongs to the core.
- Switching plugins (where allowed) is a deliberate action in the user menu with a confirmation dialog. It is never a side effect.

### g. Sensitive data masking

- Social Security numbers, dates of birth, and health details (diagnoses, medications, allergies, immunization specifics beyond complete/incomplete) are **masked by default** everywhere: findings, evidence, previews, side panels, and the audit trail.
- Masked format: SSN "•••-••-1234" (last four only where the plugin allows it, otherwise fully masked); date of birth "••/••/••••"; health details "Health details hidden".
- Reveal is explicit, per field: a ghost button with an `eye` icon and a specific label ("Show SSN", "Show date of birth", "Show health details"). Once revealed it becomes "Hide SSN" (`eye-off`). Revealing never applies to more than one field at a time.
- Revealed values re-mask when the person leaves the page or after 60 seconds, whichever comes first. Each reveal is recorded in the audit trail as a human decision.
- Screen readers get the masked state as text ("Social Security number, hidden"), never the dots.

### h. Copy

- **Audience**: center directors, staff, and HR admins. Use plain language, and write as a helpful colleague would, not as a system.
- **Sentence case** for everything: headings, buttons, tabs, table headers, tags.
- **Buttons say exactly what happens**: "Send reminder", "Approve and send", "Reject", "Show SSN", "Retry review", "Upload document". Never "Submit", "OK", "Confirm", or "Proceed".
- **Findings** name the document and the problem: "Physician signature is missing on the health record", not "Signature validation failed".
- **Errors** say what happened and what to do next, without blame and without codes in the main text.
- **Dates** are written out ("Mar 3, 2026"), never ambiguous numeric formats outside raw data.
- **Internal names** (SessionActor, JudgeActor, ReviewerActor, LlmClient, trajectory, tool names, model IDs) appear only inside the audit trail's "Technical details". Elsewhere, use "the automated review" and "the second check".
- **Glossary**: Judge → "second check"; Judge confirmed → "Double-checked"; finding → "issue" in headings for staff ("3 issues found"), "finding" acceptable in tables; plugin → shown by its display name, and "checklist" when a generic word is needed.

### i. SPEC enum mapping

How the enums in docs/SPEC.md map onto the statuses above (confirmed 2026-12-01; rationale in docs/DECISIONS.md). Where this section differs from pattern d, this section wins: there is no "Timed out" state, and the Approvals tabs are Pending · Approved · Rejected · Escalated.

**Finding type → status tag**

| SPEC enum | Label | Color pair | Icon (Lucide) |
|---|---|---|---|
| MISSING | Missing | `danger-fg` / `danger-bg` | `file-x` |
| EXPIRED | Expired | `caution-fg` / `caution-bg` | `calendar-x` |
| LATE | Late | `caution-fg` / `caution-bg` | `calendar-clock` |
| UNSIGNED | Needs signature | `warning-fg` / `warning-bg` | `pen-line` |
| INCONSISTENT | Doesn't match | `attention-fg` / `attention-bg` | `equal-not` |

Overall packet status order: Missing > Expired > Late > Needs signature > Doesn't match > Needs review > Complete.

**Finding status → second check**

| SPEC enum | Shown as |
|---|---|
| PROPOSED | "Not double-checked yet" (`shield`, `neutral-fg`) |
| VERIFIED | "Double-checked" (`shield-check`, `success-fg`) |
| REJECTED (during revise rounds) | Not shown to staff; audit trail only |
| UNVERIFIED | Status tag "Needs review" (`info-fg` / `info-bg`, `eye`) plus "Second check disagreed" (`shield-alert`, `warning-fg`) |

**Action status → approval state**

| SPEC enum | Label | Color pair | Icon (Lucide) |
|---|---|---|---|
| PROPOSED, PENDING_APPROVAL | Waiting for approval | `info-fg` / `info-bg` | `clock` |
| APPROVED | Approved | `success-fg` / `success-bg` | `circle-check` |
| EXECUTED | Approved, saved to outbox | `success-fg` / `success-bg` | `circle-check` |
| REJECTED | Rejected | `danger-fg` / `danger-bg` | `circle-x` |
| ESCALATED | Escalated, not sent | `attention-fg` / `attention-bg` | `circle-arrow-up` |

A pending approval that gets no decision sends reminders and then escalates; it never times out into its own state and never approves. v1 writes approved emails to a local outbox and sends nothing, so no label says "sent".

### j. Static report (report.html)

The v1 interface is the CLI plus a static, read-only report page per review session (docs/DECISIONS.md D6), built from report.json and the trajectory. It uses only the tokens and components above. Approved 2026-12-03.

- **One self-contained file.** CSS, the small script, the Lucide icons and the Plex fonts (400 and 600, Latin subset) are embedded, so it opens offline. No CDN.
- **Layout.** `app-header` with "EnrollCheck" and the `plugin-badge` only (no navigation or user menu). Page header: packet ID as the one `h1` (`heading-md`), overall status tag, counts per status, "Checked against: …", the review date and time. No primary action: approvals stay in the CLI. Below it, tabs: Issues (n) · Actions (n) · Audit trail (n).
- **Issues** follows the packet review layout (document list 256px, findings grouped by document, citation side panel) and pattern b. **Actions** is a read-only data table with the pattern i approval states. **Audit trail** follows pattern e, with the oldest-first / newest-first toggle; filters come later.
- **Plugin badge** shows the plugin ID until the plugin SPI has a display name.
- **A review that stopped** (failed or over its limit) never shows Complete. Where it has no finding, the overall status and each document show a neutral `status-tag` "Not checked" (`circle-dashed`, `neutral-fg` / `neutral-bg`).
- **Masking (replaces pattern g in this file only).** A static file can't record a reveal and the core can't tell which quoted text is a date of birth or a health detail, so masking is per item rather than per field:
  - Evidence quotes are hidden by default. A ghost button "Show evidence" (`eye`) reveals one finding's evidence; it becomes "Hide evidence" (`eye-off`). Hidden evidence reads "Evidence hidden" to screen readers.
  - "Show technical details" in the audit trail stays collapsed by default; raw payloads (which include page text) appear only inside it.
  - Revealed items hide again after 60 seconds. Reveals are not logged, because the page is static.
  - This is acceptable only because every packet is synthetic (SPEC NFR-08). The interactive app keeps pattern g.
- Finding descriptions and the second check's reasons are shown as written by the automated review. They may contain values from the documents.
