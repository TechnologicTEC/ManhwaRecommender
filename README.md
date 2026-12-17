# Manhwa Recommender

A personal Android app that recommends Korean manhwa I haven't read yet, based on my reading history.

- [Plan](docs/plan.md)
- [Architecture](docs/architecture.md)

Status: Phase 1 (command-line recommender) built. Android app comes in Phase 3.

## Command line (Phase 1)

Needs JDK 21 (`JAVA_HOME` set). Build once:

```powershell
.\gradlew.bat :cli:installDist
```

Then, from the repository folder:

| Command | What it does |
|---|---|
| `.\mr.cmd import` | Imports the newest MangaFire CSV in `data/import/` (or pass a path). Safe to re-run: only adds new series and raises chapters read. |
| `.\mr.cmd review` | Walks through rows the import couldn't match with confidence; you pick the series. `--list` just shows them. |
| `.\mr.cmd fetch` | Builds the series catalogue from AniList, MangaDex and MangaUpdates (~20–30 min the first time, cached after). |
| `.\mr.cmd recommend` | Top 20 overall, each with reasons. |
| `.\mr.cmd recommend --genre Fantasy` | Top 20 in one or more main genres (`--genre Action,Fantasy`; add `--any` to match any of them). |
| `.\mr.cmd genres` | Main genres, ordered by how much of your history falls in each. |
| `.\mr.cmd eval` | Holdout test: hides some series you liked and checks they'd be recommended, against a popularity-only baseline. |
| `.\mr.cmd library` | Library summary (`--all` lists everything). |

Filters for `recommend`: `--ongoing`, `--completed`, `--min-chapters 100`, `-n 30`, `--why` (score breakdown).

Your library, the catalogue and API caches live in `data/local/` and your exports in `data/import/`; both folders are git-ignored.
Recommender weights can be overridden in `data/local/rec-config.json` (same fields as `RecConfig`).
