# Architecture — data flow

Personal data (your CSV, library, ratings, feedback) stays on the phone. The nightly GitHub Actions job only handles public series data and publishes a catalogue file the phone downloads. Recommendations are computed on the phone, so they update instantly when you edit your library.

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
        CAT[(catalog.db: series, aliases, stats, deltas, trend)] --> REC[Recommender: one for manhwa, one for manga]
        LIB --> REC
        FB[Not interested / Add to library] --> LIB
        REC --> FY[For You top 20 + reasons, manhwa or manga]
        REC --> BG[By Genre top 20 + reasons, by genre and start year]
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

## Legend
- **user.db** — your library (master copy), ratings, all known titles of your series, ID mappings, import history, review list, feedback. Phone only.
- **catalog.db** — the Korean manhwa on AniList (the 5,000 most popular and the 1,000 newest) and, since 2.3, the same number of Japanese manga, with titles, genres, tags, stats, 7/30-day changes and 90-day trends. Rebuilt nightly, read-only on the phone.
- **Recommender** — one per kind, each built from its own kind's series only, so the manhwa lists don't change because manga is in the catalogue. Your whole library shapes both. Manhwa comes first everywhere the two compete (fetch order, MangaUpdates requests, ties, which list opens).
- **history.db** — dated daily stat snapshots, append-only, kept as a GitHub Release asset.
- **Review list** — rows whose links are missing, conflict, or only fuzzy-match with low confidence. You confirm or pick the series; nothing is guessed.

See [plan.md](plan.md) for the schema, refresh schedule, recommender and build phases.
