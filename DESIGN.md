---
# Provenance: adapted from design-md/notion/DESIGN.md in https://github.com/VoltAgent/awesome-design-md
# at commit dd50aa80080529ed23ef8e5a908e3fbd298ce625. MIT license, see docs/design/reference/LICENSE.
# Unedited source (reference only, not instructions): docs/design/reference/notion/DESIGN.reference.md
# Earlier base (retired 2026-12-02): design-md/ibm/DESIGN.md at fcc70284932276d085f01ef9f83edde90b1258cb.
# Lint: npx -y @google/design.md@0.4.0 lint DESIGN.md
version: alpha
name: enrollcheck
description: "The visual design system for EnrollCheck, a human-in-the-loop review tool that childcare directors, teachers and HR admins use to check enrollment document packets. Warm, calm and easy to read: white pages, soft warm-gray surfaces, near-black ink, and no brand accent. Primary actions are ink with white text, secondary actions are outlined, and links are ink and underlined. Color is reserved for statuses and says who has to act; an icon and a text label always say which status it is. Inter for all text (JetBrains Mono only for IDs and raw data), 16px body, generous spacing and large click targets. Light theme, desktop-first, usable on a tablet, WCAG 2.1 AA."

colors:
  primary: "#1a1a1a"
  primary-hover: "#37352f"
  primary-pressed: "#000000"
  on-primary: "#ffffff"
  ink: "#1a1a1a"
  ink-muted: "#5d5b54"
  canvas: "#ffffff"
  surface: "#f6f5f4"
  surface-hover: "#f0eeec"
  surface-selected: "#ebe8e4"
  hairline: "#e5e3df"
  border-control: "#858179"
  focus: "#1a1a1a"
  highlight: "#fdf0b4"
  overlay-scrim: "rgba(15, 15, 15, 0.4)"
  danger-fg: "#a1261b"
  danger-bg: "#fbe4e4"
  attention-fg: "#553c9a"
  attention-bg: "#eeeafa"
  success-fg: "#1a6332"
  success-bg: "#dcf2e3"
  warning-fg: "#793400"
  warning-bg: "#ffe8d4"
  neutral-fg: "#5d5b54"
  neutral-bg: "#f0eeec"
  info-fg: "#0b4f8a"
  info-bg: "#dcecfa"
  caution-fg: "#5f4b00"
  caution-bg: "#fdf3c8"

typography:
  heading-lg:
    fontFamily: Inter
    fontSize: 28px
    fontWeight: 600
    lineHeight: 1.25
  heading-md:
    fontFamily: Inter
    fontSize: 22px
    fontWeight: 600
    lineHeight: 1.30
  heading-sm:
    fontFamily: Inter
    fontSize: 18px
    fontWeight: 600
    lineHeight: 1.40
  body:
    fontFamily: Inter
    fontSize: 16px
    fontWeight: 400
    lineHeight: 1.55
  body-medium:
    fontFamily: Inter
    fontSize: 16px
    fontWeight: 500
    lineHeight: 1.55
  body-sm:
    fontFamily: Inter
    fontSize: 14px
    fontWeight: 400
    lineHeight: 1.50
  body-sm-medium:
    fontFamily: Inter
    fontSize: 14px
    fontWeight: 500
    lineHeight: 1.50
  button:
    fontFamily: Inter
    fontSize: 16px
    fontWeight: 500
    lineHeight: 1.25
  code:
    fontFamily: JetBrains Mono
    fontSize: 14px
    fontWeight: 400
    lineHeight: 1.50

rounded:
  none: 0px
  xs: 4px
  sm: 6px
  md: 8px
  lg: 12px
  full: 9999px

spacing:
  xxs: 4px
  xs: 8px
  sm: 12px
  md: 16px
  lg: 20px
  xl: 24px
  xxl: 32px
  xxxl: 40px
  section-sm: 48px

components:
  button-primary:
    backgroundColor: "{colors.primary}"
    textColor: "{colors.on-primary}"
    typography: "{typography.button}"
    rounded: "{rounded.md}"
    padding: 12px 20px
    height: 44px
  button-primary-hover:
    backgroundColor: "{colors.primary-hover}"
    textColor: "{colors.on-primary}"
  button-primary-pressed:
    backgroundColor: "{colors.primary-pressed}"
    textColor: "{colors.on-primary}"
  button-disabled:
    backgroundColor: "{colors.hairline}"
    textColor: "{colors.ink-muted}"
    typography: "{typography.button}"
    rounded: "{rounded.md}"
  button-secondary:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.button}"
    rounded: "{rounded.md}"
    padding: 11px 19px
    height: 44px
  button-secondary-hover:
    backgroundColor: "{colors.surface-hover}"
    textColor: "{colors.ink}"
  button-ghost:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.button}"
    rounded: "{rounded.sm}"
    padding: 12px 12px
    height: 44px
  button-ghost-hover:
    backgroundColor: "{colors.surface-hover}"
    textColor: "{colors.ink}"
  button-danger:
    backgroundColor: "{colors.danger-fg}"
    textColor: "{colors.on-primary}"
    typography: "{typography.button}"
    rounded: "{rounded.md}"
    padding: 12px 20px
    height: 44px
  link:
    textColor: "{colors.ink}"
    typography: "{typography.body}"
  text-input:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.md}"
    padding: 10px 14px
    height: 44px
  text-input-error:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.md}"
    padding: 10px 14px
  text-input-disabled:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.ink-muted}"
    typography: "{typography.body}"
    rounded: "{rounded.md}"
    padding: 10px 14px
  textarea:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.md}"
    padding: 10px 14px
  field-label:
    textColor: "{colors.ink}"
    typography: "{typography.body-medium}"
  helper-text:
    textColor: "{colors.ink-muted}"
    typography: "{typography.body-sm}"
  file-dropzone:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.lg}"
    padding: 32px 24px
  file-dropzone-active:
    backgroundColor: "{colors.surface-selected}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.lg}"
    padding: 32px 24px
  tab:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink-muted}"
    typography: "{typography.body-medium}"
    rounded: "{rounded.none}"
    padding: 12px 16px
    height: 48px
  tab-selected:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-medium}"
    rounded: "{rounded.none}"
    padding: 12px 16px
    height: 48px
  data-table-header:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.ink-muted}"
    typography: "{typography.body-sm-medium}"
    padding: 0 16px
    height: 44px
  data-table-row:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    padding: 12px 16px
    height: 56px
  data-table-row-hover:
    backgroundColor: "{colors.surface-hover}"
    textColor: "{colors.ink}"
  data-table-row-selected:
    backgroundColor: "{colors.surface-selected}"
    textColor: "{colors.ink}"
  list-group:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.lg}"
  app-header:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body-medium}"
    height: 60px
  side-panel:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    padding: 24px
    width: 480px
  dialog:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.lg}"
    padding: 24px
    width: 560px
  overlay:
    backgroundColor: "{colors.overlay-scrim}"
  toast:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.md}"
    padding: 16px 20px
    width: 400px
  notification-info:
    backgroundColor: "{colors.info-bg}"
    textColor: "{colors.info-fg}"
    typography: "{typography.body}"
    rounded: "{rounded.md}"
    padding: 16px 20px
  notification-caution:
    backgroundColor: "{colors.caution-bg}"
    textColor: "{colors.caution-fg}"
    typography: "{typography.body}"
    rounded: "{rounded.md}"
    padding: 16px 20px
  notification-success:
    backgroundColor: "{colors.success-bg}"
    textColor: "{colors.success-fg}"
    typography: "{typography.body}"
    rounded: "{rounded.md}"
    padding: 16px 20px
  notification-danger:
    backgroundColor: "{colors.danger-bg}"
    textColor: "{colors.danger-fg}"
    typography: "{typography.body}"
    rounded: "{rounded.md}"
    padding: 16px 20px
  status-tag-danger:
    backgroundColor: "{colors.danger-bg}"
    textColor: "{colors.danger-fg}"
    typography: "{typography.body-sm-medium}"
    rounded: "{rounded.sm}"
    padding: 3px 10px
    height: 28px
  status-tag-attention:
    backgroundColor: "{colors.attention-bg}"
    textColor: "{colors.attention-fg}"
    typography: "{typography.body-sm-medium}"
    rounded: "{rounded.sm}"
    padding: 3px 10px
    height: 28px
  status-tag-success:
    backgroundColor: "{colors.success-bg}"
    textColor: "{colors.success-fg}"
    typography: "{typography.body-sm-medium}"
    rounded: "{rounded.sm}"
    padding: 3px 10px
    height: 28px
  status-tag-warning:
    backgroundColor: "{colors.warning-bg}"
    textColor: "{colors.warning-fg}"
    typography: "{typography.body-sm-medium}"
    rounded: "{rounded.sm}"
    padding: 3px 10px
    height: 28px
  status-tag-neutral:
    backgroundColor: "{colors.neutral-bg}"
    textColor: "{colors.neutral-fg}"
    typography: "{typography.body-sm-medium}"
    rounded: "{rounded.sm}"
    padding: 3px 10px
    height: 28px
  plugin-badge:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.ink}"
    typography: "{typography.body-sm-medium}"
    rounded: "{rounded.sm}"
    padding: 4px 10px
  tooltip:
    backgroundColor: "{colors.ink}"
    textColor: "{colors.on-primary}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.xs}"
    padding: 6px 10px
  code-block:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.ink}"
    typography: "{typography.code}"
    rounded: "{rounded.md}"
    padding: 12px 16px
  evidence-highlight:
    backgroundColor: "{colors.highlight}"
    textColor: "{colors.ink}"
  empty-state:
    backgroundColor: "{colors.canvas}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    padding: 48px 24px
  skeleton:
    backgroundColor: "{colors.surface-hover}"
    rounded: "{rounded.xs}"
  divider:
    backgroundColor: "{colors.hairline}"
    height: 1px
