package io.github.nawat_org.ufuq.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [DownloadTaskEntity::class], version = 1, exportSchema = true)
abstract class UfuqDatabase : RoomDatabase() {
    abstract fun downloadTaskDao(): DownloadTaskDao
}
