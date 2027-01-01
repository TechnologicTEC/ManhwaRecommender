# Manhwa Recommender — Plan

## Context
A personal, sideloaded Android app that recommends Korean manhwa (and, since 2.3, manga as a second, separate list) you haven't read, based on your MangaFire reading history. Titles and chapter counts in that history are unreliable, so identity comes from AniList/MAL/MangaUpdates IDs, chapter counts get almost no weight, and the app's library becomes the master copy after the first import. Recommendations are explainable (taste profile + quality/popularity priors + AniList community recs + momentum), validated on your own history before anything heavier.

### Decisions you made in this session
- Recommend **Korean manhwa** (AniList `countryOfOrigin = KR`). Titles from elsewhere that you read still shape your taste. **Manga (JP) was added in 2.3** as its own list behind a Manhwa | Manga switch; manhwa stays the priority, so wherever the two compete the manhwa option wins. Manhua is still left out.
- **Plan to Read** is a 5th editable status; it's excluded from recommendations and has **no taste weight**.
- **Tried** (added in 2.1) is a 6th status: "sampled, not hooked yet, might come back", for series read for roughly 10 chapters or fewer without getting hooked. Dropped (−0.8) was too harsh for these (some favourites only clicked on a second try) and On-hold (+0.1) wrongly read as mildly positive. Tried is mildly negative (**−0.3**, configurable), never recommended, never set by an import and never inferred from chapter counts.
- Repo is **public** (unlimited GitHub Actions minutes). Your CSV and library are never committed: `data/import/` is git-ignored.
- Ratings are **1–10**.
- Re-import **raises chapters read if the export is higher, even after a manual edit**; it never lowers them, and never touches status, rating or any other field of an existing series.
- Git: commits and PRs carry **no Claude / Claude Code attribution** of any kind.

### MangaFire export format (personal exports live in git-ignored `data/import/`)
- Columns: `title, chapter, folder, url_mal, url_al, url_mu` — status is in `folder`; `chapter` is always an integer.
- `folder` values, exact strings: `Reading`, `Completed`, `On-Hold`, `Dropped`, `Plan to Read`.
- Mapping: `Reading→READING`, `Completed→COMPLETED`, `On-Hold→ON_HOLD`, `Dropped→DROPPED`, `Plan to Read→PLAN_TO_READ`. Any other value → review list, never guessed. MangaFire has no Tried folder, so nothing maps to `TRIED`.
- Link formats: `https://anilist.co/manga/<int>`, `https://myanimelist.net/manga/<int>`, `https://mangaupdates.com/series/<base36 slug>`.
- **Verified:** the MangaUpdates slug decoded from base36 *is* the API `series_id` (tested against the live API).
- Some rows lack an AniList link, a few lack MAL, and occasionally a row has no links at all.
- Many rows show 0 chapters read, including Completed ones. Confirms "chapters read" can't be trusted.
- Completed titles are few and there are no ratings yet → the holdout test must also use Reading titles (see Recommender).

---

## 1. Tech stack

| Choice | Why | Rejected alternative |
|---|---|---|
| **Kotlin everywhere**, one Gradle repo | One language for the CLI, the nightly job and the Android app; the recommender and matcher are written once and shared. | Python pipeline + Kotlin app — would duplicate the recommender and matcher in two languages. |
| **Kotlin Multiplatform `:shared` module** (Android + JVM targets) | Lets the Phase 1 CLI on your PC run the exact code the phone will run. | Plain Android library — couldn't run from the command line. |
| **Jetpack Compose + Material 3** | Google's current, best-documented Android UI toolkit. | XML Views — more code, older. Flutter/React Native — extra runtime for an Android-only app. |
| **Room (KMP) + BundledSQLiteDriver** | Google's SQLite library; works on Android and JVM desktop with the same DAOs and same SQLite version. | SQLDelight — good, but Room is more mainstream on Android. |
| **Ktor client + kotlinx.serialization** | Multiplatform HTTP/JSON; works in CLI and app. AniList GraphQL sent as plain query strings. | Retrofit (JVM/Android only); Apollo Kotlin (codegen overhead for ~6 queries). |
| **kotlin-csv** | Small multiplatform CSV parser that handles quoted commas ("66,666 Years…"). | Hand-rolled split — breaks on quotes. |
| **Own fuzzy matcher** (normalise + token-set ratio + Jaro-Winkler, ~150 lines, unit-tested) | Exactly the scoring we need, explainable confidence, no JVM-only dep. | FuzzyWuzzy-JVM (JVM-only), Lucene (overkill). |
| **WorkManager** | Standard way to run the nightly catalogue download on the phone (Wi-Fi only). | AlarmManager — no network/battery constraints. |
| **GitHub Actions cron** (free, public repo) | Reliable nightly scheduler, visible logs I can read with `gh run view`, no extra account. | Supabase/Cloudflare cron — another service; free Supabase projects pause when idle. Phone-side crawling — Android kills long background jobs and history would gap. |
| **GitHub Release assets** for the catalogue + history DB | Free hosting for a few-MB SQLite file the phone downloads; up to 2 GB per file. | Hosted DB (Supabase/Turso) — the phone would need the network for every query. |
| **Coil** (covers), **Vico** (trend chart), **Navigation-Compose** | Mainstream Compose-native libraries. | MPAndroidChart — View-based. |
| **Manual dependency wiring** (no DI framework) | App is small; less magic to debug. | Hilt — boilerplate for one user. |
| **Kotest/JUnit** + fixture CSVs | Fast JVM tests for import, matching, merge rules and scoring. | Instrumented tests only — slow. |

Cost: **everything above is free.** I found nothing paid that's worth adding.

Machine setup (Phase 0): Android SDK is already installed at `%LOCALAPPDATA%\Android\Sdk`; `gh` is logged in. No `java` on PATH — I'll use Android Studio's bundled JDK if present, otherwise install Temurin JDK 21 (free).

## 2. Components

