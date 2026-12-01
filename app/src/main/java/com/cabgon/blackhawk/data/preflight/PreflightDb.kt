package com.cabgon.blackhawk.data.preflight

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PreflightInspection::class,
        PreflightItem::class
    ],
    version = 2,
    exportSchema = true
)
abstract class PreflightDb : RoomDatabase() {
    abstract fun dao(): PreflightDao
}

object PreflightMigrations {
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `preflight_inspection` ADD COLUMN `ownerUid` TEXT NOT NULL DEFAULT ''")
        }
    }
}
