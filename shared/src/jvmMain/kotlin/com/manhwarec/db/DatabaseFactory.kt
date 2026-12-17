package com.manhwarec.db

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import java.io.File

/** Opens the databases from files on the PC (the CLI and the nightly job). The Android app gets its own factory. */
object DatabaseFactory {
    fun user(file: File): UserDatabase = open(Room.databaseBuilder<UserDatabase>(file.absolutePath), file)

    /**
     * The catalogue is rebuilt wholesale, so an older file format is simply dropped and rebuilt
     * (or re-downloaded). Never do this for user.db, which is the master copy of your library.
     */
    fun catalog(file: File): CatalogDatabase =
        open(Room.databaseBuilder<CatalogDatabase>(file.absolutePath).fallbackToDestructiveMigration(dropAllTables = true), file)

    fun cache(file: File): CacheDatabase = open(Room.databaseBuilder<CacheDatabase>(file.absolutePath), file)

    /**
     * Server-only daily history. No destructive fallback: losing it would lose every trend.
     * Close it before copying the file: closing folds the -wal side file back into history.db.
     */
    fun history(file: File): HistoryDatabase = open(Room.databaseBuilder<HistoryDatabase>(file.absolutePath), file)

    private fun <T : RoomDatabase> open(builder: RoomDatabase.Builder<T>, file: File): T {
        file.parentFile?.mkdirs()
        return builder.setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    }
}