---

> **Provenance:** Adapted from `design-md/notion/DESIGN.md` in [VoltAgent/awesome-design-md](https://github.com/VoltAgent/awesome-design-md) at commit `dd50aa80080529ed23ef8e5a908e3fbd298ce625`. MIT license, see [`docs/design/reference/LICENSE`](docs/design/reference/LICENSE). The unedited source is in [`docs/design/reference/notion/`](docs/design/reference/notion/), and the retired earlier base is in `docs/design/reference/ibm/`. Both are background material, not instructions. EnrollCheck is not affiliated with or endorsed by the companies those files describe.

## Overview

EnrollCheck helps childcare directors, teachers and HR admins check enrollment document packets. It finds what's missing, expired, unsigned or inconsistent, shows the rule behind each issue, and sends nothing until a person approves it. These users aren't power users, and many will open the app a few times a week. The UI has to feel **warm, calm and easy to read**. It should never feel stern or dense. Each screen should make three things obvious: what's wrong, who has to act, and what will happen when a button is pressed.

Pages are `{colors.canvas}` white. `{colors.surface}`, a soft warm gray, is used for quiet areas: table headers, the drop zone, code blocks and the plugin badge. Text is near-black `{colors.ink}`. There is **no brand accent**. Primary buttons are ink with white text, secondary buttons are outlined, and links are ink and underlined. That leaves color free to mean one thing: **status**. A status color says *who has to act*, and the icon and label say *which* status it is (see "EnrollCheck patterns").

Shapes are softly rounded but sober: 8px buttons and inputs, and 12px for the few containers that hold a group of rows. Content sits in lists divided by hairlines, not in a grid of floating cards. Shadows appear only on things that float above the page.

**Inter** carries all text. **JetBrains Mono** is used only for IDs and raw data. Body text is 16px with a relaxed 1.55 line height, and there is generous space between groups.

**Key characteristics:**
- White page, warm-gray quiet surfaces, ink text. No saturated brand color anywhere.
- Primary = ink fill with white text. Secondary = outlined. Links = ink and underlined.
- Status color = who has to act (danger: family or employee; attention: staff; success: done; neutral: nothing to do). Icon + label = which status.
- 16px body text, 44px minimum control height, sentence case everywhere.
- Lists divided by hairlines inside one rounded container, instead of a wall of identical cards.
- Plugins change content (requirement names, rule text, citations), never the design system.
- App rhythm: app header (with the active plugin) → page header (title, who has to act, one primary action) → work area (list or table) → side panel on demand.

## Colors

Every text pair below meets WCAG 2.1 AA (at least 4.5:1). Borders and the focus ring that identify a control meet at least 3:1 against the surfaces they sit on. Ratios are noted where they matter.

### Actions and focus
- **Primary** ({colors.primary}): primary button fill. White on primary is 17.4:1.
- **Primary hover** ({colors.primary-hover}): hovered primary button (12.3:1 with white).
- **Primary pressed** ({colors.primary-pressed}): pressed primary button.
- **Focus** ({colors.focus}): the keyboard focus ring, 2px with a 2px offset (Elevation level 3). At least 14:1 on every surface.
- Links have no color of their own. They are `{colors.ink}` with an underline.

### Surface
- **Canvas** ({colors.canvas}): pages, panels, dialogs, table rows, inputs.
- **Surface** ({colors.surface}): table header, drop zone, code blocks, plugin badge, disabled inputs.
- **Surface hover** ({colors.surface-hover}): hovered rows, list items, ghost and secondary buttons.
- **Surface selected** ({colors.surface-selected}): the selected table row or list item (it also gets a 3px `{colors.ink}` left bar), and the drop zone while files are dragged over it.
- **Hairline** ({colors.hairline}): 1px dividers between rows and around list groups. Decorative only, never the only edge of a control.
- **Border control** ({colors.border-control}): the 1px border of inputs, textareas, selects, checkboxes, outlined buttons and the drop zone. 3.9:1 on canvas, 3.6:1 on surface, 3.2:1 on surface-selected.
- **Highlight** ({colors.highlight}): the quoted evidence inside a document and the cited passage inside a regulation excerpt. Ink on highlight is 15.2:1.
- **Overlay scrim** ({colors.overlay-scrim}): behind dialogs, and behind the side panel when it overlays content.

### Text
- **Ink** ({colors.ink}): headings and body text. 17.4:1 on canvas, 16.0:1 on surface.
- **Ink muted** ({colors.ink-muted}): secondary text such as metadata, timestamps, helper text, table headers and placeholders. 6.8:1 on canvas, 6.2:1 on surface, 5.3:1 on hairline.
- There is no lighter text gray. Disabled controls use `{colors.ink-muted}` on `{colors.hairline}` (5.3:1), so they stay readable.

### Status tones (who has to act)
Used for status tags, status icons and status text. Each `-fg` is at least 5.8:1 on its `-bg` and at least 6.8:1 on canvas.

| Tone | Foreground | Background | Means | Used for |
|---|---|---|---|---|
| danger | {colors.danger-fg} | {colors.danger-bg} | The family or employee has to provide something | Missing, Expired, Needs signature |
| attention | {colors.attention-fg} | {colors.attention-bg} | Staff have to decide | Doesn't match, Late, Needs review, Waiting for approval, Escalated |
| success | {colors.success-fg} | {colors.success-bg} | Done; nobody has to act | Complete, Approved, Saved to outbox |
| neutral | {colors.neutral-fg} | {colors.neutral-bg} | Nothing to act on | Not applicable, Not checked, Rejected, No valid citation |
| warning | {colors.warning-fg} | {colors.warning-bg} | Reserved, unmapped | A future non-blocking state such as "Expiring soon" |

### Notification tones
Used **only** in notifications and toasts, never in status tags: **info** ({colors.info-fg} on {colors.info-bg}) and **caution** ({colors.caution-fg} on {colors.caution-bg}). Danger and success notifications reuse the status pairs. Notification body text is `{colors.ink}` (at least 14.4:1 on every tone background). The tone color is used for the icon and the title.

`{colors.danger-fg}` is also the `button-danger` fill (white text, 7.5:1). The danger button is for irreversible actions only.

## Typography

### Font family

- **Inter**: all text. License: SIL Open Font License 1.1, free to use, bundle and self-host. Inter is the open typeface the base's proprietary font is built on, so it keeps the same humanist-geometric character. Stack: `Inter, ui-sans-serif, system-ui, -apple-system, "Segoe UI", Roboto, "Helvetica Neue", Arial, "Noto Sans", sans-serif`.
- **JetBrains Mono**: IDs (packet, session, finding and action IDs) and raw payloads only. License: SIL OFL 1.1. Stack: `"JetBrains Mono", ui-monospace, SFMono-Regular, Menlo, Consolas, "Liberation Mono", monospace`.
- No serif. The base doesn't use serif headings.
- Self-host the font files with the app (for example from the `@fontsource` packages). Don't load them from a third-party CDN at runtime: the app handles personal data, and it must work at a demo venue with bad Wi-Fi. Load Inter 400, 500 and 600, and JetBrains Mono 400. Use `font-display: swap`.
- Use `font-variant-numeric: tabular-nums` for dates, times, counts and number columns.

### Hierarchy

| Token | Size | Weight | Line height | Use |
|---|---|---|---|---|
| `{typography.heading-lg}` | 28px | 600 | 1.25 | Page title, one per page: packet's applicant name, "Approvals", "Audit log"; empty-state heading when it fills a page |
| `{typography.heading-md}` | 22px | 600 | 1.30 | Section, side-panel and dialog titles |
| `{typography.heading-sm}` | 18px | 600 | 1.40 | Group headings (a document name heading its issues), list-group titles |
| `{typography.body}` | 16px | 400 | 1.55 | Default text: table cells, issue descriptions, form fields, email preview, regulation excerpts |
| `{typography.body-medium}` | 16px | 500 | 1.55 | Field labels, the "what's wrong" line of an issue, nav links, tabs |
| `{typography.body-sm}` | 14px | 400 | 1.50 | Secondary metadata only: timestamps, helper text, "Rule DC-02 · 606 CMR 7.04" |
| `{typography.body-sm-medium}` | 14px | 500 | 1.50 | Status tag labels, table headers, plugin badge |
| `{typography.button}` | 16px | 500 | 1.25 | All button labels |
| `{typography.code}` | 14px | 400 (mono) | 1.50 | IDs and raw payloads in the audit log's technical details |

### Principles

- **16px is the floor for anything a person reads to do their job.** 14px is only for metadata next to 16px text.
- **Hierarchy comes from size and weight, never from color.** Colored text is reserved for status.
- **One page title per page**, at `{typography.heading-lg}`. No display or hero sizes.
- **Sentence case everywhere**: headings, buttons, tabs, table headers and tags. No all-caps labels, no tracked eyebrows, and no letter-spacing tricks.
- **Monospace means machine data.** Use it only for IDs and raw payloads, never for labels, numbers or dates.
- Long reading (email preview, regulation excerpt) is capped at about 70 characters per line (max-width 680px).

## Layout

### Spacing system

- **Base unit**: 4px, with 8px as the usual step.
- **Tokens**: `{spacing.xxs}` 4px · `{spacing.xs}` 8px · `{spacing.sm}` 12px · `{spacing.md}` 16px · `{spacing.lg}` 20px · `{spacing.xl}` 24px · `{spacing.xxl}` 32px · `{spacing.xxxl}` 40px · `{spacing.section-sm}` 48px.
- Page gutters: `{spacing.xxl}` at desktop, `{spacing.xl}` at tablet.
- Between page sections: `{spacing.xxxl}`. Between groups inside a section: `{spacing.xl}`. Between a label and its control: `{spacing.xs}`. Between stacked form fields: `{spacing.lg}`.
- Inside a list row: `{spacing.md}` vertical and `{spacing.lg}` horizontal. Side panel and dialog padding: `{spacing.xl}`.

### Sizes and click targets

| Element | Height |
|---|---|
| Buttons, inputs, selects | 44px (48px with `(pointer: coarse)`) |
| Tabs | 48px |
| Table rows | at least 56px |
| Issue rows | content height, at least 72px |
| Icon-only buttons | 44×44px |
| Checkbox and radio hit area | 44×44px (the visible box is 20px) |

A target never shrinks below 44×44px, and adjacent targets have at least `{spacing.xs}` between them.

### App shell and grid

- **App header** (60px, fixed): "EnrollCheck" as plain text in `{typography.heading-sm}` on the left, then primary navigation for the signed-in role (pattern k), then the plugin badge, then the user menu: the person's name and organization, and "Sign out". 1px `{colors.hairline}` bottom border. The audit log is reached from a packet, not from global navigation.
- **Content width**: lists and tables fill the width up to 1280px, centered beyond that. Reading content (email preview, regulation excerpt, dialog body) is capped at 680px.
- **Packet review** at ≥1280px has three regions: document list (280px, left) · issues (fluid) · side panel (480px, right, opens on demand).
- **Approvals** at ≥1024px has two regions: queue (two fifths, min 360px) · preview (three fifths).
- **New packet** is a single column of 680px: applicant form, then drop zone, then the start button.

### Whitespace philosophy

Calm, not sparse. Give each group room to breathe (`{spacing.xl}` to `{spacing.xxxl}` between groups) so non-expert users can tell what belongs together. Keep related items tight (`{spacing.xs}` to `{spacing.sm}`) so a group still reads as one unit.

## Elevation & Depth

| Level | Treatment | Use |
|---|---|---|
| 0 (flat) | No shadow, no border | Page background, body text |
| 1 (hairline) | 1px `{colors.hairline}` border or divider | List groups, table, rows, side-panel edge |
| 2 (surface) | `{colors.surface}`, `{colors.surface-hover}` or `{colors.surface-selected}` fill | Table header, hover and selection, drop zone, code blocks |
| 3 (focus ring) | 2px solid `{colors.focus}` outline, 2px offset | Every focusable element on `:focus-visible` |
| 4 (floating) | `box-shadow: rgba(15, 15, 15, 0.16) 0px 16px 48px -8px` | Side panel, menus, toasts, dialogs |
| 5 (modal) | Level 4 plus `{colors.overlay-scrim}` behind | Dialogs; side panel when it overlays content |

- The 2px offset keeps the ink focus ring visible around the ink primary button, because the white canvas shows through the gap. Never remove the ring.
- Cards and list groups have **no shadow**. Only floating layers do.

### Decorative depth

None. No gradients, illustrations, background art, tinted feature blocks or decorative shadows.

## Shapes

### Border radius scale

| Token | Value | Use |
|---|---|---|
| `{rounded.none}` | 0px | Rows inside a list group or table, tabs, app header, side panel |
| `{rounded.xs}` | 4px | Tooltips, skeleton blocks, checkboxes |
| `{rounded.sm}` | 6px | Status tags, plugin badge, ghost buttons |
| `{rounded.md}` | 8px | Buttons, inputs, selects, menus, toasts, notifications, code blocks |
| `{rounded.lg}` | 12px | Containers: list groups, the table frame, dialogs, drop zone |
| `{rounded.full}` | 9999px | Avatars and progress dots only; never buttons |

Status tags are softly squared (6px), not pills, so they don't read as buttons.

### Icons

- Use **Lucide** (ISC license) as the single icon set. Line icons with a 2px stroke, 20px next to 16px text and in buttons, 16px inside status tags. Icon color follows the adjacent text.
- An icon that carries meaning gets an accessible name, or sits next to visible text that says the same thing. Decorative icons get `aria-hidden="true"`.
- No illustrations, mascots or photography. Empty states use a single 40px icon.

## Components

### Buttons

**`button-primary`**: the one main action in a region ("Start review", "Approve").
- Fill `{colors.primary}`, text `{colors.on-primary}`, `{typography.button}`, `{rounded.md}`, 44px tall (48px on touch).
- Hover → `button-primary-hover`. Pressed → `button-primary-pressed`. Disabled → `button-disabled`.
- At most one primary button per region (page header, dialog footer, panel footer, form).

**`button-secondary`**: outlined. `{colors.canvas}` fill, 1px `{colors.border-control}` border, ink text. Hover → `button-secondary-hover`. Used for every other action next to a primary one, including **"Reject"**.

**`button-ghost`**: text-only, ink, no fill of its own (it takes the background it sits on), `{colors.surface-hover}` on hover. Used for "Cancel", in-row actions ("Open rule", "Show SSN", "Show technical details"), and icon-only buttons (which need a tooltip and an `aria-label`).

**`button-danger`**: red fill, white text. **Only for irreversible actions** ("Delete packet"). It always sits in a confirmation dialog. Rejecting a document request isn't irreversible in this sense, so it uses the secondary style.

**`link`**: ink text with a 1px underline at a 3px offset. On hover the underline becomes 2px. Links navigate, and buttons act; never style one as the other.

**Button rules**
- Labels say exactly what happens, as verb + object: "Start review", "Approve", "Reject", "Try again", "Upload documents". Never "Submit", "OK", "Yes" or "Confirm".
- Prefer an enabled button that shows an inline error on press over a disabled button with no reason. Disable only when the reason is shown right next to the button.
- While an action runs, the button keeps its label, shows a 20px spinner, sets `aria-busy="true"` and ignores repeat presses.

### Inputs and forms

**`text-input`**, **`text-input-error`**, **`text-input-disabled`**, **`textarea`**, plus selects, which use the same styling:
- `{colors.canvas}` fill, 1px `{colors.border-control}` border, `{rounded.md}`, 44px tall, `{typography.body}`.
- Focus: Elevation level 3 ring. The border stays as it is.
- Error: 2px `{colors.danger-fg}` border, plus an error message below in `{typography.body-sm}` `{colors.danger-fg}` with a 16px `circle-alert` icon. The message is linked with `aria-describedby`, and the field gets `aria-invalid="true"`.
- Disabled: `text-input-disabled`.
- **`field-label`** above every field (`{typography.body-medium}`). Placeholder text is never the label. **`helper-text`** goes below. Mark "(required)" or "(optional)" in the label text, whichever is rarer on that form.
- Validate on blur and on submit, not on every keystroke. On submit, move focus to the first field with an error and show a summary at the top of the form.

### File drop zone

**`file-dropzone`**: a single large target for adding documents (UI-02).
- `{colors.surface}` fill, 2px dashed `{colors.border-control}` border, `{rounded.lg}`, at least 200px tall. It shows a 40px `upload` icon, "Drag files here, or choose files", and the allowed types and size limit in `{typography.body-sm}` ("PDF, TXT or MD, or one ZIP. Up to [size limit] each.", where the limit comes from server configuration; the SPEC sets none).
- The whole zone is one native `<button>` that opens a file input. Dragging over it switches to `file-dropzone-active`.
- Files that are accepted appear below as a list (name, size, a ghost "Remove" button, and a document-type select if UI-03 is enabled). Refused files show a plain reason inline: "report.docx can't be used. Use PDF, TXT or MD."

### Tabs

**`tab`** / **`tab-selected`**: horizontal tabs inside a page (the packet's "Issues · Requirements · Documents", the approval states).
- Default `{colors.ink-muted}`. Selected `{colors.ink}` with a 2px `{colors.ink}` bottom bar. A 1px `{colors.hairline}` line runs under the whole strip.
- Use the ARIA tabs pattern. A count in a label is plain text: "Waiting for approval (3)".

### Data tables

**`data-table-header`** / **`data-table-row`** / **`-hover`** / **`-selected`**:
- The table sits in a `{rounded.lg}` frame with a 1px `{colors.hairline}` border. The header has a `{colors.surface}` fill and `{typography.body-sm-medium}` `{colors.ink-muted}` text in sentence case.
- Rows are at least 56px with `{typography.body}`, divided by 1px hairlines. Hovered rows get `{colors.surface-hover}`. The selected row gets `{colors.surface-selected}` plus a 3px ink left bar.
- Status columns use status tags. Dates are written out with tabular numerals. Sortable headers set `aria-sort`.
- The whole row is clickable, and its first cell holds the real link or button. The page itself never scrolls sideways.

### List groups

**`list-group`**: the default container for issues, checklist rows, timeline days and approval queue items. It is one `{rounded.lg}` frame with a 1px `{colors.hairline}` border, a `{typography.heading-sm}` title above it, and rows inside divided by hairlines (rows have `{rounded.none}`). Use it instead of a stack of separate cards.

### Navigation

**`app-header`**: 60px, canvas, 1px `{colors.hairline}` bottom border. "EnrollCheck" as plain text (no logo mark), nav links in `{typography.body-medium}` (the current page has an ink 2px bottom bar and `aria-current="page"`), then `plugin-badge` and the user menu.
- **User menu**: the person's name in `{typography.body-sm-medium}` with the organization name below it in `{typography.body-sm}` `{colors.ink-muted}` (a platform admin, who belongs to no organization, shows "Platform admin" there), then a ghost "Sign out". Below 1024px the name and organization collapse into the menu panel with the navigation.
- A "Skip to main content" link is the first focusable element.

### Side panel

**`side-panel`**: a 480px panel from the right, for detail that shouldn't take the person away from their place (rule citations, document details).
- Canvas, Elevation level 4, 1px `{colors.hairline}` left border. The header has a `{typography.heading-md}` title and an icon-only close button labeled "Close panel".
- At ≥1280px it pushes the issues column narrower, and the page stays interactive (`role="complementary"`, non-modal).
- Below 1280px it overlays content with `overlay` and acts as a modal dialog: focus is trapped and Esc closes it.
- Opening moves focus to the panel title, and closing returns focus to the control that opened it.

### Dialogs

**`dialog`**: modal, 560px wide (720px for an email preview), `{rounded.lg}`, Elevation level 5.
- `{typography.heading-md}` title. Body in `{typography.body}`. Footer right-aligned: ghost "Cancel", then the action. The action label repeats the verb in the title ("Reject this document request?" → "Reject").
- Focus goes to the first field, or to the title if there are no fields. Focus is trapped, and Esc equals Cancel. Clicking the scrim doesn't close a dialog that has input in it.

### Toasts and notifications

**`toast`**: a short confirmation of something that just happened ("Approved. The document request was saved to the outbox."). Fixed top-right below the app header, 400px, `{rounded.md}`, Elevation level 4, with an icon in its tone color.
- Success and info toasts dismiss after 8 seconds. The timer pauses on hover and focus, and there is always a close button. Error toasts never auto-dismiss.
- `role="status"` (`role="alert"` for errors). A toast never holds the only copy of important information.

**`notification-info`** / **`-caution`** / **`-success`** / **`-danger`**: persistent messages in the page flow. The tone background has an icon and a title in the tone color, the body in ink, and an optional action: a `link` when it goes somewhere ("Review in Approvals"), a ghost button when it does something ("Start review"). Examples: caution "This packet changed after the review. Start a new review to update the issues." with "Start review"; info "Approval reminder sent to Admin at 2:40 PM."

### Empty, loading and error states

**`empty-state`**: centered in its region. A 40px icon in `{colors.ink-muted}`, a heading (`{typography.heading-md}`, or `heading-lg` when it fills the page), one sentence and at most one primary action.
- "No packets yet" / "Upload a packet to start a review." / "New packet".
- After filtering: "No packets match these filters." with "Clear filters".

**Loading**: `skeleton` blocks at real row heights for lists and tables. A running review shows **plain-language steps** with the current one marked and the elapsed time (UI-04): "Reading documents" → "Looking up the rules" → "Checking requirements" → "Double-checking issues" → "Preparing document requests". Announce step changes politely (`aria-live="polite"`).

**Error state**: the same layout with a `circle-alert` icon in `{colors.danger-fg}`. Say what happened, what's safe, and what to do, with one action (UI-12): "The review stopped because the automated review didn't respond." / "Your documents are saved." / "Try again". Technical detail stays in a collapsed "Technical details" disclosure.

### Status tags

**`status-tag-danger`** / **`-attention`** / **`-success`** / **`-neutral`** (and the reserved **`-warning`**): 28px, `{rounded.sm}`, a 16px icon followed by a text label in `{typography.body-sm-medium}`. The full mapping is in "EnrollCheck patterns".

### Plugin badge

**`plugin-badge`**: names the active plugin by its display name from the plugin (e.g. "Childcare enrollment (Massachusetts)"), with a 16px `puzzle` icon. Every plugin gets the same neutral style. Plugins never get their own colors.

### Tooltip

**`tooltip`**: ink fill, white `{typography.body-sm}`, max 280px wide. It appears on hover and on keyboard focus, and Esc dismisses it. A tooltip only repeats or clarifies; it never holds information that isn't available elsewhere.

### Code block

**`code-block`**: `{colors.surface}` fill, `{typography.code}`, `{rounded.md}`, max-height 360px with its own scroll, and a "Copy" ghost button. Only for raw payloads in the audit log's technical details.

### Evidence highlight

**`evidence-highlight`**: `{colors.highlight}` behind the quoted text, in the document viewer and the regulation excerpt. It is a `<mark>` element, so screen readers announce it.

## Do's and Don'ts

### Do

- Make the primary action ink with white text, make other actions outlined, and make links ink and underlined.
- Use status color only to say who has to act, and always pair it with an icon and a label.
- Use 16px text for anything people read to do their work, and keep every target at least 44px.
- Group related rows in one `list-group`, divided by hairlines.
- Use shadows only on floating layers (side panel, dialog, menu, toast).
- Write in sentence case, with buttons that say what will happen.
- Keep the person in place: details open in the side panel, and confirmations open in a dialog.
- Show the focus ring on every interactive element.

### Don't

- Don't introduce a brand accent color, gradients, illustrations, mascots or decorative backgrounds.
- Don't use a cream page background with a terracotta or clay accent, or any other off-white-plus-earthy-accent theme.
- Don't build a wall of identical rounded cards with the same soft shadow. Cards are not the default container.
- Don't use all-caps labels, tracked eyebrows or display-size type.
- Don't use a status color for decoration, and don't use info or caution in status tags.
- Don't use the danger button for anything that can be undone or simply declined (like "Reject").
- Don't use pill-shaped buttons.
- Don't use monospace for anything except IDs and raw data.
- Don't let a plugin add colors, fonts, components or CSS.
- Don't show SSNs, dates of birth or health details unmasked by default.
- Don't remove focus outlines or rely on hover alone.
- Don't write "send" or "sent" for anything in v1: emails go to the outbox (FR-18).

## Responsive Behavior

Desktop-first. Tablets (768–1279px, either orientation) are fully usable. Phone-sized layouts are out of scope (SPEC section 14), but nothing may break or hide content at narrow widths.

### Breakpoints

| Name | Width | Key changes |
|---|---|---|
| Wide | ≥1280px | Reference layout. Packet review: document list + issues + side panel (panel pushes). Content stops widening at 1280px |
| Desktop | 1024–1279px | The side panel overlays issues with the scrim. Approvals keeps queue + preview side by side |
| Tablet | 768–1023px | The document list becomes a "Documents" select above the issues. The approvals preview opens over the queue with a "Back to queue" button. App nav moves into a menu button; the plugin badge stays visible |
| Narrow | <768px | Not a target. Single column, tables become stacked label/value rows, nothing is hidden |

### Touch targets

- With `(pointer: coarse)`, buttons and inputs grow to 48px, and spacing between adjacent targets grows to `{spacing.sm}`.
- Switch on pointer type, not viewport width.

### Collapsing strategy

- **App header**: nav links collapse into a menu button below 1024px. The plugin badge is always visible and shortens to the plugin's short name.
- **Packet review**: three regions → two (panel overlays) below 1280px → one (documents in a select) below 1024px.
- **Approvals**: queue + preview down to 1024px, then the preview stacks over the queue.
- **Tables**: never hide columns silently. Below 768px, rows become stacked label/value lists.

## Accessibility and Motion

Target **WCAG 2.1 AA** on every screen.

- **Contrast**: only the pairs listed in Colors. Text is at least 4.5:1. Control borders, the focus ring and meaningful icons are at least 3:1.
- **Keyboard**: everything works by keyboard alone. Tab order follows reading order, focus is always visible (Elevation level 3), and "Skip to main content" comes first. In the issue list, arrow keys move between issues and Enter opens the citation.
- **Screen readers**: landmarks (`header`, `nav`, `main`, `complementary`), one `h1` per page, real `<button>` and `<a>` elements, and table semantics for tables. Status tags expose their text label. Live regions announce review progress and toasts.
- **Zoom and reflow**: layouts survive 200% zoom and 320px reflow without losing content.
- **Time limits**: nothing a person needs to read disappears on a timer unless it can be paused or brought back. Approval deadlines show an absolute time ("Escalates at 3:15 PM"), not only a countdown.
- **Forms**: every field has a visible label, errors are announced and linked to their field, and dropped files are announced ("2 files added").

### Motion

- Durations are 150ms for small state changes (hover, toggle) and 200ms for panels, dialogs and toasts. Easing: `cubic-bezier(0.2, 0, 0, 1)` entering, `cubic-bezier(0.4, 0, 1, 1)` exiting.
- Motion only explains a change in position (a panel slides from where it lives). No decorative, looping or parallax motion.
- With **`prefers-reduced-motion: reduce`**: no sliding or scaling. Panels, dialogs and toasts appear instantly or with a fade of 150ms or less. Spinners are replaced by a static "Working…" label next to the step list.

## Iteration Guide

Prompts and rules for agents building EnrollCheck screens. Read this whole file first, then build one component or screen at a time, naming components by their `components:` token.

1. **Tokens only.** Every color, size, radius and spacing value comes from the front matter. If something is missing, stop and propose a DESIGN.md change before building.
2. **Default text is `{typography.body}`.** Use `body-sm` only for metadata.
3. **Every status** follows "EnrollCheck patterns" a and i: tone by who has to act, plus Lucide icon and text label.
4. **Check every screen** for keyboard-only use, a visible focus ring, 200% zoom, `prefers-reduced-motion` and `(pointer: coarse)` sizes.
5. **Copy**: sentence case and plain words (pattern h, including the glossary). Internal names appear only in the audit log's technical details.
6. **Lint** with `npx -y @google/design.md@0.4.0 lint DESIGN.md` after editing this file.

### Screen prompts

- **New packet**: "Build the New packet page in one 680px column. Step 1: choose the checklist (a radio list of installed plugins by display name). Step 2: the applicant form, built from the plugin's applicant fields (UI-01). Step 3: `file-dropzone` with the accepted-files list (UI-02). One primary 'Start review'. After starting, show the plain-language progress steps (UI-04) and then open Packet review."
- **Packet review**: "Build the Packet review page. Page header: applicant name (`heading-lg`), plugin as text ('Checked against: …'), and a who-has-to-act summary (pattern a). If document requests are waiting, show a notification-info with a link 'Review in Approvals'. Tabs: Issues · Requirements · Documents. Issues: one `list-group` per document, each row an issue row (pattern b), with UNVERIFIED issues in their own 'Needs a human look' group (UI-06). Requirements: the checklist with one status per requirement. Citations open in the side panel (pattern c)."
- **Approvals**: "Build the Approvals page. Tabs per state (pattern d) with counts. A queue `list-group` of document requests, two lines per row (applicant name and waiting time; recipient and status). Selecting a row shows the full email exactly as it will be saved: To, Subject, body in `body` at 680px max. Footer: secondary 'Reject' (dialog with a required reason) and primary 'Approve'. After approving, show a success toast and move the row to its new state."
- **Audit log**: "Build the Audit log for one packet. A chronological timeline grouped by day, oldest first, with a newest-first toggle. Each event shows its time, icon, plain label, one-line summary and actor. 'Show technical details' (collapsed by default) reveals IDs and the raw JSON in a `code-block`. Filters by event type, plus a ghost 'Download raw log' (UI-10)."
- **Sign in**: "Build the Sign in page (UI-13, AC-01). Signed-out people see only this page: every other route shows it in place and keeps its URL. `app-header` with 'EnrollCheck' and the `plugin-badge` ('All checklists'), no navigation or user menu. One 400px column: 'Sign in' as the `h1` (`heading-lg`), then `input` fields 'Email' (type email) and 'Password' with labels above, then a primary 'Sign in'. A wrong email or password shows a notification-danger above the form with the server's message; the email stays filled in, the password is cleared and focus moves to the notification. After signing in, open the page the person asked for, if their role may see it (pattern k). An expired session (AC-05) brings the same page back with a notification-info 'You were signed out after a period of inactivity. Sign in again to continue.'"
- **States**: "Add empty, loading (skeleton) and error states to every list, table and panel on this screen, as defined in Components."

## Known Gaps

- **Dark theme** isn't defined. Don't invert the light tokens; a dark theme needs its own validated pairs.
- **Charts, print styles, date pickers and multi-select** aren't specified. Specify them here before building.
- Lucide icon names were current when this was written. Check them against the installed version.

## EnrollCheck patterns

Everything in this section uses only the tokens and components defined above.

### a. Statuses: color says who has to act

A status is always a `status-tag-*`: icon + text label + tone. Color is never the only signal, and the label is the accessible name.

| Status | Tone (who acts) | Icon (Lucide) | Meaning |
|---|---|---|---|
| Missing | danger (family or employee) | `file-x` | A required document isn't in the packet |
| Expired | danger (family or employee) | `calendar-x` | The document is past its valid period |
| Needs signature | danger (family or employee) | `pen-line` | A required signature is missing |
| Doesn't match | attention (staff) | `equal-not` | Information differs between documents |
| Late | attention (staff) | `calendar-clock` | A record is dated after its deadline (finding type LATE). It can't be fixed by providing a document, so staff decide what to do |
| Needs review | attention (staff) | `eye` | The second check still disagrees, or the issue has no valid citation (FR-27, FR-28) |
| Complete | success | `circle-check` | The requirement is met |
| Not applicable | neutral | `circle-minus` | The requirement doesn't apply to this applicant (appliesWhen is false, FR-05) |
| Not checked | neutral | `circle-dashed` | The review stopped before this was checked |
| *(reserved)* Expiring soon | warning | `clock-alert` | Not used in v1. Kept for a future non-blocking state |

- **Who-has-to-act summary** (packet header and packet list): up to three plain lines, each with its tag tone and a count. "Family needs to provide 2 documents" (danger), "You need to decide on 1 issue" (attention), "4 requirements complete" (success). The word for the person comes from the plugin's applicant role, e.g. "Family" or "Employee", and defaults to "Applicant".
- **Overall packet order** (most urgent first): Missing > Expired > Needs signature > Doesn't match > Late > Needs review > Complete.
- **Requirement checklist** (Packet review → Requirements): one row per requirement in plugin order. Each row has its plain name from the plugin, its single worst status tag, and the documents it looked at. Not applicable rows come last and are collapsed under "Not applicable (n)".

### b. Issue row

A row in a `list-group`, `{spacing.md}` / `{spacing.lg}` padding, with hover `{colors.surface-hover}`. Top to bottom:

1. **Status tag** + **what's wrong** in `{typography.body-medium}`: "The physician's exam form is missing", "The signature is missing on the consent form".
2. **Which document**, in `{typography.body}` `{colors.ink-muted}`: the document's name, or "Not in packet".
3. **Rule citation**, on one line in `{typography.body-sm}`: the rule name as a link (it opens the side panel), then the rule ID, then the regulation source. Example with illustrative values: "Physical exam on file · Rule DC-02 · [section label from the plugin]". Rule IDs and sources always come from the plugin; the UI never invents them.
4. **Evidence**, in `{typography.body-sm}`: "Page 2 of [document]: 'Date of exam: 03/03/2025'". The "Page 2 of [document]" part is a `link` that opens the document viewer at that page with this issue's quote highlighted (pattern m). Masked values stay masked (pattern g). A MISSING issue shows "Looked in: [document list]" instead, with no link.
5. **Second check**, in `{typography.body-sm}`, with an icon:
   - "Double-checked" (`shield-check`, `{colors.success-fg}`): VERIFIED.
   - "Second check still disagrees" (`shield-alert`, `{colors.attention-fg}`): UNVERIFIED after FR-14's limit of 2 revision rounds. The issue's tag becomes Needs review, and it moves to the "Needs a human look" group (FR-27, UI-06).
   - "Not double-checked yet" (`shield`, `{colors.neutral-fg}`): PROPOSED, while the review is still running.

**Unsupported issues (FR-28).** If an issue's citation doesn't resolve (its rule isn't in the active plugin, or its passage isn't in the corpus), it is **still shown**, never hidden:
- The row gets a 1px dashed `{colors.border-control}` border inside the group.
- Next to its status tag sits a neutral tag with `link-2-off` and the label "No valid citation".
- The citation line reads "No rule was found for this issue. Check it yourself before acting on it."
- It never goes into a document request: only double-checked issues do (FR-15, D16). A secondary "Mark as reviewed" button opens a dialog with an optional note. The mark clears the unsupported flag and is logged.

**Dismissing an issue (UI-07).** Once the review has finished, every shown issue has a ghost "Dismiss issue" button at the end of its row (`circle-x`).
- It opens a `dialog` "Dismiss this issue?" with the issue's sentence repeated in the body, a required `textarea` "Why is this issue wrong? (required)", helper text "Your name and reason are saved in the audit log.", and a footer with ghost "Cancel" and primary "Dismiss issue". An empty reason shows an inline error on submit.
- A dismissed issue counts for nothing: it leaves its group and the who-has-to-act summary, and moves to a collapsed "Dismissed (n)" disclosure at the end of the Issues tab. There each row shows the issue's sentence and "Dismissed by Sam Rivera: wrong document type", in `{typography.body-sm}` `{colors.ink-muted}`, with no status tag.
- Dismissing can't be undone in v1. While the review is still running, the button isn't shown.

### c. Citations open in a side panel

- Choosing a rule name opens the `side-panel` without leaving the review. The issue list keeps its scroll position and selection.
- Panel content: the rule name as the title; the rule ID and regulation source in `{typography.body-sm}`; the excerpt in `{typography.body}` at max 680px, with the cited passage in `evidence-highlight`; "Why this applies" in one plain sentence; and a link "Open full regulation (opens in a new tab)".
- Opening another citation replaces the content instead of stacking a second panel. Esc or "Close panel" closes it and returns focus to the link.
- The panel shows the excerpt's source and its version or date, as the plugin provides them.
- **Source of a citation (UI-14).** Every citation says where its passage comes from, in `{typography.body-sm-medium}` before the rule name in the issue row and above the title in the panel: **"Regulation"** for the checklist's shared regulations, **"Your policy"** for the organization's own policy documents (requirements section 8). A "Your policy" panel shows the policy document's name as its source and has no "Open full regulation" link. The two labels differ in words only, never in color.

### d. Approvals

Every outbound email is a **document request** (see the glossary), and every document request waits for a person (FR-16). The approval states follow the SPEC state machine one to one, and there is no "timed out" state. Labels, tones and icons are in pattern i ("Action status → approval state"). Where each state appears:

- **PROPOSED**: never in the approval queue. It appears only in the audit log, and in report.html for a review that stopped before approval.
- **PENDING_APPROVAL** ("Waiting for approval"): in the queue, actionable.
- **APPROVED** ("Approved"): shown briefly in the preview, until the outbox write finishes.
- **EXECUTED** ("Saved to outbox"): read-only, on the Outbox screen (pattern l), not in the Approvals tabs.
- **REJECTED** ("Rejected"): read-only, always with the reason.
- **ESCALATED** ("Escalated"): in the queue for admins, always with why.
- **WITHDRAWN** (see the glossary): never in the queue, the packet or the outbox; audit log only (pattern e). Deciding on one is refused with "This document request was withdrawn. Nothing will be saved to the outbox."

- **Tabs**: Waiting for approval · Escalated · Rejected, each with a count. Approved document requests leave Approvals and appear on the Outbox screen.
- **Queue**: a `list-group`, not a table, so nothing wraps in the narrow column. Each row is one button that selects it (selected: `{colors.surface-selected}` and the 3px ink left bar). First line: the packet's applicant name in `{typography.body-medium}`, and the waiting time ("Waiting 12 min") or decision time on the right. Second line, in `{typography.body-sm}` `{colors.ink-muted}`: the recipient ("To" role, name or email), then the status tag and approval-reminder badges on the right. FR-17 approval reminders show as a neutral `bell` tag, "Approval reminder 1 of 2" (UI-09).
- **Preview**: the full email exactly as it will be saved: To, Subject, body in `{typography.body}`, and the issues it is based on as links. Personal data follows pattern g. The preview header says "Sensitive details are hidden here and in the email" when that's true.
- **Actions** (Waiting for approval only), right-aligned in the preview footer:
  - `button-secondary` **"Reject"** opens a `dialog` "Reject this document request?". It has a required `textarea` "Reason (required)", helper text "The reason is saved in the audit log.", and a footer with ghost "Cancel" and primary "Reject". An empty reason shows an inline error on submit.
  - `button-primary` **"Approve"** records the decision with the signed-in user (FR-16, UI-08). Then a success toast says "Approved. The document request was saved to the outbox."
  - `button-secondary` **"Edit draft"** sits at the left end of the same footer (UI-08 edit, FR-19). It turns the body into a `textarea` (same 680px width, at least 12 rows) holding the draft, with helper text "Your edited version is saved to the outbox, and the change is recorded in the audit log." The footer becomes ghost "Cancel editing" and primary "Approve edited version"; Reject isn't offered while editing (reject the original instead). An empty draft shows an inline error. To, Subject and the linked issues can't be edited.
- **Escalated** items say why in one line: "No decision after 2 approval reminders. An admin needs to decide." An Org admin can still approve, edit or reject an escalated item, with the same footer as a waiting one; Staff can't, so for them the footer is hidden (UI-15) and the server answers 403 (DECISIONS "M3 line A", plan Q2).
- **Read-only items** show who decided and when: "Rejected by Sam Rivera at 2:14 PM: Wrong recipient."
- **Copy**: the button is "Approve". No label, toast or helper text in v1 says "send" or "sent". The word becomes "Sent" only if real delivery is ever added (FR-18).

### e. Audit log

- A chronological timeline of every step of one review (FR-20). It is grouped by day, oldest first, with a newest-first toggle. Each event is one compact row in a `list-group` (at least 48px): the time in `{typography.body-sm}` with tabular numerals (absolute local time with seconds and time zone; the date is the day heading above), the event icon, a plain label, a one-line summary and the actor. When the summary only repeats the label, the row shows the label alone.

| Event | Plain label | Icon (Lucide) | Actor shown |
|---|---|---|---|
| LLM request / response | Automated review step | `bot` | "Automated review" |
| Tool call | Looked up information | `wrench` | "Automated review" |
| Retrieval | Searched the regulations | `search` | "Automated review" |
| Verdict | Second check | `shield-check` / `shield-alert` | "Automated second check" |
| Approval decision | Decision | `user-check` | The person's name |
| Document request updated (an issue it asked about was dismissed) | Document request updated | `file-pen` | The person's name |
| Document request withdrawn (every issue it asked about was dismissed) | Document request withdrawn | `circle-x` | The person's name |
| Approval reminder (FR-17) | Approval reminder | `bell` | "EnrollCheck" |
| Escalation | Escalated | `circle-arrow-up` | "EnrollCheck" |
| Action executed | Saved to outbox | `inbox` | "EnrollCheck" |
| Sensitive detail shown (FR-30, Could) | Sensitive detail shown | `eye` | The person's name |
| Error | Problem | `circle-alert` | "EnrollCheck" |

- Summaries are plain: "Second check rejected issue 3: the quote wasn't found on the cited page."
- Dismissing an issue changes a document request that is still waiting (Waiting for approval or Escalated) and was based on it: the request is rebuilt from its remaining issues ("Document request updated: it no longer asks about issue 3"), or, when none remain, withdrawn ("Document request withdrawn: every issue it asked about was dismissed. Nothing was saved to the outbox"). The actor is the person who dismissed the issue. A decided request never changes.
- Dismissing a merged issue row (pattern b) is one dismissal: one row for all its issues, "Sam Rivera dismissed the issue “The consent form is missing”: it is in the folder", with a sentence its issues share named once (different sentences are listed: "the issues “…”, “…”"; the same goes for the document request rows), and at most one "Document request updated" or "Document request withdrawn" row for each request based on them.
- Each row ends in an icon-only ghost button (`chevron-down`, `aria-label` and tooltip "Show technical details", then "Hide technical details", with `aria-expanded`), collapsed by default. The details open inside the row, below it. They reveal internal component names (e.g. SessionActor, JudgeActor), IDs and seq numbers in `{typography.code}`, the model ID, tokens and latency, and the raw JSON in a `code-block`. Raw payloads follow pattern g.
- Filters: event type and actor. "Download raw log" downloads the JSONL file (UI-10). The audit log is read-only.

### f. Active plugin

- The `plugin-badge` is always visible in the `app-header`, on every page and at every width. The packet header repeats it as text: "Checked against: Childcare enrollment (Massachusetts)".
- Plugins provide content only: display name, applicant fields, document types, requirement and rule names, IDs, regulation excerpts and sources, and email template text. They never provide colors, fonts, icons, components, layout or CSS. The design system belongs to the core.
- The plugin for a packet is chosen once, on New packet. It is never switched as a side effect.

### g. Sensitive data masking

- Which fields are sensitive comes from the plugin's `sensitiveFields` in requirements.yaml (plugin API 1.3.0): `ssn`, `dob` or `health`. The UI never guesses from a field's name.
- Social Security numbers, dates of birth and health details (diagnoses, medications, allergies, immunization specifics beyond complete or incomplete) are **masked by default** everywhere: issues, evidence, previews, the side panel and the audit log.
- Masked formats: SSN "•••-••-1234" (last four only where the plugin allows it, otherwise fully masked); date of birth "••/••/••••"; health details "Health details hidden".
- Reveal is explicit and per field. A ghost button with `eye` and a specific label ("Show SSN", "Show date of birth", "Show health details") becomes "Hide SSN" (`eye-off`) once revealed. One press reveals one field.
- A revealed value is masked again after 60 seconds, or when the person leaves the view, whichever comes first (FR-29, Should). Each reveal is recorded in the audit log (FR-30, Could).
- Screen readers get the masked state as words ("Social Security number, hidden"), never the dots.

### h. Copy

- **Audience**: childcare directors, teachers and HR admins. Plain language, written like a helpful colleague, not a system.
- **Sentence case** for everything.
- **Buttons say exactly what happens**: "Start review", "Approve", "Reject", "Mark as reviewed", "Show SSN", "Try again", "Upload documents". Never "Submit", "OK", "Confirm" or "Proceed". In v1, never "Send" or "Sent".
- **Issues** name the document and the problem: "The signature is missing on the consent form", not "Signature validation failed".
- **Errors** say what happened and what to do, with no blame and no codes in the main text.
- **Dates** are written out ("Mar 3, 2026"). Numeric dates appear only inside quoted evidence and raw data.
- **Internal names** (SessionActor, JudgeActor, ReviewerActor, ApprovalActor, LlmClient, trajectory, tool names, model IDs, enum names like PENDING_APPROVAL) appear only inside the audit log's "Technical details".
- **CLI output** follows the same status labels, copy and masking rules (CLAUDE.md "UI and design").

**Glossary** (mirrors docs/requirements.md section 2):

| Say | Not | Meaning |
|---|---|---|
| Document request | reminder, reminder email, action | The email to a family or employee asking for missing or corrected documents. An Action in the SPEC |
| Approval reminder | reminder (alone) | The FR-17 nudge to the approver that a document request is still waiting |
| Escalated | timed out | No decision after the approval reminders, so an admin has to decide (FR-17) |
| Saved to outbox | sent | v1 writes approved emails to a local outbox and sends nothing (FR-18) |
| Withdrawn | cancelled, deleted | A document request that will never be decided or saved to the outbox: every issue it asked about was dismissed, or its review failed. It stays in the audit log |
| Issue | finding (in staff copy) | One problem found in a packet. "Finding" is fine in technical details |
| Second check | Judge | The automated check that verifies each issue |
| Double-checked | verified | The second check confirmed the issue |
| Needs review | unverified | A person has to decide (FR-27, FR-28) |
| Audit log | trajectory, audit trail | The record of every step and decision for one review |
| Checklist | plugin, domain | The set of requirements a packet is checked against, named by its display name. The Org admin screen that turns them on or off is "Checklists" |
| Organization | tenant, org | The customer that a person works for. Everything they see belongs to it |
| Org admin, Staff, Platform admin | ORG_ADMIN, STAFF, PLATFORM_ADMIN | The three roles, written this way in copy |

### i. SPEC enum mapping

How the enums in docs/requirements.md map to the statuses above. This table wins over any older mapping.

**Finding type → status tag**

| SPEC enum | Label | Tone | Icon |
|---|---|---|---|
| MISSING | Missing | danger | `file-x` |
| EXPIRED | Expired | danger | `calendar-x` |
| UNSIGNED | Needs signature | danger | `pen-line` |
| INCONSISTENT | Doesn't match | attention | `equal-not` |
| LATE | Late | attention | `calendar-clock` |

**Finding status → second check**

| SPEC enum | Shown as |
|---|---|
| PROPOSED | "Not double-checked yet" (`shield`, neutral) |
| VERIFIED | "Double-checked" (`shield-check`, success) |
| REJECTED (during revision rounds, or withdrawn) | Not shown to staff; audit log only |
| UNVERIFIED | Tag "Needs review" (attention, `eye`) and "Second check still disagrees" (`shield-alert`, attention), in "Needs a human look" (FR-27) |

**Action status → approval state** (where each state appears: pattern d)

| SPEC enum | Label | Tone | Icon |
|---|---|---|---|
| PROPOSED | Proposed | neutral | `circle-dashed` |
| PENDING_APPROVAL | Waiting for approval | attention | `clock` |
| APPROVED | Approved | success | `circle-check` |
| EXECUTED | Saved to outbox | success | `inbox` |
| REJECTED | Rejected | neutral | `circle-x` |
| ESCALATED | Escalated | attention | `circle-arrow-up` |

**Packet status → packet list tag**

| SPEC status | Label | Tone | Icon |
|---|---|---|---|
| Uploaded | Uploaded | neutral | `upload` |
| Reviewing | Reviewing | neutral | `loader` (static under reduced motion) |
| Needs approval | Needs approval | attention | `clock` |
| Done | Done | success | `circle-check` |
| Failed | Review stopped | neutral | `circle-alert` (with "Try again") |

### k. Organizations and roles

Every signed-in person works inside one organization (requirements section 4), and the interface shows only what their role may use (UI-15). Screens a role can't use are **hidden, never shown disabled**.

| Role | Primary navigation | Home |
|---|---|---|
| Staff | Packets · New packet · Approvals · Outbox | Packets |
| Org admin | Packets · New packet · Approvals · Outbox · Admin | Packets |
| Platform admin | Organizations | Organizations |

- **Admin** opens the Org admin area. It has a secondary navigation of `tab`-styled links under its page header, listing only the admin screens that exist: Users · Checklists · Knowledge · Requirements · Settings · Model connection.
- A platform admin sees no packet, issue, approval or audit screens, because they can't read organization data (TI-07).
- Opening a route the role can't use shows the regular Not found page, so a hidden screen can't be discovered by its URL. The server refuses the call as well (AC-04); the page never relies on hiding alone.
- The organization's name is always in the `app-header` user menu (requirements section 5). Pages don't repeat it.
- Copy names roles as "Platform admin", "Org admin" and "Staff" (pattern h glossary).

### l. Outbox and admin screens

**Outbox** (requirements section 5, FR-18): every document request that was approved and saved to the outbox, newest first.
- Same two-region layout and queue rows as Approvals (pattern d), read-only, with no tabs. The queue row's right side shows "Saved Mar 3, 2026, 2:14 PM".
- A `notification-info` under the page header: "EnrollCheck doesn't email anyone yet. Approved document requests are saved here so you can check them." This is the requirement's "simulated" label; the copy rule against "send" and "sent" still holds.
- The preview shows To, Subject, the body, the issues it is based on, "Approved by Sam Rivera at 2:14 PM" and, when the server says so, "Edited before approval by Sam Rivera". The file name (`outbox/...`) appears only in a collapsed "Technical details".
- Empty: "Nothing in the outbox yet" / "Approved document requests appear here."

**Admin area** (Org admin only, pattern k): page header "Admin" (`heading-lg`) with the tab-styled links under it. Each admin screen is one `list-group` or data table, a primary action in the page header, and dialogs for changes. Changes apply right away and end in a success toast; there is no separate save step.

- **Users** (AC-03, AC-06): a data table with Name (and email below it in `{typography.body-sm}` `{colors.ink-muted}`), Role ("Org admin" or "Staff"), Status, Last signed in, and a ghost "Edit" per row. Status is plain text "Active", or a neutral status tag "Disabled".
  - Primary "Add user" opens a `dialog` "Add a user": Name, Email, Role (radio: Staff, Org admin) and Initial password (at least 12 characters, helper "Share it with them in person. EnrollCheck doesn't email anyone yet."). Footer: ghost "Cancel", primary "Add user".
  - "Edit" opens "Edit Sam Rivera": Name, Role, and Status (radio: Active, Disabled; helper "A disabled user can't sign in. Their past decisions stay in the audit log."). Footer: ghost "Cancel", primary "Save changes".
  - Your own row can't be disabled or demoted: those options are left out of your own Edit dialog, with the helper "You can't disable or demote your own account." The server enforces it too.
- **Checklists** (PI-01): a `list-group` of every installed checklist by display name, with "On" (success tag `circle-check`) or "Off" (neutral tag) and a secondary "Turn on" or "Turn off" at the end of the row.
  - "Turn on" applies right away. "Turn off" opens a `dialog` "Turn off Childcare enrollment?": "Staff can't start new packets with this checklist. Existing packets, approvals and audit logs stay." Footer: ghost "Cancel", primary "Turn off".
  - When every checklist is off, New packet shows an empty state: "No checklists are turned on" / "An Org admin can turn them on in Admin → Checklists."
- **Knowledge** (KL-01, KL-02): the organization's own policy documents, per checklist. Intro line under the screen heading: "Your own policies, handbooks and templates. Reviews with that checklist cite them as "Your policy". Only your organization can use them."
  - One `list-group` per checklist that is on, titled with its display name, with a secondary "Add policy documents" in the group's title row. It opens a `dialog` "Add policy documents to Childcare enrollment" holding a `file-dropzone` (PDF, TXT or MD, no document types), with ghost "Cancel" and primary "Add documents".
  - Each row: file name in `{typography.body-medium}`; "Added by Jordan Lee on Mar 3, 2026 · 240 KB" in `{typography.body-sm}` `{colors.ink-muted}`; the indexing status; and a ghost "Remove".
  - Indexing status, as status tags: "Waiting to index" (neutral, `clock`), "Indexing" (neutral, `loader`), "Ready · 18 passages" (success, `circle-check`), "Couldn't index" (attention, `circle-alert`, since an admin has to act) with the server's reason on the line below. Indexing runs in the background (DR-12). The list updates on its own while anything is waiting or indexing, and status changes are announced politely (`aria-live="polite"`).
  - "Remove" opens "Remove staff-handbook.pdf?": "Reviews stop using its passages right away. Earlier issues keep their citations in the audit log." Ghost "Cancel", primary "Remove".
  - Empty group: "No policy documents for this checklist yet." With every checklist off, the screen shows the empty state "No checklists are turned on" with a link to Admin → Checklists.
- **Organizations** (platform admin home, AC-03, TI-07): page header "Organizations" with primary "Create organization".
  - A data table: Name (a link to the Organization page), Users (a count), Checklists on (display names, comma-separated, or "None"), Created. An organization being deleted has a neutral status tag "Deleting" (`loader`) after its name; one whose deletion stopped, an attention tag "Deletion stopped" (`circle-alert`), since a platform admin has to act. A deleted organization leaves the table.
  - "Create organization" opens a `dialog` "Create an organization": Organization name, then a fieldset "First Org admin" with Name, Email and Initial password (same rules and helper as Users). Footer: ghost "Cancel", primary "Create organization". The success toast says "Created Maple Grove Services. Jordan Lee can sign in now."
  - Below the table, a section "Installed checklists" (`heading-md`): a `list-group` with each checklist's display name, its version and "120 regulation passages" in `{typography.body-sm}` `{colors.ink-muted}`, and its ingest status: "Ready" (success), "Ingesting" (neutral, `loader`), "Not ingested" or "Couldn't ingest" (attention, with the reason below). Shared regulations are ingested outside the web app (KL-06), so this list is read-only.
- **Organization page** (platform admin, TI-07, DR-15, DR-16): counts only, never the organization's packets, people or knowledge. A "Back to Organizations" link, then the page header: the organization's name as the `h1` and "Created Oct 29, 2026" in `{typography.body-sm}` `{colors.ink-muted}`.
  - A `list-group` with two rows: "Users" with the count, and "Checklists on" with the display names or "None".
  - A section "Usage" (`heading-md`): a data table of the last three months, newest first: Month ("December 2026"), Reviews, Model calls, Input tokens, Output tokens, as `tabular-nums` with thousands separators. Helper below the heading: "Calendar months in UTC."
  - A section "Delete organization" (`heading-md`) at the end of the page: "Removes the organization with its users, packets, documents, policy documents, approvals, audit logs and files. Everyone in it is signed out right away. This can't be undone." and a secondary "Delete organization". It opens a `dialog` "Delete Maple Grove Services?" with the same sentence and an input "Type the organization's name to confirm" (helper: the name in `{typography.body-sm-medium}`). Footer: ghost "Cancel", `button-danger` "Delete organization". A name that doesn't match shows the server's inline error "Type the organization's name exactly as it is shown." Success toast: "Deleting Maple Grove Services."
  - Once a deletion is requested, the section holds its status instead, updating on its own and announced politely (`aria-live="polite"`): a notification-info "Deleting this organization" with "Step 3 of 6: removing files. People in it can't sign in any more." The steps: stopping its reviews, removing graph data, removing files, removing records, checking that nothing is left, a final check. If the deletion stops, a notification-danger "The deletion stopped" with the server's sentence, "The organization stays locked until the deletion finishes." and a ghost "Try again". When it is done, a notification-success "Maple Grove Services was deleted." with "Removed 1,204 records, 312 graph nodes and 18 files." and a link "Back to Organizations".
  - An organization that doesn't exist (or no longer does) shows the regular Not found page.
- **Requirements** (KL-04, KL-05): one `list-group` per checklist that is on, with a secondary "Add a requirement" in the group's title row. Intro line: "Your organization can add requirements or make the checklist's stricter, never looser. Each change cites one of your own policy passages."
  - Each row: the requirement ID and description in `{typography.body-medium}`; its checks as plain sentences in `{typography.body-sm}`, written by the server ("Must be on file", "Signed by the provider", "No older than 12 months"); and "From the checklist" or "Added by your organization" in `{colors.ink-muted}`.
  - A check with a limit (a validity window or a deadline) has a ghost "Make stricter" next to it. A tightened check reads "No older than 6 months (checklist: 12 months) · Based on your policy", with a ghost "Undo" that restores the checklist's value.
  - "Make stricter" opens a `dialog` "Make DC-02 stricter": a number field labeled by its unit ("Valid for (months)", "Within (business days)") that must be lower than the checklist's value, helper "The checklist allows 12 months. Enter a lower number.", and a required "Your policy passage" select. Footer: ghost "Cancel", primary "Make stricter". A value that isn't lower shows the inline error "Enter a number lower than 12. Organizations can only make requirements stricter." (KL-05); the server refuses it too.
  - "Add a requirement" opens "Add a requirement to Childcare enrollment": Description, Document type (select from the checklist's document types), and the required "Your policy passage" select. It means "a document of this type must be on file". Footer: ghost "Cancel", primary "Add requirement". An added requirement has a ghost "Remove" that asks first.
  - With no READY policy document for the checklist, the dialogs say "Add a policy document in Admin → Knowledge first, so this change can cite it." with that link, and offer no primary action.
- **Settings** (requirements section 5, DR-17): one 680px form, not a dialog: Organization name, Email sender name (helper "Shown as the sender of document requests."), Escalation contact name and email (helper "Escalated document requests go to this person."), and Time zone (a select; helper "Times in EnrollCheck and its emails use this zone."). One primary "Save settings" at the end; success toast "Settings saved." Errors follow the form rules (Inputs and forms).
- **Model connection** (LM-03, LM-05 to LM-08): one section per role, "Reviewer" and "Second check", each a `list-group` card.
  - Without its own connection, the card says "Uses the platform default: [provider] [model ID]" and offers a secondary "Connect your own model".
  - With one: provider, model ID, base URL, "API key saved" (never the key or any part of it, LM-07), the capabilities from its last test ("Tool calling · JSON output"), and "Tested Mar 3, 2026". Ghost "Edit" and ghost "Use the platform default" (asks first).
  - The connect or edit form opens in a `dialog`: Provider (radio: Anthropic, OpenAI-compatible), Base URL (OpenAI-compatible only; helper "Must start with https://."), Model ID, API key (type password; when editing, helper "Leave empty to keep the saved key." while the provider and base URL are unchanged; once either changes, the key is required again and the helper says "Enter the API key again: the provider or base URL changed."). Footer: secondary "Test connection", ghost "Cancel", primary "Save connection".
  - "Test connection" runs the capability check (LM-06) and shows the result above the footer: a notification-success "The model answered a tool call and returned valid JSON." or a notification-danger with the server's problems. "Save connection" stays enabled; pressed before a passing test of the current values, it shows the inline message "Test the connection first." next to it. The server tests again on save.

### m. Document viewer

The **Document viewer** (Should) opens one document of a packet at a page: `/packets/{id}/documents/{docId}?page=2&issue={findingId}`.
- Page header: the document's label as `h1` (`heading-lg`), "File: intake.pdf · 4 pages" in `{typography.body-sm}` `{colors.ink-muted}`, a link "Back to [applicant name]" above it, and a ghost "Download original" (`download`), which is logged as a reveal (FR-30) and available once the review has finished.
- Below it, a pager: secondary "Previous page", "Page 2 of 4" (`aria-live="polite"`), secondary "Next page". Arrow buttons only, no page-number input.
- The page text in `{typography.body}` at 680px, keeping its line breaks. Quotes behind issues are `evidence-highlight` marks. When opened from an issue, that issue's first highlight scrolls into view and a notification-info above the text names it: "Highlighted: The physical exam is more than 12 months old." with a link back to the issue.
- Sensitive ranges from the server are masked inline (pattern g), each with its own reveal button.
- Loading uses skeleton lines; a page that has no text says "This page has no text that EnrollCheck could read."

### j. Static report (report.html)

report.html is a **developer and CLI artifact** (D6): a static, read-only page per review session, built from report.json and the trajectory. Staff use the web app. The report uses only the tokens and components above.

- **One self-contained file.** CSS, the small script, the Lucide icons and the fonts (Inter 400/500/600 and JetBrains Mono 400, Latin subset) are embedded, so it opens offline. No CDN.
- **Layout.** `app-header` with "EnrollCheck" and the `plugin-badge` only (no navigation or user menu). Page header: packet ID as the one `h1` (`heading-lg`), overall status tag, the who-has-to-act summary, "Checked against: …", and the review date and time. No primary action. Tabs: Issues (n) · Document requests (n) · Audit log (n).
- **Issues** follows the packet review layout (pattern b, citation side panel). **Document requests** is a read-only table with the pattern d states. **Audit log** follows pattern e, with the oldest-first / newest-first toggle.
- **Plugin badge** shows the plugin ID until the plugin API has a display name.
- **A review that stopped** never shows Complete. Where it has no issue, the overall status and each document show the neutral "Not checked" tag.
- **Masking (replaces pattern g in this file only).** A static file can't record a reveal, so masking is per item:
  - Evidence quotes are hidden by default. A ghost "Show evidence" (`eye`) reveals one issue's evidence and becomes "Hide evidence" (`eye-off`). Hidden evidence reads "Evidence hidden" to screen readers.
  - "Show technical details" stays collapsed by default. Raw payloads, which include page text, appear only inside it.
  - Revealed items hide again after 60 seconds. Reveals aren't logged, because the page is static.
  - This is acceptable only because every packet is synthetic (SPEC NFR-08). The web app keeps pattern g.
- Issue descriptions and the second check's reasons are shown as the automated review wrote them, and they may contain values from the documents.