**Repo layout**
```
shared/   KMP module: models, CSV import, ID extraction, matching, API adapters, Room schema, recommender, explanations
cli/      JVM app: `import`, `fetch`, `recommend`, `eval`, `refresh` (nightly job entry point)
app/      Android app (Compose UI, WorkManager)
.github/workflows/nightly.yml
docs/     plan.md, architecture.md
data/import/   your CSVs — git-ignored
```

| Component | Responsibility |
|---|---|
| **CsvImporter** | Parse export; map `folder` to status; reject/flag unknown values. |
| **LinkParser** | Extract AL/MAL/MU IDs from URLs; base36-decode MU slug. |
| **IdResolver** | Turn a row into one AniList ID or a review item. Cross-checks links (AniList `idMal` vs MAL link; MU titles/type vs AniList titles/country; MangaDex `links` triplet as tie-breaker). Fills missing AL via MAL → AniList `idMal`, MU → MangaDex mapping, then fuzzy title search. |
| **TitleIndex / FuzzyMatcher** | Normalise titles (case, punctuation, "(2025)", "The", romanisation variants), score against every stored alias, return confidence + runner-up margin. |
| **ReviewQueue** | Holds doubtful/conflicting rows with candidates; you confirm, pick, search manually or skip. |
| **LibraryRepository** | Your library (master copy): add/edit/remove, ratings, status, chapters; merge rules for re-import; tombstones for removed series. |
| **Source adapters** (common `SeriesSource` interface: `fetchByIds`, `listCatalogue`, `fetchStats`, `healthCheck`) | `AniListSource`, `MangaUpdatesSource`, `MangaDexSource`. Future scrapers implement the same interface and are optional. |
| **RateLimiter** | Per-source token bucket + reads `X-RateLimit-Remaining`/`Retry-After`; AniList assumed **30 req/min**, MU ~1 req/s, MangaDex well under its limits. Retries with backoff; caches responses. |
| **CatalogueBuilder** (nightly, on Actions) | Pull the KR series from AniList, then (2.3) the JP ones; map MU/MangaDex IDs; fetch stats; write a dated snapshot; compute 7/30-day deltas; publish `catalog.db.gz`. |
| **CatalogueSync** (phone, WorkManager) | Download the new catalogue when it changes (Wi-Fi), swap atomically. Your library DB is a separate file and never touched. |
| **Recommender** | Taste profile → candidate scores → top 20 overall / per genre with filters; reason strings. Pure function, runs in <1 s on the phone. |
| **Evaluator** | Holdout test on your history; prints hit-rate vs popularity baseline. |
| **UI screens** | For You, By Genre, Series Detail (cover, synopsis, genres, stats, trend chart), My Library (filter/sort/edit), Rate Finished (swipe + 1–10 + skip), Import (summary + review list), Settings (refresh now, export backup). |

## 3. Data flow
(Also in `docs/architecture.md`.)

```mermaid
flowchart TD
    subgraph Phone["Android phone (personal data never leaves it)"]
        CSV[MangaFire CSV] --> P[CsvImporter + LinkParser]
        P --> R{IdResolver: links agree?}
        R -- "yes / derivable" --> LIB[(user.db: library, ratings, titles, feedback)]
        R -- "missing links" --> FZ[FuzzyMatcher vs all stored titles]
        FZ -- "high confidence" --> LIB
        FZ -- "doubtful" --> RQ[Review list]
        R -- "links conflict" --> RQ
        RQ -- "you confirm / pick" --> LIB
        UI[Library screen: add / edit / rate / remove] <--> LIB
        LIB -- "library series metadata" --> AL1[AniList by id, batched]
        AL1 --> LIB
        CAT[(catalog.db: series, aliases, stats, deltas, trend)] --> REC[Recommender]
        LIB --> REC
        FB[Not interested / Add to library] --> LIB
        REC --> FY[For You top 20 + reasons]
        REC --> BG[By Genre top 20 + reasons]
        WM[WorkManager nightly + Refresh now] --> CAT
    end
    subgraph Cloud["GitHub Actions nightly (public data only)"]
        AL[AniList GraphQL: KR then JP catalogue, tags, recs, popularity] --> CB[CatalogueBuilder]
        MU[MangaUpdates API: bayesian, ranks, lists, aliases] --> CB
        MD[MangaDex API: follows, rating, AL/MU/MAL links] --> CB
        SC[Optional scrapers - none needed yet] -.-> CB
        CB --> SNAP[(history.db: dated daily snapshots)]
        SNAP --> DLT[7 / 30-day deltas + 90-day trend arrays]
        DLT --> PUB[catalog.db.gz on GitHub Release]
    end
    PUB --> WM
```

## 4. Database schema

Two SQLite files on the phone, plus `history.db` on the server.

**`user.db` (phone, master copy, backed up)**
- `library_entry` — `anilist_id PK` (or provisional key, see risks), `status` (READING/COMPLETED/ON_HOLD/TRIED/DROPPED/PLAN_TO_READ, stored as text), `chapters_read`, `rating` (1–10, nullable), `status_source`/`chapters_source` (`import`/`user`), `added_at`, `updated_at`, `rating_updated_at`, `notes`
- `library_tombstone` — `anilist_id`, `removed_at` (removed series are not re-added by re-import; the import summary lists them with "restore")
- `series_ids` — `anilist_id PK`, `mal_id`, `mu_series_id`, `mu_slug`, `mangadex_uuid`, `resolved_by` (link/derived/fuzzy/manual), `confidence`
- `series_title` — `anilist_id`, `title`, `normalised`, `source` (anilist_english/romaji/native/synonym, mu_associated, mangafire), `is_display`
- `series_meta_cache` — library series' genres, tags (+rank), country, chapters, status, cover (so non-KR/library-only series work without the catalogue)
- `import_run` — `id`, `file_name`, `file_hash`, `imported_at`, counts (added/raised/skipped/review)
- `import_row` — `run_id`, raw row JSON, `outcome`, `anilist_id`, `message`
- `review_item` — `id`, `run_id`, `raw_title`, `reason` (no_links/conflict/low_confidence/unknown_status), `candidates_json` (id, titles, score), `resolved_anilist_id`, `resolved_at`
- `feedback` — `anilist_id`, `kind` (NOT_INTERESTED / ADDED_FROM_REC / RETRY_SNOOZED / RETRY_NEVER), `created_at`
- `tried_mark` (2.2) — `series_key PK`, `tried_at`, and the series' public numbers then: `baseline_at`, AniList mean and popularity, MU Bayesian and votes, MangaDex follows, the catalogue's chapter total

