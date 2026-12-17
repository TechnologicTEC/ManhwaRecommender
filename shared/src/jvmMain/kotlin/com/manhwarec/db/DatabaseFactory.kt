package com.manhwarec.db

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import java.io.File

/** Opens the three databases from files on the PC (the CLI). The Android app gets its own factory. */
object DatabaseFactory {
    fun user(file: File): UserDatabase = open(Room.databaseBuilder<UserDatabase>(file.absolutePath), file)
    fun catalog(file: File): CatalogDatabase = open(Room.databaseBuilder<CatalogDatabase>(file.absolutePath), file)
    fun cache(file: File): CacheDatabase = open(Room.databaseBuilder<CacheDatabase>(file.absolutePath), file)

    private fun <T : RoomDatabase> open(builder: RoomDatabase.Builder<T>, file: File): T {
        file.parentFile?.mkdirs()
        return builder.setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    }
}
