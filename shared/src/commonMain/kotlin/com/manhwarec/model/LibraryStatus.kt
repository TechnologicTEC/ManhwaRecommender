package com.manhwarec.model

/**
 * Stored by name (a text column in user.db and in backups), so the order here is only the order the
 * app lists them in and can change freely.
 */
enum class LibraryStatus(val label: String) {
    READING("Reading"),
    COMPLETED("Completed"),
    ON_HOLD("On-hold"),
    /** Sampled, not hooked yet, might come back. Set only by you: MangaFire has no such folder. */
    TRIED("Tried"),
    DROPPED("Dropped"),
    PLAN_TO_READ("Plan to Read");

    companion object {
        private val mangaFire = mapOf(
            "Reading" to READING,
            "Completed" to COMPLETED,
            "On-Hold" to ON_HOLD,
            "Dropped" to DROPPED,
            "Plan to Read" to PLAN_TO_READ,
        )

        /**
         * Maps MangaFire's exact `folder` strings. Unknown values return null and go to review.
         * Nothing maps to [TRIED]: MangaFire has no such folder, and it's never guessed from chapter counts.
         */
        fun fromMangaFire(folder: String): LibraryStatus? = mangaFire[folder.trim()]
    }
}