**`catalog.db` (phone, read-only, replaced nightly; built by Actions)**
- `series` — `anilist_id PK`, `display_title`, `country`, `format`, `popularity`, `record_json` (full AniList record: status, chapters, start year, adult flag, cover, synopsis, genres, tags with rank, community recommendations), `updated_at`
- `series_title` — same shape as above (all AniList + MU alias titles) → used by in-app search and fuzzy matching
- `series_xref` — `anilist_id`, `mal_id`, `mu_series_id`, `mangadex_uuid`, `mapping_confidence`
- `md_link` — every Korean MangaDex entry's AniList/MAL/MangaUpdates links (used to map and cross-check IDs); since 2.3 also the links of the manga that are in the catalogue (not MangaDex's other ~90,000 Japanese entries)
- `stats_latest` — `anilist_id`, AniList `mean_score`, `popularity`, `favourites`, `trending`; MU `bayesian`, `votes`, `rank_week/month/year`, `old_rank_*`, `list_reading`; MangaDex `follows`, `bayesian`; `as_of`
- `stats_delta` — `anilist_id`, popularity and follows change over 7 and 30 days (absolute and %), `mu_rank_month_change`, `history_days`. Changes are scaled to exactly 7/30 days; the starting reading may sit ±2 days (7-day) or ±7 days (30-day) from the ideal day, so missing days don't blank them; no reading in that range → no value.
- `stats_trend` — `anilist_id`, `metric` (`popularity`, `follows`, `mu_rank_month`), `start_date`, `points_json` (one value per day up to 90 days, `null` where there was no real reading)
- `catalog_meta` — `built_at`, `schema_version` (2), `snapshot_date`, `history_days`, source health flags
- Published next to it: `catalog-meta.json` (built_at, schema version, sha256, size) so the phone and `mr sync` download only when `built_at` changed and only a format they understand.

**`history.db` (server only, append-only, in a GitHub Release)**
- `snapshot` — `date`, `anilist_id`, every numeric stat above, plus `mu_observed`/`md_observed` (the day those numbers were really fetched; differs from `date` when carried forward). PK (`date`, `anilist_id`). Trends and changes only use real readings.
- `mu_alias` — MangaUpdates alternative titles per series, so series on the weekly rotation keep them in between.
- `source_run` — `date`, `source`, `ok`, `items`, `errors`, `duration_s` (so a broken source is visible and its stats carried forward, not zeroed)
- Weekly dated copy of `history.db` kept as a separate asset in case the rolling file is ever corrupted.

## 5. Scheduled refresh and on-demand recompute

**Nightly on GitHub Actions** (`cron: 17 18 * * *` UTC, off the hour because GitHub delays or drops scheduled runs most at the start of an hour; configurable):
1. Download yesterday's `history.db`.
2. AniList: page through `Page.media(type: MANGA, countryOfOrigin: KR)`, then (2.3) the same for `JP`, 50 per request, including titles, synonyms, genres, tags+rank, stats, status, chapters, `idMal`, top recommendations. Paced for 30 req/min (honours headers if higher).
3. MangaDex: page `originalLanguage[]=ko`, then (2.3) `ja` as a separate source, to build the AL↔MU↔MAL map from `links` (verified to contain `al`, `mu`, `mal`); batch statistics (follows, bayesian).
4. MangaUpdates: per-series `GET /v1/series/{id}` for rank positions/old positions, list counts, bayesian, associated names. Tiered: ongoing, new (<90 days), or top-N popular daily; the rest on a 7-day rotation. ~1 req/s. Since 2.3 manhwa is planned first and manga gets what's left of the night's requests.
5. New series appear automatically because step 2 pulls the most popular and the newest entries of each country — no taste needed server-side, so your library never leaves the phone.
6. Write today's snapshot, compute deltas/trends, build `catalog.db`, gzip, replace the `catalog-latest` release asset, upload `history.db.gz` to the `history` release (+ one `history-YYYY-Www.db.gz` copy per week, last 8 kept).
7. If a source fails: mark it in `source_run`/`catalog_meta`, carry forward its last good numbers (up to 21 days old), still publish. The job fails loudly only if AniList fails. The nightly job never answers a failing source from expired cached responses (the PC CLI may), so a failure is always recorded as one.

MangaUpdates tiers (built in Phase 2): **daily** = AniList status RELEASING, started in the last 90 days, or top 600 by popularity; **first time** = never fetched; **weekly rotation** = everything else, `anilist_id mod 7` = day number `mod 7`; **overdue** = missed its rotation day. Capped at 4000 requests per run (~70 min); 6000 (~100 min) since 2.3, when manga joined and takes what manhwa leaves. Measured (manhwa only): ~3,500 KR series have a MangaUpdates ID, ~850 of them ongoing, so a normal night is ~1,500 requests (~30 min); the first run fetches all of them once.

**On the phone:** WorkManager checks once a night (Wi-Fi, battery not low) and downloads only if `built_at` changed. Settings has **Refresh data now**.

**Recompute on-device — why it's better here:** scoring a few thousand candidates is sub-second on a phone, so recommendations recompute instantly whenever you edit the library, rate, mark "Not interested" or add a title. There's nothing to trigger server-side: the server only produces public stats, and your library never has to be uploaded. The "Refresh data now" button covers fresh stats.

**Backup:** `user.db` is included in Android Auto Backup (Google Drive, free), plus **Export / Import library (JSON)** in Settings.

## 6. Recommender (start simple, explainable)

