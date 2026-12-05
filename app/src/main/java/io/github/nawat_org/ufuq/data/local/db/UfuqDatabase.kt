package io.github.nawat_org.ufuq.data.local.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/** Version 2 adds `toVault` (Phase 4.5). */
@Database(
    entities = [DownloadTaskEntity::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class UfuqDatabase : RoomDatabase() {
    abstract fun downloadTaskDao(): DownloadTaskDao
}
