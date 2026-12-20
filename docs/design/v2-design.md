# v2 visual redesign

Status: **built** as version 2.0 (see `docs/plan.md`, "v2 — visual redesign", for what was built and where it differs from this note). Version 2.1 added status colours and the Sort dropped & on-hold screen: see [Added in 2.1](#added-in-21). Version 2.2 added Worth another try: see [Added in 2.2](#added-in-22). Neither is in Figma.

Figma file: <https://www.figma.com/design/KfHGwiMRuTaAqrIS8w6Nnq>

## When to start building v2

Don't start until all of these are true:

1. **Phase 5 is finished and merged into `main`.** Phase 5 covers the polish and weight tuning, the empty and error states, and the release-signed APK (see `docs/plan.md`).
2. **The remaining open items after Phase 5 are done**, and the app works the way you want on your phone.
3. **You're happy with how the recommendations behave.** v2 changes only the look. Changing how picks are chosen while the screens are being rebuilt makes both harder to check.

Then:

- Start from an up-to-date `main` in a fresh branch. Bring this note across first, by merging this branch (`claude/v2-design-f51f1c`) or copying `docs/design/` over.
- Phase 5 adds empty and error states after this design was made. Give them the v2 colours and type rather than redesigning them, and compare them with the States frames in Figma.
- Build in the order under "What building it in Compose involves" below. The app should keep working after each step, so it can stop partway at any time.

| Page | What's on it |
|---|---|
| Read me | The three directions side by side, and the generated cover-art sheet |
| **★ v2 — Cover Stage × Paper colours** | **The chosen design**: every screen in light and dark, the v2 token board, and a components sheet with Compose notes |
| A · Cover Stage / B · Paper / C · Pop Panel | The three original directions, each with its own token board, all screens and a states sheet |

The cover art is original generated artwork (one sheet of six illustrations, cropped), and the series titles are made up. No real covers are used.

## Why a redesign

What made v1 feel basic:

- **No colour of its own.** v1 uses Android's wallpaper colours (dynamic colour) and falls back to stock indigo. On most phones that comes out grey.
- **Covers are tiny.** They are 48–64 dp thumbnails in lists, even though the art is the most attractive thing the app has.
- **Everything uses the same stock pieces.** Each screen is a top bar, cards and text in default Material 3 sizes, so no screen leads with anything.
- **Dense text where a picture would help.** The "why" reasons are bullet text, the Series Detail numbers are long lines like "AniList: score 82% · 120K members", and the Library is a plain list.

What you asked for: covers should lead the For You screen; the moods you picked were bold cover art, calm and minimal, and playful and colourful; and the grey colour style and the plain Library bothered you.

## The three directions

- **A · Cover Stage** (bold cover art): dark-first, like a streaming app. The #1 pick is a full-bleed cover "hero" with its reasons on top of the art, and a 2-column grid of big covers follows. Ember-orange accent; heavy Manrope type.
- **B · Paper** (calm and minimal): warm paper and ink, like a book app. One large cover at a time, Newsreader serif titles and italic "why" lines, thin lines instead of boxes, one terracotta accent.
- **C · Pop Panel** (playful and colourful): swipe through one big card at a time. 2 dp comic outlines, hard offset shadows, and colour-coded stickers for reasons, genres and statuses. Bricolage Grotesque type.

## Chosen: A's layout with B's colours

You picked **A · Cover Stage for layout, type and shapes, with B · Paper's colour scheme**. A's layout is unchanged; only the colours moved over. The few colours that weren't tokens moved too: the cover gradient is now B's warm ink instead of blue-black, the sparkle and star highlights are terracotta and warm gold, and the Rate Finished glow is terracotta. Every screen exists in light and dark. The app follows the phone's light/dark setting, and it no longer uses wallpaper colours, so it never turns grey.

### Colour tokens

The Figma variable collection is "v2 · Cover Stage × Paper". The middle column is the Material 3 colour-scheme slot each colour goes into.

| Token | Material 3 slot | Light | Dark |
|---|---|---|---|
| Paper (background) | `background` | `#F4EFE6` | `#161412` |
| Surface | `surface`, `surfaceContainer` | `#FBF8F2` | `#1E1B18` |
| Surface high | `surfaceContainerHigh` (chips, tonal buttons, segmented track) | `#EAE3D6` | `#2A2622` |
| Ink | `onBackground`, `onSurface` | `#1F1B16` | `#EDE6DA` |
| Ink muted | `onSurfaceVariant` | `#6A6257` | `#A69D90` |
| Hairline | `outline`, `outlineVariant` | `#D8CFBF` | `#3B3530` |
| Terracotta | `primary` | `#9C3D24` | `#E59A80` |
| On terracotta | `onPrimary` | `#FFFFFF` | `#2E1007` |
| Terracotta wash | `primaryContainer`, `inversePrimary` | `#F3DDD2` | `#4A2418` |
| On wash | `onPrimaryContainer` | `#5C2010` | `#F6D5C8` |
| Sage | `tertiary` (the "why" sparkle icons) | `#4E6B4A` | `#A8C3A3` |
| Trend up | extra colour `trendUp` | `#4E6B4A` | `#A8C3A3` |
| Cover scrim | extra colour `scrim`; text on it is always white | `#16130F` | `#0E0C0A` |

Fixed highlight colours on covers: sparkles `#E59A80` and rating star `#E9B872`. These sit on the dark scrim in both modes.

**Contrast check (WCAG AA, at least 4.5:1 for text):** every text/background pair passes in both modes. The lowest are muted text on surface-high (4.71 light) and terracotta on paper (5.9 light). White text on the cover scrim is about 16:1. The snackbar "Undo" now uses the wash colour (M3 `inversePrimary`), because terracotta on the dark snackbar failed. That fix is applied in the v2 States frames.

### Type: Manrope

| Style | Size / line height | Weight | Used for |
|---|---|---|---|
| Display | 32/36, −2% tracking | ExtraBold | Screen titles ("For You", "Library") and the Detail title |
| Headline | 24/30, −1% | ExtraBold | Hero title (28/32), section titles (20) |
| Title | 17/22 | Bold | Card titles, list titles |
| Body | 14/20 | Regular | Reasons, synopsis, explanations |
| Label | 13/16 | SemiBold | Chips; buttons use 14 Bold |
| Caption | 12/16 | Medium | Info lines, counts, chart labels |

### Spacing, corners, touch targets

- Spacing steps: 4 · 8 · 12 · 16 · 24 · 32 dp. Screen margin 16, card padding 16, gaps of 8 or 12 inside cards.
- Corners: covers 12–16, cards 20, the hero card 24, and chips and buttons fully round (pill).
- Touch targets: 48 dp or bigger. Icon buttons are 48 and score buttons 56. Some things look smaller (36 dp chips, 40 dp buttons, the 32 dp "⋯" on grid covers), but Material 3 Compose components already give them a 48 dp tap area (`minimumInteractiveComponentSize`). Keep using those components, or add that modifier to custom clickables.
- Designed at 360 dp wide, the narrowest common Android width. Everything stretches to 412 dp with no layout change.

## Screen notes

Every screen keeps everything v1 shows and does; only the look and arrangement change.

**Navigation.** The app goes from five bottom tabs to four: **For You · Genres · Library · Settings**. Import moves to the empty Library (its main button), to a Settings row ("Import from MangaFire"), and stays reachable from the import review. The active tab gets a terracotta-wash pill.

**For You**
- Header: "For You" plus the "Top 20 of N Korean series you haven't read" line, and a filter (tune) button.
- Filter chips: Ongoing, Completed, and Any length ▾ (minimum chapters), as today.
- **#1 pick = hero card**: the cover fills the card and a dark gradient sits behind the text. It shows a "#1 PICK FOR YOU" pill, the title, the info line, up to 3 reason lines with sparkle icons, the **Add to library** button, and a **Not interested** (thumb-down) button.
- **#2–#20 = 2-column cover grid**: a rank badge on each cover, a "⋯" menu with Add to library / Not interested, a 2-line title, and the first reason.
- Tap any cover to open Series Detail. "Not interested" hides the card at once and shows the Undo snackbar (see States).
- Kept from v1: the empty-library message ("these are simply popular…"), "nothing matches these filters", the unknown-chapter-count note, the loading, no-catalogue and failed messages.

**By Genre**
- The genre picker is pill chips with your share of each genre ("Action 38%"), ordered by your history. Selected chips are filled terracotta with a tick.
- A segmented control for "Has all of them / Has any", plus Clear; the same status and length chips as For You.
- Results are horizontal cards: cover 84×120, rank, title, info, first reason, a tonal **Add** button and a Not interested button.

**Series Detail** (full scroll)
- The top is an edge-to-edge cover backdrop with a gradient, with back and ⋯ buttons floating on it. Over the art: genre line, title, other titles, and "Ongoing since 2021 · ~142 chapters".
- Then: **Add to library** + **Not interested** (or the "In your library · Reading · ch 88 · ★ 9 · Edit" card, or "You said you're not interested… · Show again"; both are in States).
- **Why it's recommended** in a terracotta-wash card.
- Genres & tags as outline chips, with the extra tags as a muted line.
- **The numbers** as a 2-column grid of stat tiles: AniList score, MangaUpdates rating, MU chart position (with "up from #48" in sage), MangaDex follows, and the 30-day changes. These replace v1's long text lines.
- **Popularity, last 90 days** card: AniList / MangaDex / MU chart switch, a line chart with a soft fill under it, the latest value in a label, date labels at both ends, and the plain-language caption. Ranking charts stay drawn "upside down" so up always means better.
- About (6 lines + More), then **Open on AniList**.

**My Library**
- Header: "Library", a search button, and a star button with a badge showing how many series wait for a rating (opens Rate Finished).
- Status chips with counts: All, Reading, Completed, On-hold, Tried, Dropped, Plan to Read (2.1 adds Tried and a status dot on each chip). Then the sort and rating pickers and a grid/list toggle.
- **3-column cover grid**: rating badge on the cover, a reading-progress bar (sage when completed, terracotta while reading), title, and "Status · ch N". The list view keeps v1's rows for anyone who prefers it.
- An **Add** button floats at the bottom right. Tap a cover to edit it, as now.
- **Empty library**: a fan of three cover shapes with a book icon, "Your library is empty", an explanation, **Import MangaFire CSV**, and "Add a series".

**Rate Finished**
- Top bar: back, "Rate finished", "7 to go", and a segmented progress bar.
- A big cover with a soft terracotta glow, the title, and "Completed · 2017 · you read all 210 chapters". Swipe the card to skip, as now.
- "How good was it?" with **1–10 as two rows of five 56 dp round buttons**; the chosen score fills terracotta. Captions underneath: "1 · not for me" and "10 · all-time favourite". Then "Skip for now".

**Import** (lighter)
- File card: upload icon, "MangaFire export", the safe-to-repeat explanation, and **Choose CSV file**.
- Result card: "Imported <file>" with three tiles (added / updated / **to review**) and the "Matched by…" line.
- "Needs your review (N)": one card per row, with its CSV line, the reason ("Two series share this title"), candidates with mini covers and "This one", then "Other AniList link…" and "Leave out". The status dialog and AniList-link dialog stay as in v1.

**Settings** (lighter)
- Catalogue card: a status dot ("Series catalogue up to date"), the count and last check, **Refresh data now**, and the nightly note.
- One list card: Import from MangaFire, Export library backup, Restore a backup, Not interested (count), Removed series (count). Each row opens today's screen or section.

**States sheet**: the chart with not enough history (a ghost dashed line under a "Not enough history yet" message), the already-in-library card, the hidden card, the Undo snackbar, and the catalogue-loading placeholder.

## Added in 2.1

Not drawn in Figma; built straight in Compose in the v2 style.

### Status colours

Each library status has a colour, shown only as a dot next to the status's name (never on its own): the Library filter chips (the dot turns white on the selected terracotta chip), the grid tiles' "Status · ch N" line and list rows, the status chips on Edit and Add, the Add-to-library dialog, and the Series Detail "In your library" card. Plan to Read is a ring rather than a filled dot (nothing read yet). They live in `ExtendedColors.status`.

| Status | Light | Dark | Why this colour |
|---|---|---|---|
| Reading | `#9C3D24` | `#E59A80` | Terracotta, as the reading-progress bar |
| Completed | `#4E6B4A` | `#A8C3A3` | Sage, as the completed progress bar |
| On-hold | `#7E5D10` | `#E9B872` | Ochre, the star's gold family |
| **Tried** | `#3F6385` | `#9DBAD6` | Slate blue: the only cool colour, so it can't be mistaken for On-hold's ochre or Dropped's grey |
| Dropped | `#6A6257` | `#A69D90` | Ink muted |
| Plan to Read | `#6A6257` ring | `#A69D90` ring | Ink muted, outline only |

Contrast: every status colour is at least 4.5:1 on paper, surface and surface-high in its mode (lowest: On-hold 4.8:1 and Tried 4.9:1 on light surface-high; dark mode is 5.6:1 or more), so they'd pass as text; dots next to a label only need 3:1.

### Sort dropped & on-hold

Pushed screen, the Rate Finished pattern. Opened from a tonal **Sort dropped & on-hold (N)** button above the Library grid while the Dropped or On-hold filter is on, and from a Settings row with the count.

- Top bar: back, "Dropped & on-hold", and **Undo** once something has been decided.
- Segment progress bar, then "3 of 12 · 9 to go".
- Card: cover 156×226 with the terracotta glow, the title (3 lines max), "Now ● Dropped", and up to four genres plus the start year. No chapter count: those are unreliable and must not steer the choice. Swipe the card to skip.
- "Where does it belong?" and three full-width 64 dp buttons on surface-high (20 dp corners), each a 14 dp status dot, the name in Title and a one-line meaning: **Tried** "Sampled it, not hooked yet. Might come back.", **Dropped** "Not for me.", **On-hold** "Hooked, just paused for now." All three look the same: nothing is pre-selected or suggested.
- **Skip for now** and "Swipe the card to skip".
- After each choice a snackbar ("Lookism" is now Tried / Kept as Dropped) with **Undo**.
- At the end: "All sorted" with counts per status ("Tried 5 · Dropped 3 · On-hold 1") and how many were skipped; "Nothing to sort" when there are no Dropped or On-hold series.

## Added in 2.2

Not drawn in Figma; built straight in Compose from the existing pieces (`AppCard`, `CoverBox`, `ReasonLine`, `StatusDot`, the pill buttons, `SectionTitle`, `AppTopBar`, the v2 snackbar). No new colours: Tried keeps its slate-blue dot.

### Worth another try

Brings back series you marked Tried once there's a good reason (see `docs/superpowers/specs/2026-12-18-worth-another-try-design.md`). The only place a library series is ever suggested; For You and Genres still never show them.

**The card** (`RetryCard`, shared by both places below): a 20 dp-corner surface card, 12 dp padding.
- Top row: cover 84×120 (12 dp corners), then the title (Title, 16/22, 2 lines max), "● Tried 4 months ago" (slate dot, Caption in ink muted), and up to three reason lines with sage sparkles in ink. Things that changed since you tried it come first ("Now rated 8.3 on MangaUpdates (was 7.5)", "42 new chapters since you tried it", "AniList popularity up 25% since you tried it"), then "Rated 8.5 on MangaUpdates (715 votes)", "Climbing MangaUpdates' monthly chart: #129 → #82", "Very close to X you rated 9".
- Bottom row: **Start reading again** (filled terracotta, 40 dp, fills the space; no icon, so it fits on one line at 411 dp and wraps tidily to two at 360 dp), **Not now** (tonal), and a ⋯ button whose menu has **Don't suggest again** (hide icon).
- Tap the card for Series Detail (it shows the "In your library · Tried" card, as for any library series).

**For You section**, after #20: "Worth another try" (section title, 20) with **See all (N)** as a terracotta text button on the right, then "Series you tried that have a reason for another go" (Caption, muted), then up to three cards in one full-width column. Not shown at all when there's nothing to bring back.

**Full screen** (pushed, "Worth another try" top bar): a one-line explanation, then every pick (up to 20). Empty: "Nothing to bring back right now" with when series appear ("Something has to change first, or 3 months pass"), plus how many are waiting out the 3 months.

**Actions**, each with a snackbar and **Undo**: Start reading again → "\"X\" is back in Reading" (status Reading, as your own edit); Not now → "Hidden for 60 days"; Don't suggest again → "Won't suggest \"X\" again". The card leaves the list at once.

**2.2.1**: the empty screen also says how many are hidden by Not now or Don't suggest again; the Settings hidden list's intro reads "Series you said not to suggest again in Worth another try. Your library isn't changed…".

**Other ways in**: a tonal **Worth another try (N)** button (sparkle icon) above the Library grid while the Tried filter is on, like Sort dropped & on-hold; and a Settings row **Hidden from Worth another try (N)** opening the same list page as Not interested, each with **Show again**.

## What building it in Compose involves

**No new libraries are needed.** Material 3, Coil (covers) and Vico (chart) are already in the app. The only new thing is the font:

- **Manrope** (open-source font licence). Bundle the font files in `app/src/main/res/font/` rather than downloading them at run time (Google downloadable fonts). The app is sideloaded and often offline, and bundled fonts never show a fallback flash. They add roughly 150–300 KB.

**Theme** (replaces `Theme.kt`)
- `lightColorScheme(...)` / `darkColorScheme(...)` with the values above. Remove the `dynamicLight/DarkColorScheme` branch, since dynamic colour is what made the app grey. It could come back later as a setting.
- `trendUp` and `scrim` aren't M3 slots: add a small `ExtendedColors` holder provided through a `CompositionLocal`.
- `Typography(...)` with the Manrope styles above, and `Shapes(small = 12.dp, medium = 20.dp, large = 24.dp)`. Chips and buttons use `CircleShape`.
- Call `enableEdgeToEdge()` in `MainActivity` so the Detail backdrop can sit under the status bar.

**New or reworked composables** (they match the components sheet in Figma)
- `RecHeroCard`: a cover `AsyncImage` (Crop) under a `Brush.verticalGradient` scrim, a rank pill, the title, reasons, and the Add / Not interested buttons. It is the first full-width item of For You.
- `RecTile`: the grid cell, with rank badge, "⋯" `DropdownMenu`, title and first reason. For You becomes one `LazyVerticalGrid(GridCells.Fixed(2))`; the header, filters and hero use `GridItemSpan(maxLineSpan)`.
- `RecRow`: the By Genre result card.
- `LibraryTile` and a grid/list toggle in `LibraryScreen` (`LazyVerticalGrid(GridCells.Fixed(3))`), with a rating badge and a `LinearProgressIndicator`.
- `WhyCard`, `StatTile` (2-column `FlowRow`), and `DetailBackdrop` (an edge-to-edge cover with the top buttons overlaid).
- `TrendCard`: the existing Vico chart restyled (line in `primary`, a fill under it in primary at about 14% opacity, a label on the last point) inside a card with a `SegmentedButton` row. It also gets an empty state.
- `ScoreGrid`: the 2×5 score buttons for Rate Finished, plus the glow (`Modifier.shadow(..., spotColor = primary)`, Android 9+).
- `EmptyLibrary`: the cover-fan illustration, drawn with plain shapes or a vector drawable.
- Navigation: 4 tabs in `AppNav.kt`; `ImportRoute` becomes a pushed screen opened from Library and Settings.

**Rough effort:** about **6–8 focused working days**.

| Area | Days |
|---|---|
| Theme, font, colours, edge-to-edge | 0.5 |
| For You (hero + grid + menus) | 1–1.5 |
| By Genre | 0.5 |
| Series Detail (backdrop, stats, chart restyle) | 1–1.5 |
| Library grid + empty state | 1 |
| Rate Finished | 0.5 |
| Import, Settings, navigation change | 0.5–1 |
| States, then checking on the emulator in light and dark, at 360 and 412 dp and with large text | 1 |

The order above is the suggested build order. After the theme step alone, every screen already has the new colours and type and no longer looks grey.

**Risks and things to check while building**
- Long titles and large text sizes: the hero allows 3 title lines before ellipsis, and grid titles allow 2.
- Missing covers: keep v1's letter tile, restyled with the surface-high colour and a cover-sized radius.
- Grid performance with Coil: set a fixed `size` on the requests so images are decoded at grid size.
