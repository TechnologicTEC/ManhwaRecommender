package com.manhwarec.model

enum class LibraryStatus(val label: String) {
    READING("Reading"),
    COMPLETED("Completed"),
    ON_HOLD("On-hold"),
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

        /** Maps MangaFire's exact `folder` strings. Unknown values return null and go to review. */
        fun fromMangaFire(folder: String): LibraryStatus? = mangaFire[folder.trim()]
    }
}