**Library weight per series** (config file, tuned by the eval):
- Rated: `w = (rating − 5.5) / 4.5 × 2.0` → about −2 … +2. Dominant signal; status adds only ±0.1.
- Unrated: Completed **+1.0** (regardless of chapters), Reading **+0.8**, On-hold **+0.1**, Plan to Read **0**, Tried **−0.3**, Dropped **−0.8** (`RecConfig.statusWeights`; a status missing from a saved config uses its default).
- Dropped depth nudge: at most ±0.1, only when chapters > 0 and the total is known; 0 chapters means "unknown", never "dropped immediately". Dropped only: never for Tried.
- Chapters read otherwise unused. Nothing is inferred from low/zero counts.

**Candidate score** (each part normalised 0–1, weighted sum):
1. **Taste match** — taste vector over genres + tags (tag weight = AniList rank/100, IDF-scaled so ubiquitous tags like "Male Protagonist" don't dominate), positive and negative parts; cosine with candidate.
2. **Nearest favourites** — similarity to your top positively weighted series → "similar to X and Y you finished/are reading".
3. **Community recs** — AniList rec edges from your library, weighted by your `w` and rec votes.
4. **Quality prior** — blend of AniList mean score, MU Bayesian (vote-count aware), MangaDex Bayesian.
5. **Popularity prior** — log popularity, small weight.
6. **Momentum** — growth from our own history: monthly gain ÷ (current size + prior), for AniList members and MangaDex follows, using the 30-day change or the 7-day change scaled to a month; percentile within the pool, averaged over the two. Without history: AniList trending and MU's `old_position` (monthly chart climb), as in Phase 1.

**Exclusions:** anything in library (any status), tombstoned or "Not interested", series of another country than the list's (KR for the manhwa lists, JP for the manga lists), adult (setting, off by default), plus your filters (ongoing/completed, min chapters; on By Genre also the start years, since 2.3).

**By Genre:** AniList's top-level genres only. Picker ordered by how much of your positively weighted history is in each genre. Multiple genres = series must have **all** selected genres, with a "match any" toggle. Tags rank results behind the scenes only.

**Reasons:** built from the top contributing parts, e.g. "Similar to X and Y you're reading · AniList users who liked Z recommend it · popularity up 18% this month".

**Evaluation before anything heavier** (`cli eval`): hide a random 20% of positive titles (Completed + Reading, since Completed alone is too few), rebuild the profile from the rest, check how many hidden titles land in the top 20/50 (hit-rate), repeat 10×, compare against a popularity-only baseline; also check Dropped titles rank low. Tried titles are neither hidden positives nor counted as Dropped; `mr eval` reports where they land on a separate line (the phone's tuning skips that, it adds a ranking per series). Weights are tuned to beat the baseline. Only if this plateaus do we consider heavier models.

## 7. Risks and unknowns
- **Missing links** (some rows lack AL; some have none): derive via MAL→AniList, MU→MangaDex map, then fuzzy search; otherwise review list.
- **Conflicting links**: detected by `idMal` mismatch, MU title/type mismatch, or MangaDex triplet disagreement → review list with both candidates. Never guessed.
- **Series not on AniList at all** (new webtoons): stored under a provisional key (`mu:<id>`) and flagged; upgraded to the AniList ID when AniList adds it. This is the one exception to "AniList ID is the key".
- **Title mismatches**: every alias stored; search and fuzzy matching use all of them; auto-accept only at high confidence *and* a clear margin over the runner-up (thresholds set using the rows that do have links as a test set).
- **Unreliable chapter counts**: minimal weight; raise-only merges; no inference from 0.
- **Rate limits**: AniList degraded to 30 req/min (headers may misreport); burst limiter; MU undocumented limits — go ~1 req/s; all responses cached; nightly job sized to fit comfortably in Actions' 6-hour limit.
- **API changes**: adapters behind one interface, DTO parsing tolerant of unknown fields, a contract test per source run nightly; a failing source degrades to stale data, not a broken app.
- **Scrapers**: **no gap found yet** — the three APIs cover titles, aliases, genres/tags, ratings, popularity, rankings, follows and community recs. MangaFire is not scraped. If a gap appears (named first), the scraper goes behind `SeriesSource`, checks robots.txt, caches, runs slowly, and is optional.
- **Cold start (no ratings)**: status weights + community recs + priors carry it; Rate Finished flow adds ratings quickly. The library is mostly Reading, so "Reading" weight matters most early on.
- **Momentum history**: our own 7/30-day deltas need 7/30 days of snapshots; MU rank changes bridge the gap.
- **AniList KR catalogue size**: estimated low thousands; measured in Phase 1 to confirm download size and job time.
- **Phone loses the library**: Auto Backup + JSON export.
- **Public repo**: personal CSVs/DBs git-ignored; a pre-commit check refuses `data/import/*` and `*.db`.

## 8. Phased build plan

**Phase 0 — setup**: copy plan to `docs/`; `git init`; `.gitignore` (incl. `data/import/`); public repo via `gh repo create`; Gradle multi-module skeleton; JDK. Commits with no Claude attribution.

**Phase 1 — command line (smallest usable thing)**
- `cli import <csv>`: parse, resolve IDs, cross-check, fuzzy-match, write review items; print summary (added / derived / review).
- `cli review`: resolve review items interactively in the terminal.
- `cli fetch`: library metadata + a local KR catalogue build (same code as the nightly job, run once on your PC).
- `cli recommend [--genre Action,Fantasy] [--ongoing] [--min-chapters 50]`: top 20 overall and top 20 for a genre, each with reasons.
- `cli eval`: holdout results vs popularity baseline.
- Tests: CSV parsing on your real export, base36 decoding, matcher thresholds, merge rules (raise-only chapters, never overwrite status/rating, tombstones).
- **Done when:** you run two commands and get two top-20 lists with reasons, and eval beats the baseline.

**Phase 2 — nightly pipeline** (built): `cli refresh` on GitHub Actions cron; snapshots in `history.db`; deltas/trends; publish `catalog.db.gz`; source-health reporting; `cli sync` downloads the published catalogue for the PC.

**Phase 3 — Android app, data + library first** (built): app shell, Room `user.db`, catalogue download (WorkManager + Refresh now), Import screen with review list, **My Library** (add via search on any title, edit status/chapters/rating, remove, filter/sort by status/rating/recently updated), **Rate Finished** flow, JSON export/backup. Re-import merge rules on device.
  As built: the download/skip/verify/swap logic is shared with `mr sync` (`CatalogSyncer` in `:shared`); Android's `DatabaseFactory` keeps `user.db` in a single-file journal so Auto Backup copies a complete file; JSON restore adds missing series exactly as saved and treats existing ones like a re-import; in-app search only fuzzy-compares titles sharing a word start with the query.

**Phase 4 — recommendation screens** (built): For You, By Genre (ordered picker), filters, reasons, Not interested / Add to library (pick status), Series Detail with popularity trend chart.
  As built: For You is the first tab. The phone reads the catalogue once per download (`RecSession` in `:shared`, kept by the app's `RecEngine`), skipping alias titles and cross-site links, and scores off the main thread; lists are kept per filter until the library, the hidden series or the catalogue change. Ongoing/completed and minimum chapters are shared by both lists and remembered. "Not interested" has Undo and a Settings list to show a series again (`RecFeedback`); adding records `ADDED_FROM_REC`. The detail chart is Vico 3.4: only real daily readings are drawn (a gap is crossed, never filled in), and MangaUpdates' chart position is drawn upside down so up means better. Series Detail reads one series straight from the file, so it opens quickly from the library too.

**Phase 5 — polish and tuning** (built): release-signed APK for sideloading, faster first list, empty/error states, MangaUpdates-only upgrade, tuning on the phone and PC.
  As built:
  - *Release APK*: R8 minify + resource shrinking (no extra keep rules needed; import, search, detail and tuning checked on the minified build). Signed with a PKCS12 key in `%USERPROFILE%\.manhwarec` (`scripts/make-signing-key.ps1`, random password in `keystore.properties` there); Gradle also accepts a git-ignored root `keystore.properties` or `MR_KEYSTORE*` environment variables, and builds an unsigned APK without any. Version 1.0 (code 3).
  - *First list*: measured on the emulator, the catalogue read (27 MB file, ~6,000 JSON records) took 1.4–7 s and scoring 1.3–1.5 s with a 138-series library. Now: a binary `RecSnapshot` (`catalog-rec.bin`, 2.8 MB, no synopses, repeated words stored once) is written once per catalogue, right after the download, and read in 0.1–0.5 s; scoring uses numbered features in arrays (0.5 s, identical results); the For You list is computed during start-up and a duplicate request waits for it; the loading view names the step (1–3). Tap to list: ~1.6–2.3 s on the emulator release build (was 6–9 s on the debug build).
  - *Empty/error states* (`StatusPanels.kt`): catalogue downloading / waiting for internet / failed / damaged (forced re-download), empty library, filters with no matches, stale catalogue (3+ days) and failed sources from `source_health`; offline Import and AniList search say so plainly.
  - *MangaUpdates-only upgrade* (`MuUpgrader`): when the catalogue's `series_xref` or `md_link` maps a kept `mu:<id>` to exactly one AniList series and the titles agree (≥ 0.80), the entry, its IDs (marked manual), titles, feedback and any removal move to `al:<id>`; if both exist they're combined (newest status, but Plan to Read never replaces a reading status; newest rating; most chapters; earliest added). Runs after each catalogue download and at start-up on the phone, in `mr sync` and `mr import`. A re-import of the original row lands on the AniList entry, even when AniList can't be reached.
  - *Tuning*: `tuneAndCheck` (shared) tunes on 10 folds, then runs current and tuned weights on 10 fresh folds; tuned weights are offered/saved only if better. Needs ≥ 20 positives. Rankings skip reasons and the grid counts a top 50 without sorting, so `mr eval --tune` takes ~20 s and the phone ~70 s. The phone keeps its settings as `rec-config.json` in app storage (Settings → Recommender weights: Tune on my library, Load from file, Back to the built-in weights). Re-tune after rating finished series and after ~25 nightly runs (30-day changes).
  - *Nightly*: moved to 18:17 UTC after the first 18:00 slot produced no scheduled run. `history.db.gz` grows ~0.2 MB a day (one day of snapshots: 604 KB raw, 216 KB gzipped), about 75 MB a year.

**v2 — visual redesign** (built, version 2.0): the "Cover Stage" layout with "Paper" colours from [`docs/design/v2-design.md`](design/v2-design.md) and the Figma page "★ v2 — Cover Stage × Paper colours". A look and navigation change only; every behaviour stays.
  As built:
  - *Theme* (`Theme.kt`): fixed light and dark colour schemes from the design tokens (no wallpaper colours any more), `ExtendedColors` for the sage "trend up", the cover scrim, the fixed sparkle/star colours, the Rate glow and the snackbar's Undo colour; Manrope bundled as one variable-weight font (`res/font/manrope.ttf`, 165 KB, OFL); the type scale and 12/20/24 dp corners. Every text/background pair checked at WCAG AA in both modes (lowest 4.71:1).
  - *Components* (`Components.kt`): pill buttons (filled, tonal, outlined, text), 36 dp pill chips, the segmented control, screen header and pushed-screen bar, card, reason line, v2 snackbar; the icons are the Figma components sheet's, as vector drawables. Small-looking controls still get 48 dp tap areas.
  - *Screens*: For You is one `LazyVerticalGrid` (hero card for #1, 2-column cover tiles with a ⋯ menu); By Genre shows each genre's share and result rows; Series Detail has an edge-to-edge backdrop (light status-bar icons over it, a paper strip once scrolled past), stat tiles and the restyled Vico chart (straight segments, filled area, latest value labelled, an empty state); Library is a 3-column cover grid with rating badges and progress bars, a remembered grid/list switch and search behind a button; Rate Finished has segment progress and 2×5 round score buttons; Import and Settings follow the "lighter" frames. Phase 5's empty, error and loading panels keep their wording and actions in v2 type.
  - *Navigation*: four tabs (For You, Genres, Library, Settings). Import is a pushed screen, opened from the empty Library and Settings; Settings rows open the backup pickers and small pages for Recommender weights, Not interested and Removed series.
  - *Differences from Figma*: the Figma chart has a solid fill under the line and the note said ~14% opacity: built as Figma. Settings has an extra **Recommender weights** row (Phase 5 came after the design). The For You filter button opens a menu with the same filters as the chips. Covers are the real AniList art.
  - *Large text*: checked at 130% and 200%. The hero's dark gradient moves up with the text, and the bottom-bar labels stop growing at 1.5×.
  - *Tests*: Compose UI tests (`app/src/androidTest`) for chips, the segmented control, the hero card and tile menu, the chart, and the four-tab navigation with Import from Library and Settings. Debug builds use the app id `com.manhwarec.app.debug` so they install beside the release.
  - *Release*: version 2.0 (code 4), same signing key as 1.0, installs over it with the library intact (checked on the emulator). `dist\ManhwaRecommender-2.0.apk`.

**2.1 — the Tried status** (built, version 2.1): a sixth status for series sampled without getting hooked, and a flow to re-sort existing Dropped and On-hold series.
  As built:
  - *Status and weight*: `LibraryStatus.TRIED` ("Tried"), listed between On-hold and Dropped. Default weight −0.3 in `DEFAULT_STATUS_WEIGHTS`/`RecConfig.statusWeights`; `libraryWeight` falls back to the default when a saved `rec-config.json` (CLI or phone) predates Tried, so it never silently becomes 0. A rating dominates as for every status (nudge −0.1, as for any negative status). The drop-depth nudge stays Dropped-only. Genre order counts only positive weights, so Tried doesn't count.
  - *Data*: status is a text column, so no database migration. Re-import and restore never change an existing status (`LibraryMerger`), Tried included. Backups keep format 1: a 2.1 backup restores in 2.1 with Tried intact; restored into 2.0, Tried rows are skipped as "unreadable" (2.0 doesn't know the name) and the rest restores. Raising the format number would have made 2.0 refuse the whole file. Older backups restore in 2.1 unchanged.
  - *Sort dropped & on-hold* (`SortScreen.kt`): Dropped and On-hold series (`toSort()`, most recently updated first) one card at a time: cover, title, "Now ● Dropped", genres and year; three equal buttons (Tried, Dropped, On-hold) with a one-line meaning each, plus Skip and swipe-to-skip. No pre-selection; chapter counts aren't shown. Picking the current status keeps it without a write. A change goes through `LibraryEditor.setStatus` (marked `user`); Undo (top bar and snackbar) uses `putBack`, which restores the entry exactly, including its old `updatedAt`, so it returns to the same place in the queue. Opened from a button above the Library grid when the Dropped or On-hold filter is on, and from Settings (with the count).
  - *Status dots*: each status got a colour (v2 Paper family) shown as a dot next to its name; Tried is slate blue `#3F6385` / `#9DBAD6` (see the design note).
  - *CLI*: `mr review`'s status prompt has `t` = Tried; `mr library` lists counts in the app's order; `mr eval` adds the Tried line.
  - *Tests*: `TriedStatusTest` (merge rules, backup round-trip, old and unknown-status backups, the sort queue, setStatus/putBack), weight and evaluator tests, and UI tests for the sort card, the status chips and the Settings entry.
  - *Release*: version 2.1 (code 5), same key; installed over 2.0 on the emulator with the library intact. `dist\ManhwaRecommender-2.1.apk`.
  - *Later feature*: built in 2.2 as "Worth another try" (below).

**2.2 — Worth another try** (built, version 2.2): an optional list that brings back Tried series when there's a good reason. Design: [`docs/superpowers/specs/2026-12-18-worth-another-try-design.md`](superpowers/specs/2026-12-18-worth-another-try-design.md); build plan next to it in `plans/`.
  As built:
  - *The exception*: the only place a library series is suggested, Tried only. For You and By Genre are unchanged (a test checks both still leave Tried out).
  - *Data*: `user.db` version 2 adds `tried_mark` by a Room auto-migration (a new table only); checked by a test that opens a version-1 file built from `schemas/.../1.json`, and on the emulator by installing 2.2 over 2.1 with the library intact. `LibraryEditor` starts a fresh mark when a series becomes Tried (Edit, Sort, Add); Undo (`putBack`) keeps the old one. `TriedMarks.sync` (run before each list) gives series marked Tried in 2.1 their entry's `updatedAt` and fills each missing baseline once from the catalogue. Not now / Don't suggest again are `feedback` kinds, so no migration. Backups stay format 1 with an optional `tried` list; 2.1 ignores it, and restore never replaces a mark the device has.
  - *Selection* (`RetryFinder`, thresholds in `RecConfig.retry`): the normal recommender scores the whole pool with Tried series taken out of the profile and let into the pool (`recommend(onlyIds = …)` keeps only them after scoring, so percentiles are the full pool's). A series shows if it has a reason (rated: MU ≥ 8.0 with ≥ 50 votes or AniList ≥ 80; rising: momentum ≥ 0.9 plus our own growth or an MU monthly climb ≥ 25%; close: similarity ≥ 0.4 to a series rated ≥ 8 or Completed unrated; new chapters: catalogue total ≥ 20 above the baseline) and either something changed since the mark (MU +0.2, AniList +3, newly over the bar, popularity/follows +10% on ≥ 1,000 / ≥ 300, or the new chapters) or the mark is ≥ 90 days old. Snooze 60 days. Ordered by score; For You shows 3, the screen 20.
  - *Calibration*: on the PC library (6 Completed, no ratings), similarity 0.6 was reached by no catalogue series, 0.4 by 0.8% and 0.35 by 7.4%, so "very close" is 0.4. On a copy with 12 Dropped/On-hold series marked Tried, AniList's trending number alone qualified 9 of 12 (it tracks size, not growth), so it doesn't count as rising here; with that rule 5 of 12 came back, each with a concrete reason.
  - *App*: `RetryCard`, the For You section after #20 (`RecList` got a `footer`), the pushed screen, the Library Tried-filter button and a Settings list (`RetryScreen.kt`); `RecEngine.retry` caches per library/catalogue/weights/feedback. Actions have Undo.
  - *CLI*: `mr retry` (says why when the list is empty: no Tried series, none in the catalogue, or waiting out the 3 months).
  - *Tests*: 48 new unit tests (`TriedMarksTest`, `RetryFeedbackTest`, `RetryFinderTest`, `RetrySessionTest`), 4 new UI tests (`RetryUiTest`): 213 unit and 15 UI tests pass. Checked on the emulator in light and dark, at 411 and 360 dp.
  - *Release*: version 2.2 (code 6), same key; installed over 2.1 on the emulator with the library intact. `dist\ManhwaRecommender-2.2.apk`.
  - *Rising* improves as nightly history builds up (7-day changes after ~5 runs, 30-day after ~25).

**2.2.1 — Worth another try polish** (built, version 2.2.1, code 7): the final review's smaller findings.
  - *Review fix already in 2.2*: a score missing from the baseline never counts as "newly over the bar" (per source, only when that source's earlier number is known).
  - *Tried dates*: `LibraryEditor.remove` deletes the mark (re-adding later starts afresh); `MuUpgrader` moves it from `mu:` to `al:` (the AniList entry's own mark wins); `TriedMarks.sync` fills baseline numbers that were missing that day the first time they appear (never replaces a known one); restore skips marks of series not in the library.
  - *Freshness*: `RecEngine.retry`'s cache key includes the day, and the list is rechecked whenever a screen showing it resumes, so "Tried N ago", Not now running out and the 3-month wait move with time. It also works out For You's own list first, so the top 20 never waits behind it. Retry reasons no longer go into the "why recommended" map.
  - *Wording*: a rating rise leads a card only when that rating is itself a reason (a 6.0 → 6.3 rise goes last); `RetryResult.hidden` counts snoozed and never series, and `mr retry` and the empty screen say so; the Settings hidden list says your library isn't changed, and uses your library's titles first.
  - *Tests*: 220 unit (7 new) and 15 UI tests pass. Installed over 2.2 on the emulator with the library intact; empty state and Settings text checked. `dist\ManhwaRecommender-2.2.1.apk`.

**2.3 — manga and release years** (built, version 2.3): manga recommendations as a second, separate list, and a "first came out" filter on By Genre. Design: [`docs/superpowers/specs/2026-12-31-manga-and-year-filter-design.md`](superpowers/specs/2026-12-31-manga-and-year-filter-design.md).
  As built:
  - *The rule*: manhwa is the priority. Manga is never mixed into a manhwa list, is fetched after manhwa, gets the MangaUpdates requests manhwa leaves, and loses ties.
  - *Kinds* (`model/SeriesKind.kt`): `MANHWA` (KR) and `MANGA` (JP), manhwa first. Manhua stays out.
  - *Recommender*: a `Recommender` now only holds the series of `RecConfig.countries`; the rest of the catalogue it is given is ignored. `Recommender.forKind(catalog, cfg, kind)` builds one for a kind with the same weights. So genre/tag weighting, similarity, community links and percentiles of the manhwa lists are computed over manhwa only, exactly as before manga was in the catalogue (`manhwaListIsTheSameWithOrWithoutMangaInTheCatalogue` compares ids, scores, parts and reasons). The cost: each list reads only the "readers of X recommend Y" links recorded on its own kind's pages, so a link that exists only on a manhwa's page and points at a manga isn't seen by the manga list (one recorded on the manga's page, pointing at a manhwa you read, is). Your library still counts whatever its country: a library series the recommender doesn't hold is described from its own record. `RecSession` builds the manhwa recommender straight away and the manga one the first time it's asked for; Worth another try, tuning and `mr eval` use the manhwa one only. One set of weights for both.
  - *Start years*: `RecFilter.fromYear` / `toYear` (either may be null). Checked last in the pool filter, so a series with no start year is counted in `RecResult.skippedUnknownYear` only if it passed everything else, and only while a year is set. `Recommender.yearRange()` gives the oldest and newest start year that can be suggested; `yearsText` writes "2019–2023", "since 2020", "up to 2015".
  - *Nightly catalogue* (`CatalogueBuilder`): `BuildOptions.mangaPopular` (5000) and `mangaNewest` (1000); both 0 builds a manhwa-only catalogue. AniList manhwa lists first, then manga with `putIfAbsent`, so a record already taken is never replaced (`AniListApi.byPopularity(country, …)` / `newest(country, …)` replace the Korean-only calls). MangaDex: `crawl("ko")`, then `crawl("ja")` as its own source `mangadex-links-manga`, keeping only the links of manga that are in the catalogue (MangaDex has about 70,000 Japanese entries; all of them would add about 7 MB to every download). Manga are mapped from the Japanese links and everything else from the Korean links alone, so a manhwa's IDs are found exactly as before. If the Japanese crawl fails, or stops well short of the number MangaDex reports, the Korean links are kept and the failure is recorded; if the Korean crawl fails the Japanese one is skipped and the table is published empty as before, which is what makes the app and `mr import` fetch the Korean links themselves. MangaUpdates: `MuSchedule.plan` is run for manhwa (and library series from anywhere) with the whole budget, then for manga with `budget =` what's left; `maxPerRun` and `--mu-max` went from 4000 to 6000. Without a schedule (`mr fetch`): the top `muTopN` manhwa plus the top `muTopN / 2` manga. `BuildReport` has `mangaCount` and `muPlanManga`; the run summary shows both plans.
  - *Catalogue format*: unchanged (schema version 2): no table or column changed, only new read-only queries (`CatalogDao.countOfCountry`, `idsOfCountry`, `comicCountries`). **An app older than 2.3 still downloads the new catalogue, and is slightly worse off with it**: 2.2.1 works out tag rarity over every series in the file, so with manga in it its manhwa lists shift a little, the first list is slower, and Settings counts manga as "Korean series". Nothing breaks, but install 2.3 before (or right after) the nightly job starts publishing manga; until then the workflow can run `mr refresh --manga-popular 0 --manga-newest 0`.
  - *App*: `Prefs.kind` (in memory only, and `MainActivity` sets it back to Manhwa on every fresh start, so opening the app always lands on Manhwa; a rotation or coming back from Home keeps what was showing) is shared by For You and By Genre; `KindSwitch` is the Manhwa | Manga segmented control under both headers. `RecEngine` keeps results, genre order and year range per kind, and shows "Setting up the recommender" while the manga one is built. For You: unchanged apart from the switch; the Worth another try section shows on Manhwa only, and `warmUp`/`retry` still work out the manhwa list first. By Genre: genre and year choices are kept per kind (`Prefs.genrePicks`; manhwa keeps its old keys), a "First came out" row with From and To menus (`YearRow`, newest year first; picking From later than To moves To along, and the reverse), and a list appears when a genre or a year is chosen. The years go into the filter on By Genre only, so For You's top 20 never sees them. Count line: "Top 20 of 340 with Action and Fantasy, from 2019–2023". Empty states: years that leave nothing offer **Any year**; a catalogue from before manga (`CatalogInfo.mangaCount == 0`) shows "No manga in the catalogue yet" with **Refresh data now**. Settings shows "N manhwa · M manga". Wording that said "Korean series" or "about 9 MB" was updated (the size is an estimate, see below).
  - *Manga in the library*: nothing new was needed to add one (Add's AniList search and the import already took any country). With manga in the catalogue they now get numbers and charts on Series Detail, are found by Add's offline search, and are matched by the import from any of their titles.
  - *Manga lists are optional in the nightly build*: the manhwa lists are still the one thing that stops the job. If AniList fails during the manga lists (`anilist-manga`), that night's catalogue is built without manga (all or nothing, and no Japanese MangaDex crawl), manhwa untouched; the app then shows "No manga in the catalogue yet" on the Manga side until the next good night.
  - *Manhwa first on ties* (`TitleIndex(entries, first)`, `IdResolver.preferManhwa`): the title index takes the set of series that win a tie; the app's search passes the manhwa, so two equally good matches list the manhwa first (scores are untouched). In the import the rule is kept narrow, because a wrong guess quietly adds the wrong series: a row **with no links at all** whose best title match is an exact tie between one Korean comic and comics known to be from other countries resolves to the manhwa; the year check still runs on it. It stays a question for the review list when the row has any link, when one of the tied series is already in your library, when there are two Korean series, when a country isn't known, when one is a novel or one-shot, or when the manhwa only comes close; nor when another row of the same file is one of the tied series (by its link, or resolved earlier), which is the first-import version of "already in your library". Countries come from this import's own lookups and the catalogue (`CatalogDao.comicCountries`), never from extra requests.
  - *Light novels*: the Japanese AniList lists are fetched with `format: MANGA` (`comicsOnly`), so the 5,000 + 1,000 entries aren't spent on light novels and one-shots, which are never recommended. The Korean query is unchanged, byte for byte (`anilistListQueries` test).
  - *CLI*: `mr recommend --manga`, `--from-year`, `--to-year` (prints how many were skipped for an unknown year, and says when the catalogue holds no manga); `mr genres --manga`; `mr fetch` / `mr refresh` take `--manga-popular` and `--manga-newest` and report "N series (K manhwa, M manga)".
  - *Tests*: all 249 shared JVM tests pass. New ones cover the year filter and its unknown-year count, the year range and wording, the manhwa list being unchanged by manga, the manga list (manga only, library and hidden series left out, taste taken from manhwa you read), the catalogue build with manga (counts, unlinked Japanese entries dropped, no manga when both counts are 0, a failed Japanese crawl keeping the Korean links, MangaUpdates budget to manhwa first) and the schedule's budget.
  - *Release*: version 2.3 (code 8). A debug APK builds; the signed release APK is built on the PC with the usual key.
  - *Checked against the real sites* (1 Jan 2027, from the build session, into a scratch folder; nothing was published): a full `mr refresh` with MangaUpdates limited to 100 requests gave **11,933 series: 5,933 manhwa and 6,000 manga**, every source ok. `catalog.db.gz` was **13.5 MB** (43 MB unpacked; 9 MB / 27 MB before manga). It will be somewhat bigger once MangaUpdates has been through the manga (its alternative titles and numbers were missing for all but 100 series), so the app says "about 15 MB". AniList took 8 min for the four lists (240 requests), MangaDex numbers 6 min, and the two MangaDex link crawls about 10 min uncached: 10,901 Korean entries, and all 94,787 Japanese ones (the crawl reached MangaDex's own total), of which 5,191 are manga in the catalogue. 3,429 manhwa and 4,974 manga have a MangaUpdates ID, so with the 6,000 cap the manga backlog takes about two nights, after manhwa each night. The HTTP cache file grew to about 310 MB because of the Japanese crawl pages, which the workflow's cache step will now carry. Against that catalogue, with a six-row test import (three manhwa, Berserk by link, Vinland Saga by title, One Punch-Man by title): `mr recommend` and `mr recommend --manga` gave separate lists with reasons from both kinds ("AniList readers of Tower of God recommend it" on a manga), Berserk was left out of the manga list, `--from-year`/`--to-year` narrowed the pool (683 Action manga since 2018), and One Punch-Man, which ties between two manga, went to review.
  - *Not checked yet*: there was no emulator or phone where this was built, so the app and its UI tests were compiled (and a debug APK built) but **not run on a device**: the switch, the year pickers and the new empty states have not been seen on screen. The nightly workflow itself hasn't run with manga, so its real duration with the full MangaUpdates step and the cache size in GitHub are still to be read off the first runs.

## Verification
- Unit tests (`./gradlew :shared:jvmTest`) for import, ID resolution, matcher, merge rules, scoring.
- Phase 1: run `cli import` on your export → every row accounted for (accepted + review = total rows); spot-check the rows without an AniList link; `cli recommend` shows no library titles; `cli eval` prints hit-rate vs baseline.
- Phase 2: manual `workflow_dispatch` run; check logs via `gh run view`; download the asset and inspect counts; second run shows deltas.
- UI tests (`./gradlew :app:connectedDebugAndroidTest`) for the v2 components and navigation.
- Phases 3–4: install the debug APK on an emulator/your phone; drive the flows with adb + screenshots (Android emulator QA); verify a re-import never changes an edited status/rating and only raises chapters.
