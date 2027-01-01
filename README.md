# Manhwa Recommender

A personal Android app that recommends Korean manhwa I haven't read yet, based on my reading history. Since 2.3 it also recommends manga, as a separate list: manhwa stays first.

- [Plan](docs/plan.md)
- [Architecture](docs/architecture.md)

Status: Phases 1–5 built: command-line recommender, nightly catalogue on GitHub Actions, and the Android app (library, recommendations, tuning), released as a signed APK. Version 2.0 is the v2 redesign ([design note](docs/design/v2-design.md)): warm "paper" colours in light and dark, big covers, and four tabs. Version 2.1 adds the **Tried** status and **Sort dropped & on-hold** (see [Statuses](#statuses)). Version 2.2 adds **Worth another try**, which brings Tried series back when there's a good reason (see [Worth another try](#worth-another-try)); 2.2.1 polishes it. See [Install on your phone](#install-on-your-phone). Version 2.3 adds **manga** behind a Manhwa | Manga switch and a **first came out** (from year – to year) filter on Genres (see [Manga](#manga) and the [design note](docs/superpowers/specs/2026-12-31-manga-and-year-filter-design.md)).

## Command line

Needs JDK 21 (`JAVA_HOME` set). Build once:

```powershell
.\gradlew.bat :cli:installDist
```

Then, from the repository folder:

| Command | What it does |
|---|---|
| `.\mr.cmd import` | Imports the newest MangaFire CSV in `data/import/` (or pass a path). Safe to re-run: only adds new series and raises chapters read. |
| `.\mr.cmd review` | Walks through rows the import couldn't match with confidence; you pick the series (and a status, `t` = Tried, when the row's folder isn't a MangaFire one). `--list` just shows them. |
| `.\mr.cmd sync` | Downloads the catalogue the nightly job built (a few MB, only when it has changed). Includes 7/30-day changes once enough days of history exist. |
| `.\mr.cmd fetch` | Builds a catalogue on this PC instead (~15–30 min for manhwa alone, longer with manga; no history, so no 7/30-day changes). `--manga-popular 0 --manga-newest 0` leaves manga out. |
| `.\mr.cmd recommend` | Top 20 overall, each with reasons. |
| `.\mr.cmd recommend --genre Fantasy` | Top 20 in one or more main genres (`--genre Action,Fantasy`; add `--any` to match any of them). |
| `.\mr.cmd recommend --manga` | The same for manga instead of manhwa (works with every other option). |
| `.\mr.cmd recommend --from-year 2020 --to-year 2023` | Only series that first came out in those years (either one alone also works). |
| `.\mr.cmd genres` | Main genres, ordered by how much of your history falls in each (`--manga` counts the manga in the catalogue). |
| `.\mr.cmd eval` | Holdout test: hides some series you liked and checks they'd be recommended, against a popularity-only baseline. Also shows where your Dropped and Tried series would land. |
| `.\mr.cmd eval --tune --save` | Tunes the recommender's weights on your library and keeps them only if they find more hidden series (see [Tuning](#tuning-the-recommender)). |
| `.\mr.cmd retry` | Worth another try: your Tried series with a good reason for another go, each with why (`-n 5` for fewer). Same list as the app. |
| `.\mr.cmd library` | Library summary (`--all` lists everything). |

Filters for `recommend`: `--ongoing`, `--completed`, `--min-chapters 100`, `--from-year 2020`, `--to-year 2023`, `-n 30`, `--why` (score breakdown). With a year set, series whose start year isn't known are left out and counted. Everything can be combined: `.\mr.cmd recommend --manga --genre Action --from-year 2020`.

Your library, the catalogue and API caches live in `data/local/` and your exports in `data/import/`; both folders are git-ignored.
Recommender weights can be overridden in `data/local/rec-config.json` (same fields as `RecConfig`); `mr eval --tune --save` writes it.
`mr sync` and `mr import` also move series you kept as MangaUpdates-only to their AniList entry once AniList has them (status, rating and chapters kept).

## Nightly catalogue (Phase 2)

[`.github/workflows/nightly.yml`](.github/workflows/nightly.yml) runs every day at 18:17 UTC (and on demand from the Actions tab: **Nightly catalogue → Run workflow**). It only handles public series data; your library never leaves your devices.

1. Downloads `history.db.gz` from the [`history`](../../releases/tag/history) release: one row of numbers per series per day.
2. Runs `mr refresh`: AniList (the 5,000 most popular and 1,000 newest Korean series, then the same for manga), MangaDex (follows, cross-site links) and MangaUpdates (ratings, chart positions). MangaUpdates is one request per series, so ongoing, new (started in the last 90 days) and the 600 most popular series are looked up daily and the rest once a week, about one request a second. Manhwa always goes first: manga gets the MangaUpdates requests manhwa leaves (6,000 a night in all), so its numbers fill in over the first few nights. `--manga-popular` and `--manga-newest` change how many manga are taken (both 0: none).
3. Adds today's snapshot. If a source fails, its last good numbers are carried forward (and marked as old) instead of being zeroed. From the history it computes each series' popularity and follows change over 7 and 30 days and the last 90 daily values for charts.
4. Uploads `history.db.gz` (plus a dated copy once a week, the last 8 kept) and publishes `catalog.db.gz` and `catalog-meta.json` on the [`catalog-latest`](../../releases/tag/catalog-latest) release.

The run fails (and GitHub emails you) only if AniList fails or the history can't be read; other sources failing show as warnings on the run page. A run took roughly 30–90 minutes with manhwa alone. The first run with manga (about 6,000 of them) took 1 hour 47 minutes; later ones should be shorter, since the first is the longest. GitHub Actions is free for public repositories, so this costs nothing.

7-day changes appear after about 5 nightly runs and 30-day changes after about 25 (they need a reading from roughly that long ago). Until then the recommender's momentum uses AniList's "trending" number and MangaUpdates' monthly chart, as before.

**If the history file is ever damaged:** download the newest `history-YYYY-Www.db.gz` from the `history` release, upload it there as `history.db.gz` (replacing the broken one), and re-run the workflow. Days after that copy are lost; everything else continues.

Run it locally (writes to `data/server/`, never `data/local/`): `.\mr.cmd refresh --publish-dir out`.

## Install on your phone

The app is a signed APK file you install yourself ("sideloading"); it isn't on the Play Store.

**Build it** (needs JDK 21 and the Android SDK; Gradle finds the SDK through `ANDROID_HOME` or a git-ignored `local.properties` with `sdk.dir=...`):

```powershell
.\gradlew.bat :app:assembleRelease
```

The file is `app\build\outputs\apk\release\app-release.apk` (about 7 MB). Releases are also copied to `dist\` (`ManhwaRecommender-1.0.apk` … `ManhwaRecommender-2.3.apk`). Both folders are git-ignored.

**Install it, either way:**

- *Copy the file.* Plug the phone in by USB (choose "File transfer" on the phone) and copy the APK to its Download folder, or send it to yourself (Google Drive, email). On the phone, open it from the **Files** app. Android asks once to allow installing apps from that app: allow it, go back, tap **Install**. If Play Protect says the app is from an unknown developer, tap **More details → Install anyway** (it's your own app, signed with your own key).
- *USB debugging (adb).* On the phone: **Settings → About phone → Software information**, tap **Build number** seven times to turn on Developer options; then **Settings → Developer options → USB debugging** on. Plug the phone in and allow this computer when the phone asks. Then:

  ```powershell
  & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\release\app-release.apk
  ```

On first start the app downloads the series catalogue (about 19 MB with manga, 9 MB before; it waits for a connection if there's none). Then import your MangaFire export: **Library → Import MangaFire CSV** (shown while the library is empty) or **Settings → Import from MangaFire**.

**Updating:** build again and install the new APK the same way, over the old one. Your library, ratings and settings stay. This only works with the same signing key (below). As a precaution, save a backup first (**Settings → Export library backup**). To update to 2.3, install `dist\ManhwaRecommender-2.3.apk` over 2.2.1 or any earlier version; the Manga tab fills in after the next catalogue download (**Settings → Refresh data now**). 2.2 adds one table to `user.db` (when each series became Tried); nothing already there changes. Backups made before 2.2 restore as before. A 2.2 backup also restores in 2.1: 2.1 ignores the Tried dates and the Not now / Don't suggest again choices, and keeps everything else. (Version 2.0 doesn't know Tried at all, so restoring a 2.1 or 2.2 backup there skips the Tried series as "unreadable".)

**If you installed a test (debug) build before:** a release build can't be installed over it, because they're signed with different keys. In the old app, **Settings → Export library**, then uninstall it, install the release APK and **Settings → Restore a backup**.

### The signing key

Every version of the app must be signed with the same key, or Android refuses to install it over the previous one. The key and its password live outside the repository, in `%USERPROFILE%\.manhwarec`:

- `manhwarec-release.p12`: the key.
- `keystore.properties`: where the key is and its password (a long random one), which Gradle reads when it builds the release APK.

**Back up that folder** (USB stick, cloud drive, or the password file in a password manager). If it's lost, a new version can only be installed after uninstalling the app, which deletes the library on the phone unless you exported it first. Never put either file in the repository; `.gitignore` refuses them anyway. `scripts\make-signing-key.ps1` made them and won't overwrite an existing key. A build without the key still works but gives an unsigned APK that can't be installed.

## Android app (Phases 3–5, v2 look)

For development, `.\gradlew.bat :app:assembleDebug` builds `app\build\outputs\apk\debug\app-debug.apk`. It installs as a separate app (`com.manhwarec.app.debug`, with its own empty library) beside the release build. UI tests: `.\gradlew.bat :app:connectedDebugAndroidTest` with an emulator or phone connected.

The look (v2): warm paper and ink colours with one terracotta accent, following the phone's light or dark setting; the Manrope font (bundled, [licence](docs/licenses/Manrope-OFL.txt)); real AniList covers up front. Four tabs at the bottom: **For You**, **Genres**, **Library**, **Settings**.

What it does so far:

- **For You** (the first tab): a **Manhwa | Manga** switch at the top (it always starts on Manhwa), then your top 20 Korean series you haven't read, or your top 20 manga. The two are never mixed. The #1 pick is a big cover card; #2–#20 are a 2-column grid of covers (the **⋯** on a cover has Add to library and Not interested). Each has up to three reasons ("Similar to X you're reading", "AniList readers of Y recommend it", "Rated 8.3 on MangaUpdates"...). Same list as `mr recommend`. It updates by itself when your library changes. The first list after opening the app takes about 2 seconds (it says which of three steps it's on): the app keeps a small copy of what the recommender needs, made once right after each catalogue download.
- **Genres**: the same Manhwa | Manga switch, then tap one or more main genres (the ones you read most are listed first, with how much of your reading has each) and choose whether a series needs **all of them** or **any of them**. Under that, **First came out**: a **From** year and a **To** year (leave either on Any for "since 2020" or "up to 2015"). Top 20 of what matches; a year on its own, with no genre, also gives a list. Series whose start year isn't known are left out while a year is set, and the list says how many. The years only apply here: For You's top 20 is never affected. Genre and year choices are remembered separately for manhwa and manga.
- **Filters** on both lists (also in the **For You** header's filter button): **Ongoing** or **Completed**, and a minimum length (30, 50, 100 or 200 chapters). With a minimum length, series whose chapter count isn't known are left out, and the list says how many. The filters are remembered and shared by both lists.
- On each recommendation: **Not interested** hides it from now on (tap **Undo** on the message that appears, or later **Show again** in Settings), and **Add to library** asks for a status and adds it. Tap the card for its **Series Detail**.
- **Series Detail**: the cover edge to edge, every known title, synopsis, genres and tags, why it was recommended, AniList / MangaUpdates / MangaDex numbers as tiles with their 7- and 30-day changes, and a chart of the last 90 days: AniList members, MangaDex follows or MangaUpdates' monthly chart position (drawn so that up always means better). Charts appear once the nightly job has a few days of history for a series. Also reachable from a library series: **Series details** on its edit screen.
- **Library**: every series as a cover grid with your 1–10 rating and a reading-progress bar (the button next to the sort switches to a list, and the app remembers which). Search by title from the header. Filter by status or rating, sort by recently updated, title or rating. Tap a series to change anything or remove it (a removed series is never added back by an import; Settings lists them with **Allow again**). **Add** searches every known title of a series (English, romanised, Korean, MangaUpdates names), then AniList for anything not in the catalogue.
- **Rate finished** (the star at the top of Library): your Completed series without a rating, one card at a time. Tap 1–10, or swipe the card away to skip it.
- **Sort dropped & on-hold** (a button above the Library when you filter by Dropped or On-hold, and a row in Settings): your Dropped and On-hold series one card at a time (cover, title, genres), with big **Tried**, **Dropped** and **On-hold** buttons and **Skip for now** (or swipe the card away). Nothing is chosen for you, and chapter counts aren't shown or used. A change counts as your own edit, so a re-import never changes it back. It shows how many are left, and **Undo** (top right, or on the message) takes back the last choice.
- **Import** (opened from the empty Library or **Settings → Import from MangaFire**): pick your MangaFire CSV. Same rules as `mr import`: new series are added, chapters only go up, statuses and ratings you set are never changed. Rows it can't match with confidence wait in a review list where you pick the series or leave it out. Importing the same file again won't ask about those rows a second time, unless a row has changed (for example, it gained a link). It looks every series up online, so a large export takes a few minutes; the screen stays on meanwhile.
- **Settings**: the catalogue card (when it was built and last checked, **Refresh data now**), then one list: **Import from MangaFire**, **Sort dropped & on-hold** (with how many there are), **Export library backup** and **Restore a backup** as a JSON file (restoring a saved copy follows the same rules as a re-import), **Recommender weights** (see [Tuning](#tuning-the-recommender)), **Not interested** (each with **Show again**) and **Removed series** (each with **Allow again**).
- **Worth another try**: a section at the end of For You (up to 3, with **See all**), also opened from the Library's Tried filter. It brings back series you marked Tried once there's a good reason. See [Worth another try](#worth-another-try).
- **When something's missing or wrong**, the screen says what and offers one next step: the catalogue downloading or waiting for internet (**Open internet settings**), a failed download (**Try again**), a damaged catalogue (**Download it again**), an empty library (**Import MangaFire export**), filters that leave nothing (**Clear filters** / **Show series with any of them**). A note above the lists says when the catalogue is more than 3 days old or a source failed in the last nightly update.
- A series you kept as **MangaUpdates-only** at import review moves to its AniList entry by itself once AniList adds it (checked after each catalogue download), keeping its status, rating and chapters; if you'd also added the AniList copy, the two are combined.

### Statuses

Each status has a coloured dot next to its name (Library filters and covers, the status pickers, Series Detail):

| Status | Meaning | Pulls recommendations (when not rated) |
|---|---|---|
| Reading | Reading it now | towards similar series (+0.8) |
| Completed | Finished it | towards similar series (+1.0) |
| On-hold | Hooked, just paused | very slightly towards (+0.1) |
| **Tried** (new in 2.1) | Sampled it, not hooked yet, might come back | slightly away (−0.3) |
| Dropped | Not for me | away (−0.8) |
| Plan to Read | Not started | not at all (0) |

A 1–10 rating always counts more than the status. Every series in your library, whatever its status, is left out of For You and Genres. The one exception is the separate Worth another try list (below), which shows Tried series only. Tried is only ever set by you: MangaFire exports have no Tried folder, a re-import never changes a status you set, and nothing is guessed from chapter counts. The weights are in `RecConfig.statusWeights`; a weights file saved before 2.1 uses −0.3 for Tried.

The chart uses [Vico](https://github.com/patrykandpatrick/vico) (free, open source), the chart library the plan picked.

Where things live on the phone: your library is `user.db`, the only file included in Android's automatic backup to your Google account. The catalogue (`catalog.db`, about 43 MB with manga) is downloaded on first start and then checked each night on Wi-Fi when the battery isn't low; it only downloads when the nightly build changed and its format matches the app, and it is checked against its published checksum before it replaces the old one.

### Manga

New in 2.3. The catalogue now also holds manga (Japanese series: the 5,000 most popular on AniList and the 1,000 newest), so:

- **For You** and **Genres** have a **Manhwa | Manga** switch. Manga is its own top 20, worked out the same way and with the same reasons; everything in your library shapes it, manhwa included.
- A manga in your library gets its numbers and 90-day chart on Series Detail, and **Add** finds manga from any of their titles without going online. Adding a manga was already possible before; it just had no numbers.
- **Manhwa stays first.** The app opens on Manhwa every time you start it, the manhwa lists are exactly what they were without manga (manga isn't even looked at when they're worked out), the nightly job fetches manhwa first, and Worth another try stays about manhwa.
- If the catalogue on the phone is from before manga was added, the Manga side says so and offers **Refresh data now**.

One thing this gives up: AniList's "readers of X recommend Y" isn't followed from a manhwa to a manga or back. Manhua (Chinese series) is still not recommended.

### Worth another try

Some favourites only click on a second attempt. This list (new in 2.2) brings back a series you marked **Tried** when it has a reason now **and** either something changed since you tried it, or you tried it at least 3 months ago. That way something you set aside last week doesn't come straight back.

Reasons (any one is enough):
- **Highly rated**: MangaUpdates 8.0 or more with at least 50 votes, or AniList 80% or more.
- **Rising**: in the top 10% of the catalogue for growth, from our own 7/30-day history or a big climb on MangaUpdates' monthly chart. AniList's "trending" number doesn't count on its own: it mostly reflects how big a series already is.
- **Very close to a favourite**: a series you rated 8 or more, or finished without a rating. The cut-off (0.4) was set from your library: roughly the closest 1% of the catalogue.
- **New chapters**: the catalogue's chapter total is 20 or more higher than when you tried it. Your own chapter count is never used.

"Something changed" means the rating went up (MangaUpdates +0.2 or AniList +3), it newly cleared the rating bar, AniList popularity or MangaDex follows grew 10% or more, or 20+ new chapters came out. For this the app keeps when each series became Tried and its numbers at that moment (from the catalogue). A series you'd already marked Tried before 2.2 counts from the last time you changed its entry, and its numbers are taken on the first day of 2.2.

Numbers that weren't known on the day a series was marked Tried (MangaUpdates is fetched weekly for most series) are filled in when they first appear; a number that was missing never counts as "it got better". Removing a series forgets its Tried date; a MangaUpdates-only series that moves to AniList keeps it. The list is worked out again each day and whenever you come back to the app.

On each: **Start reading again** (sets Reading, as your own edit), **Not now** (hides it for 60 days), **⋯ → Don't suggest again** (hides it for good; it stays Tried, and **Settings → Hidden from Worth another try** has **Show again**). All three have Undo. Tapping it opens Series Detail. The thresholds are in `RecConfig.retry`.

"Rising" gets better as the nightly job builds up history: 7-day changes after about 5 runs, 30-day changes after about 25 (around mid-January 2027). Until then it's mostly MangaUpdates' monthly chart.

## Tuning the recommender

The recommender adds up six parts (your taste, similarity to your favourites, AniList readers' picks, ratings, popularity, rising). Tuning finds the mix that works best for *your* history: it hides some series you like, checks which weights bring them back near the top, and only keeps weights that do better than the current ones on a fresh set of hidden series. Nothing is guessed: if there isn't enough to go on (fewer than 20 series you're reading, finished or rated 6+), it says so.

**On the phone** (simplest, since your ratings live there): **Settings → Recommender weights → Tune on my library**. It takes a minute or two; it shows the current and tuned results side by side, and **Use tuned weights** appears only if they're better. **Back to the built-in weights** undoes it.

**On the PC:** `.\mr.cmd sync`, then `.\mr.cmd eval --tune --save` (about 20 seconds). To use the result on the phone, copy `data\local\rec-config.json` to the phone and pick it in **Settings → Recommender weights → Load from file**. (The ratings you give on the phone don't reach the PC's library, so once you've rated, tune on the phone.)

**When to re-tune:**

1. After you've rated your finished series (**Library → ★ Rate finished**). Ratings are the strongest signal; today there are none, so tuning only sees statuses.
2. After about 25 nightly runs, when 30-day popularity changes exist (roughly mid-January 2027 if the nightly job runs every day). Before that, "rising" is judged from AniList's trending and MangaUpdates' chart.
3. Then now and again, after rating 10 or more new series.

Measured on 18 Dec 2026 (no ratings, 1 day of history): the built-in weights find 14.5% of hidden series in the top 20 (35.0% in the top 50), popularity alone 14.1% (25.0%), tuned weights 23.6% (45.0%).
