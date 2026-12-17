# Manhwa Recommender

A personal Android app that recommends Korean manhwa I haven't read yet, based on my reading history.

- [Plan](docs/plan.md)
- [Architecture](docs/architecture.md)

Status: Phases 1–3 built (command-line recommender, nightly catalogue on GitHub Actions, Android app with your library). Recommendation screens on the phone come in Phase 4.

## Command line

Needs JDK 21 (`JAVA_HOME` set). Build once:

```powershell
.\gradlew.bat :cli:installDist
```

Then, from the repository folder:

| Command | What it does |
|---|---|
| `.\mr.cmd import` | Imports the newest MangaFire CSV in `data/import/` (or pass a path). Safe to re-run: only adds new series and raises chapters read. |
| `.\mr.cmd review` | Walks through rows the import couldn't match with confidence; you pick the series. `--list` just shows them. |
| `.\mr.cmd sync` | Downloads the catalogue the nightly job built (a few MB, only when it has changed). Includes 7/30-day changes once enough days of history exist. |
| `.\mr.cmd fetch` | Builds a catalogue on this PC instead (~15–30 min, no history, so no 7/30-day changes). |
| `.\mr.cmd recommend` | Top 20 overall, each with reasons. |
| `.\mr.cmd recommend --genre Fantasy` | Top 20 in one or more main genres (`--genre Action,Fantasy`; add `--any` to match any of them). |
| `.\mr.cmd genres` | Main genres, ordered by how much of your history falls in each. |
| `.\mr.cmd eval` | Holdout test: hides some series you liked and checks they'd be recommended, against a popularity-only baseline. |
| `.\mr.cmd library` | Library summary (`--all` lists everything). |

Filters for `recommend`: `--ongoing`, `--completed`, `--min-chapters 100`, `-n 30`, `--why` (score breakdown).

Your library, the catalogue and API caches live in `data/local/` and your exports in `data/import/`; both folders are git-ignored.
Recommender weights can be overridden in `data/local/rec-config.json` (same fields as `RecConfig`).

## Nightly catalogue (Phase 2)

[`.github/workflows/nightly.yml`](.github/workflows/nightly.yml) runs every day at 18:00 UTC (and on demand from the Actions tab: **Nightly catalogue → Run workflow**). It only handles public series data; your library never leaves your devices.

1. Downloads `history.db.gz` from the [`history`](../../releases/tag/history) release: one row of numbers per series per day.
2. Runs `mr refresh`: AniList (all Korean series it will page through), MangaDex (follows, cross-site links) and MangaUpdates (ratings, chart positions). MangaUpdates is one request per series, so ongoing, new (started in the last 90 days) and the 600 most popular series are looked up daily and the rest once a week, about one request a second.
3. Adds today's snapshot. If a source fails, its last good numbers are carried forward (and marked as old) instead of being zeroed. From the history it computes each series' popularity and follows change over 7 and 30 days and the last 90 daily values for charts.
4. Uploads `history.db.gz` (plus a dated copy once a week, the last 8 kept) and publishes `catalog.db.gz` and `catalog-meta.json` on the [`catalog-latest`](../../releases/tag/catalog-latest) release.

The run fails (and GitHub emails you) only if AniList fails or the history can't be read; other sources failing show as warnings on the run page. A run takes roughly 30–90 minutes; the first one is the longest. GitHub Actions is free for public repositories, so this costs nothing.

7-day changes appear after about 5 nightly runs and 30-day changes after about 25 (they need a reading from roughly that long ago). Until then the recommender's momentum uses AniList's "trending" number and MangaUpdates' monthly chart, as before.

**If the history file is ever damaged:** download the newest `history-YYYY-Www.db.gz` from the `history` release, upload it there as `history.db.gz` (replacing the broken one), and re-run the workflow. Days after that copy are lost; everything else continues.

Run it locally (writes to `data/server/`, never `data/local/`): `.\mr.cmd refresh --publish-dir out`.

## Android app (Phase 3)

Build the app (needs the Android SDK; Gradle finds it through `ANDROID_HOME` or a git-ignored `local.properties` with `sdk.dir=...`):

```powershell
.\gradlew.bat :app:assembleDebug
```

The file is `app\build\outputs\apk\debug\app-debug.apk`. Copy it to the phone and open it (Android asks you to allow installing from that app once), or with the phone plugged in and USB debugging on: `adb install -r app\build\outputs\apk\debug\app-debug.apk`.

What it does so far:

- **Library**: every series with its status, chapters read and your 1–10 rating. Filter by status or rating, sort by recently updated, title or rating. Tap a series to change anything or remove it (a removed series is never added back by an import; Settings lists them with **Allow again**). **Add** searches every known title of a series (English, romanised, Korean, MangaUpdates names), then AniList for anything not in the catalogue.
- **Rate finished** (the star at the top of Library): your Completed series without a rating, one card at a time. Tap 1–10, or swipe the card away to skip it.
- **Import**: pick your MangaFire CSV. Same rules as `mr import`: new series are added, chapters only go up, statuses and ratings you set are never changed. Rows it can't match with confidence wait in a review list where you pick the series or leave it out. Importing the same file again won't ask about those rows a second time, unless a row has changed (for example, it gained a link). It looks every series up online, so a large export takes a few minutes; the screen stays on meanwhile.
- **Settings**: when the catalogue was built and last checked, **Refresh data now**, and **Export / Import library** as a JSON file. Importing a saved copy follows the same rules as a re-import.

Where things live on the phone: your library is `user.db`, the only file included in Android's automatic backup to your Google account. The catalogue (`catalog.db`, about 27 MB) is downloaded on first start and then checked each night on Wi-Fi when the battery isn't low; it only downloads when the nightly build changed and its format matches the app, and it is checked against its published checksum before it replaces the old one.
