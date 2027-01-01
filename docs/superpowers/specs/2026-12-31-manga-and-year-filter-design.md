# Manga and release years — design (version 2.3)

Approved 31 Dec 2026 (the plan was approved as a whole, this once; later plans are asked about first).

## Why

The app only recommended Korean manhwa. Manga could already be added to the library (Add's AniList search and the MangaFire import take any country, and they shape taste), but the catalogue held Korean series only, so a manga in the library had no numbers or chart and manga could never be recommended.

Two things were asked for:

1. Manga recommendations, and manga as full library entries. **Manhwa stays the priority:** wherever the two compete, the manhwa option wins.
2. A way to narrow the Genres tab by **when a series first came out**, next to the genres. For You's top 20 must not be affected; Genres still shows a top 20 of whatever matches.

## Goals, non-goals

- Manga (Japanese, AniList `countryOfOrigin = JP`) in the nightly catalogue, with the same numbers, changes and charts as manhwa.
- A manga top 20 on For You and on Genres, explained the same way as the manhwa lists.
- A from-year / to-year choice on Genres only.
- Non-goal: manhua (Chinese/Taiwanese). Non-goal: changing how a list is scored. Non-goal: a year filter on For You. Non-goal: Worth another try for manga (it stays manhwa-only in this version).
- Anti-goal: the manhwa lists getting worse, slower or different because manga was added. Anti-goal: manga taking the nightly job's time away from manhwa.

## What the user decided

- **A Manhwa | Manga switch** on For You and Genres. It always starts on Manhwa, and the two are never mixed in one list.
- **From year – to year** pickers on Genres; either end may be left open ("since 2020", "up to 2015").
- **Manga in the catalogue: the 5,000 most popular plus the 1,000 newest**, the same as manhwa.

## Approaches

How manga shows (the user chose 1):

1. **A switch, two separate lists (chosen).** The manhwa top 20 stays exactly as it is; manga gets its own top 20. One extra tap to see manga.
2. A shorter "Manga for you" section under the manhwa top 20, like Worth another try. Manhwa stays on top, but manga never gets a full list on For You and the screen gets long.
3. One mixed top 20 with manhwa nudged ahead. Simplest to look at, but manga would push manhwa out of the top 20, which goes against the priority.

How the lists are computed (my call):

1. **One recommender per kind, built from that kind's series only (chosen).** The manhwa recommender never sees a manga record, so its lists are identical with or without manga in the catalogue; a test pins this. The manga recommender is only built the first time manga is opened.
2. One recommender over everything, filtered by country at the end. Less code and memory, but the genre/tag weighting (how rare a tag is) and the percentiles would be computed over both kinds, so adding manga would quietly reshuffle the manhwa lists.

The cost of the chosen way is small: each list only reads the "readers of X recommend Y" links recorded on its own kind's pages. A manga whose AniList page recommends a manhwa you read still gets that link (seen on real data: "AniList readers of Tower of God recommend it" on a manga); a link recorded only on the manhwa's page, pointing at a manga, is not seen by the manga list, and the other way round. Series you read of either kind shape both lists through their genres and tags.

## My calls (not asked; say if any is wrong)

- One set of weights for both kinds. Tuning and `mr eval` stay manhwa-only.
- No catalogue format change: the tables are the same, so an app older than 2.3 still reads the new catalogue. It is slightly worse off with it, though (2.2.1 works out tag rarity over every series in the file, so its manhwa lists shift a little), so 2.3 should be installed before or right after the nightly job starts publishing manga.
- The switch is **not saved**, and is set back on every fresh start of the app: opening it always lands on Manhwa (a rotation or coming back from Home keeps what was showing). Genre and year choices are kept **separately for manhwa and manga**.
- While a year is set, a series with no known start year is left out and counted ("12 left out: year unknown"), the way minimum chapters already works.
- Genres shows a list when a genre **or** a year is chosen (before, a genre was required).
- The year pickers run from this kind's newest start year back to its oldest. Picking From later than To moves To up to it, and the reverse, so the range is never empty by mistake.
- Nightly, manhwa first: AniList manhwa lists are fetched before manga and a manhwa record is never replaced; the MangaUpdates plan is made for manhwa with the whole night's request budget and manga gets what's left. The cap goes from 4,000 to 6,000 requests a run (about 100 minutes at one a second; the workflow allows 330).
- Of MangaDex's Japanese entries (about 70,000), only the links of manga that are in the catalogue are kept. All of them would add about 7 MB to every download. The cost: a manga outside the catalogue that the import knows only by a MangaUpdates link can't be placed through MangaDex and goes to the review list. A failed Japanese crawl is recorded as its own source and never loses the Korean links.
- Manhwa first on ties in search and in import matching: equal scores list the manhwa first. In the import, only a row with no links at all, whose best title match is an exact tie between one Korean comic and comics known to be from other countries, resolves to the manhwa. Anything less clear still goes to review: a row with any link, a tied series already in the library, two manhwa, an unknown country, a novel or one-shot, or a manhwa that only comes close. A wrong automatic match is worse than a question.
- Japanese lists are fetched as comics only (`format: MANGA`), so light novels and one-shots, which are never recommended, don't use up the 5,000 + 1,000 entries. The Korean lists are fetched exactly as before.
- A catalogue from before manga was added shows "No manga in the catalogue yet" on the manga side, with **Refresh data now**, instead of "nothing matches".

## Data

- Catalogue: nothing new in the schema. `series.country` already tells the kinds apart; `md_link` and `stats_*` gain Japanese rows. Download size goes from about 9 MB to about 15 MB (13.5 MB measured before MangaUpdates had been through the manga); `history.db.gz` grows about twice as fast.
- Library (`user.db`): unchanged. Manga entries were already possible.
- Settings on the phone: By Genre's choice gains `fromYear` / `toYear`, stored per kind (manhwa keeps its existing keys).
- `RecFilter` gains `fromYear` and `toYear`; `RecResult` gains `skippedUnknownYear`.

## Screens (v2 design system)

- **For You:** the Manhwa | Manga segmented control under the header, above the filter chips. On Manga the header reads "Top 20 of N manga you haven't read". The Worth another try section shows on Manhwa only.
- **Genres:** the same switch, then the genre chips with "Has all of them / Has any", then a new row:

  ```
  First came out   [ From: Any ▾ ]  [ To: Any ▾ ]   Any year
  ```

  then the Ongoing / Completed / length chips. The count line says what's chosen: "Top 20 of 340 with Action and Fantasy, from 2019–2023", "Top 20 of 1,204 since 2020".
- **Empty states:** years that leave nothing offer **Any year** first.
- **Add, Series Detail, Settings:** wording only ("Korean or Japanese" titles; the catalogue card shows "5,900 manhwa · 5,800 manga").

## CLI

`mr recommend --manga`, `--from-year 2020`, `--to-year 2023`; `mr genres --manga`; `mr fetch` and `mr refresh` take `--manga-popular` and `--manga-newest` (both 0 builds a manhwa-only catalogue).

## Left to the builder

Exact copy and spacing within the v2 components; the real catalogue size and nightly duration, to be measured on the first nightly run with manga and written into `docs/plan.md`.
