# Worth another try — design (version 2.2)

Approved 18 Dec 2026.

## Why

Some favourites only clicked on a second attempt. Version 2.1 added **Tried** ("sampled, not hooked yet, might come back"), but nothing ever brings a Tried series back. This adds an optional list that does, once there's a good reason: it's now highly rated, it's trending, it's very close to series you love, or lots of chapters came out since you tried it.

## Goals, non-goals

- A separate "Worth another try" list of **Tried series only**. This is the one deliberate exception to "never recommend anything already in the library", and it holds in this list only.
- For You and By Genre still never show any library series, Tried included.
- Nothing is inferred from your own chapter count. A rating you give always dominates, as elsewhere.
- Non-goal: changing how For You is scored. Non-goal: suggesting Dropped or On-hold series.
- Anti-goal: the same series sitting in the list forever, or one you marked Tried last week coming straight back.

## Approaches (my call; the user approved the resulting design)

1. **Reuse the recommender, keep only the Tried series in the output (chosen).** Score the whole catalogue as usual, with the Tried series taken out of the profile and out of the exclusions, then keep only the Tried ones. Percentiles for trending and quality are computed over the full pool, so "top 10%" means the same as it does on For You, and the score orders the list.
2. A separate scorer working from raw numbers only. It would duplicate the percentile and similarity code, and it couldn't rank.
3. Let Tried series into For You with a badge. This breaks the exclusion rule, so it's ruled out.

## Data

- New `user.db` table `tried_mark`: `seriesKey` (PK), `triedAt`, and a baseline of the series' public numbers when it became Tried: AniList mean score and popularity, MangaUpdates Bayesian and votes, MangaDex follows, the catalogue's chapter total, and `baselineAt` (null until filled). Room version 1 → 2 by an automatic migration that only adds the table, so nothing existing is touched.
- When a series becomes Tried through your own edit (Edit, Sort, Add, import review), its mark is reset: `triedAt` = now, baseline empty. Undo (`putBack`) leaves marks alone.
- The first time the list is computed with a catalogue: every Tried series without a mark gets one with `triedAt` = its entry's `updatedAt` (the best estimate for series marked in 2.1). Every mark without a baseline gets today's numbers.
- Snooze and "don't suggest again" are rows in the existing `feedback` table (`RETRY_SNOOZED` with its time, `RETRY_NEVER`), so they need no migration.
- Backup: format stays 1, with an extra optional `tried` list. Version 2.1 ignores unknown fields and feedback kinds it doesn't know, so a 2.2 backup still restores there. Restore adds marks the device doesn't have yet.

## Selection

A Tried series in the catalogue, not snoozed in the last 60 days and not marked "don't suggest again", is shown when it has **a reason now** and **either something changed since you tried it, or it was marked Tried at least 90 days ago**.

Reasons now:
- **Highly rated:** MangaUpdates Bayesian ≥ 8.0 with ≥ 50 votes, or AniList mean ≥ 80.
- **Trending:** the recommender's momentum part ≥ 0.9 (top 10% of the pool), with a concrete line to show (our 7/30-day growth, a MangaUpdates monthly climb, or AniList trending).
- **Very close to a favourite:** similarity ≥ the threshold (default 0.6, checked against the real library) to a favourite. A favourite is a series rated 8+, or one Completed without a rating.
- **New chapters:** the catalogue's chapter total is 20 or more above the baseline.

Changed since tried: new chapters (as above), MangaUpdates up ≥ 0.2 or AniList up ≥ 3 points, AniList popularity or MangaDex follows up ≥ 10% (on a base of ≥ 1,000 members or ≥ 300 follows), or it newly cleared the rating bar.

Order: the recommender score. The For You section shows up to 3; the full list shows up to 20. All thresholds live in `RecConfig` (a `retry` block).

Reason line: up to 3 parts, things that changed first. Examples: "Now rated 8.7 on MangaUpdates (was 8.2)", "42 new chapters since you tried it", "AniList popularity up 25% since you tried it", "Very close to X you rated 9". The info line says "Tried 4 months ago".

## Screens (v2 design system)

- **For You:** a "Worth another try" section after the top 20, with a header, a one-line explanation, up to 3 row cards and **See all (N)**. It's hidden when empty.
- **Worth another try screen** (pushed): row cards with cover, title, "Tried · 4 months ago", reasons, **Start reading again** (filled), **Not now** (tonal) and a ⋯ menu with **Don't suggest again**. Tap a card to open Series Detail. Each action shows a snackbar with Undo. When the list is empty, the screen explains when series appear.
- **Library:** with the Tried filter on, a tonal **Worth another try (N)** button above the grid, like the Sort button.
- **Settings:** a row **Hidden from Worth another try (N)**, each with **Show again**.
- Start reading again sets Reading as your own edit (marked user).

## CLI

`mr retry` prints the same list with reasons (`-n` to change the count). It fills marks and baselines in the PC library the same way.

## Left to the builder

Exact copy, layout details within the v2 components, and the similarity threshold after checking it on the real library.
