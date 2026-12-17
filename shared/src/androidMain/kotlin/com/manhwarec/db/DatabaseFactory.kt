package com.manhwarec.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import java.io.File

/** Opens the phone's databases. The PC (CLI and nightly job) has its own factory in jvmMain. */
object DatabaseFactory {
    const val USER_DB = "user.db"
    const val CATALOG_DB = "catalog.db"

    /**
     * Your library: the master copy. Never opened with a destructive migration: a future format
     * change must come with a real migration. Uses a single-file journal (no -wal side file) so
     * Android Auto Backup always copies a complete database.
     */
    fun user(context: Context): UserDatabase =
        Room.databaseBuilder<UserDatabase>(context.applicationContext, context.getDatabasePath(USER_DB).absolutePath)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .let(::finish)

    /** The downloaded catalogue. Rebuilt wholesale each night, so an older file format is simply dropped. */
    fun catalog(context: Context, file: File = catalogFile(context)): CatalogDatabase =
        Room.databaseBuilder<CatalogDatabase>(context.applicationContext, file.absolutePath)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .let(::finish)

    /** API responses, in the cache folder: Android may clear it, and it isn't backed up. */
    fun cache(context: Context): CacheDatabase =
        Room.databaseBuilder<CacheDatabase>(context.applicationContext, File(context.cacheDir, "http-cache.db").absolutePath)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .let(::finish)

    fun catalogFile(context: Context): File = context.getDatabasePath(CATALOG_DB)

    private fun <T : RoomDatabase> finish(builder: RoomDatabase.Builder<T>): T =
        builder.setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
}
