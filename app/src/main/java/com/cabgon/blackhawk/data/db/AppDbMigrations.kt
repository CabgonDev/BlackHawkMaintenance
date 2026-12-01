package com.cabgon.blackhawk.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Explicit migration graph for every exported AppDatabase schema. */
object AppDbMigrations {

    /** Schema 2 was never published/exported; 1→3 is the supported bridge. */
    val MIGRATION_1_3 = migration(1, 3) { db ->
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `en_ruta_status` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `matAeronave` TEXT NOT NULL,
                `lastEditDate` TEXT NOT NULL,
                `lastEditTimestamp` INTEGER NOT NULL,
                `lastEditorUserId` TEXT,
                `categoria` TEXT NOT NULL,
                `ubicacion` TEXT NOT NULL,
                `tipoOps` TEXT NOT NULL,
                `horasVuelo` REAL NOT NULL,
                `horasTotales` REAL NOT NULL,
                `horasDisponibles` REAL NOT NULL,
                `proxInspeccion` INTEGER NOT NULL,
                `motor1Lcf1` INTEGER NOT NULL,
                `motor1Lcf2` INTEGER NOT NULL,
                `motor1Index` INTEGER NOT NULL,
                `motor1Horas` INTEGER NOT NULL,
                `motor2Lcf1` INTEGER NOT NULL,
                `motor2Lcf2` INTEGER NOT NULL,
                `motor2Index` INTEGER NOT NULL,
                `motor2Horas` INTEGER NOT NULL,
                `apuHoras` INTEGER NOT NULL,
                `apuEventos` INTEGER NOT NULL,
                `reportes` TEXT NOT NULL,
                `isDirty` INTEGER NOT NULL,
                `lastSyncTimestamp` INTEGER
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `en_ruta_recarga` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `enRutaId` INTEGER NOT NULL,
                `folio` INTEGER NOT NULL,
                `recargaLitros` INTEGER NOT NULL,
                `ubicacion` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `isDirty` INTEGER NOT NULL,
                FOREIGN KEY(`enRutaId`) REFERENCES `en_ruta_status`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_en_ruta_recarga_enRutaId` ON `en_ruta_recarga` (`enRutaId`)")
    }

    val MIGRATION_3_4 = migration(3, 4) { db ->
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `chat_sessions` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL,
                `packageId` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `chat_messages` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `sessionId` INTEGER NOT NULL,
                `role` TEXT NOT NULL,
                `content` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `chat_sources` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `messageId` INTEGER NOT NULL,
                `manual` TEXT NOT NULL,
                `page` INTEGER NOT NULL,
                `snippet` TEXT NOT NULL
            )"""
        )
    }

    val MIGRATION_4_5 = migration(4, 5) { db ->
        db.execSQL(
            """CREATE TABLE `en_ruta_recarga_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `enRutaId` INTEGER NOT NULL,
                `folio` TEXT NOT NULL,
                `recargaLitros` INTEGER NOT NULL,
                `ubicacion` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `isDirty` INTEGER NOT NULL,
                FOREIGN KEY(`enRutaId`) REFERENCES `en_ruta_status`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL(
            """INSERT INTO `en_ruta_recarga_new`
                (`id`, `enRutaId`, `folio`, `recargaLitros`, `ubicacion`, `createdAt`, `isDirty`)
                SELECT `id`, `enRutaId`, CAST(`folio` AS TEXT), `recargaLitros`, `ubicacion`, `createdAt`, `isDirty`
                FROM `en_ruta_recarga`"""
        )
        db.execSQL("DROP TABLE `en_ruta_recarga`")
        db.execSQL("ALTER TABLE `en_ruta_recarga_new` RENAME TO `en_ruta_recarga`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_en_ruta_recarga_enRutaId` ON `en_ruta_recarga` (`enRutaId`)")
    }

    val MIGRATION_5_6 = migration(5, 6) { db ->
        createInspectionTables(db, "120")
        createInspectionTables(db, "480")
    }

    val MIGRATION_6_7 = migration(6, 7) { db ->
        listOf("40", "120", "480").forEach { kind ->
            db.execSQL("ALTER TABLE `inspection_${kind}h` ADD COLUMN `state` TEXT NOT NULL DEFAULT 'draft'")
            db.execSQL("ALTER TABLE `inspection_${kind}h` ADD COLUMN `lastSavedAt` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `inspection_${kind}h` ADD COLUMN `closedAt` INTEGER")
            db.execSQL("ALTER TABLE `inspection_${kind}h` ADD COLUMN `closedByUid` TEXT")
            db.execSQL("ALTER TABLE `inspection_${kind}h` ADD COLUMN `closedByFirstLastName` TEXT")
            db.execSQL("ALTER TABLE `inspection_${kind}h_item` ADD COLUMN `progressIncluded` INTEGER NOT NULL DEFAULT 1")
        }
    }

    val MIGRATION_7_8 = migration(7, 8) { db ->
        listOf("40", "120", "480").forEach { kind ->
            rebuildInspectionHeaderAt8(db, kind)
            rebuildInspectionItemsAt8(db, kind)
        }
    }

    val MIGRATION_8_9 = migration(8, 9) { _ ->
        // Version 9 kept the exact schema of version 8.
    }

    val MIGRATION_9_10 = migration(9, 10) { db ->
        // Chat was intentionally removed in v5.5; no user inspection data is affected.
        db.execSQL("DROP TABLE IF EXISTS `chat_sources`")
        db.execSQL("DROP TABLE IF EXISTS `chat_messages`")
        db.execSQL("DROP TABLE IF EXISTS `chat_sessions`")
    }

    val MIGRATION_10_11 = migration(10, 11) { db ->
        db.execSQL("ALTER TABLE `en_ruta_status` ADD COLUMN `lastEditorGrade` TEXT")
        db.execSQL("ALTER TABLE `en_ruta_status` ADD COLUMN `lastEditorName` TEXT")
    }

    val MIGRATION_11_12 = migration(11, 12) { db ->
        db.execSQL("ALTER TABLE `preflight_inspection` ADD COLUMN `ownerUid` TEXT NOT NULL DEFAULT ''")
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12
    )

    private fun migration(start: Int, end: Int, block: (SupportSQLiteDatabase) -> Unit) =
        object : Migration(start, end) {
            override fun migrate(db: SupportSQLiteDatabase) = block(db)
        }

    private fun createInspectionTables(db: SupportSQLiteDatabase, kind: String) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `inspection_${kind}h` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `fechaEpochMillis` INTEGER NOT NULL,
                `matAeronave` TEXT NOT NULL,
                `hsTotales` REAL NOT NULL,
                `supervisorGrade` TEXT NOT NULL,
                `supervisorSpecialty` TEXT NOT NULL,
                `supervisorFullName` TEXT NOT NULL,
                `supervisorMatricula` TEXT NOT NULL,
                `completed` INTEGER NOT NULL,
                `syncId` TEXT,
                `lastModified` INTEGER NOT NULL,
                `dirty` INTEGER NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `inspection_${kind}h_item` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `inspectionId` INTEGER NOT NULL,
                `code` TEXT NOT NULL,
                `shortText` TEXT NOT NULL,
                `longText` TEXT NOT NULL,
                `orderIndex` INTEGER NOT NULL,
                `checked` INTEGER NOT NULL,
                `checkedByUid` TEXT,
                `checkedByFirstLastName` TEXT,
                `checkedAt` INTEGER,
                `lastModified` INTEGER NOT NULL,
                `dirty` INTEGER NOT NULL
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_inspection_${kind}h_item_inspectionId` ON `inspection_${kind}h_item` (`inspectionId`)")
    }

    private fun rebuildInspectionHeaderAt8(db: SupportSQLiteDatabase, kind: String) {
        db.execSQL(
            """CREATE TABLE `inspection_${kind}h_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `fechaEpochMillis` INTEGER NOT NULL,
                `matAeronave` TEXT NOT NULL,
                `hsTotales` REAL NOT NULL,
                `supervisorGrade` TEXT NOT NULL,
                `supervisorSpecialty` TEXT NOT NULL,
                `supervisorFullName` TEXT NOT NULL,
                `supervisorMatricula` TEXT NOT NULL,
                `completed` INTEGER NOT NULL,
                `state` TEXT NOT NULL,
                `lastSavedAt` INTEGER,
                `lastSavedByUid` TEXT,
                `lastSavedByFirstLastName` TEXT,
                `closedAt` INTEGER,
                `closedByUid` TEXT,
                `closedByFirstLastName` TEXT,
                `syncId` TEXT,
                `lastModified` INTEGER NOT NULL,
                `dirty` INTEGER NOT NULL
            )"""
        )
        db.execSQL(
            """INSERT INTO `inspection_${kind}h_new`
                (`id`, `fechaEpochMillis`, `matAeronave`, `hsTotales`, `supervisorGrade`, `supervisorSpecialty`,
                 `supervisorFullName`, `supervisorMatricula`, `completed`, `state`, `lastSavedAt`, `closedAt`,
                 `closedByUid`, `closedByFirstLastName`, `syncId`, `lastModified`, `dirty`)
                SELECT `id`, `fechaEpochMillis`, `matAeronave`, `hsTotales`, `supervisorGrade`, `supervisorSpecialty`,
                 `supervisorFullName`, `supervisorMatricula`, `completed`, `state`, `lastSavedAt`, `closedAt`,
                 `closedByUid`, `closedByFirstLastName`, `syncId`, `lastModified`, `dirty`
                FROM `inspection_${kind}h`"""
        )
        db.execSQL("DROP TABLE `inspection_${kind}h`")
        db.execSQL("ALTER TABLE `inspection_${kind}h_new` RENAME TO `inspection_${kind}h`")
    }

    private fun rebuildInspectionItemsAt8(db: SupportSQLiteDatabase, kind: String) {
        db.execSQL(
            """CREATE TABLE `inspection_${kind}h_item_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `inspectionId` INTEGER NOT NULL,
                `code` TEXT NOT NULL,
                `shortText` TEXT NOT NULL,
                `longText` TEXT NOT NULL,
                `orderIndex` INTEGER NOT NULL,
                `checked` INTEGER NOT NULL,
                `checkedByUid` TEXT,
                `checkedByFirstLastName` TEXT,
                `checkedAt` INTEGER,
                `lastModified` INTEGER NOT NULL,
                `dirty` INTEGER NOT NULL
            )"""
        )
        db.execSQL(
            """INSERT INTO `inspection_${kind}h_item_new`
                (`id`, `inspectionId`, `code`, `shortText`, `longText`, `orderIndex`, `checked`,
                 `checkedByUid`, `checkedByFirstLastName`, `checkedAt`, `lastModified`, `dirty`)
                SELECT `id`, `inspectionId`, `code`, `shortText`, `longText`, `orderIndex`, `checked`,
                 `checkedByUid`, `checkedByFirstLastName`, `checkedAt`, `lastModified`, `dirty`
                FROM `inspection_${kind}h_item`"""
        )
        db.execSQL("DROP TABLE `inspection_${kind}h_item`")
        db.execSQL("ALTER TABLE `inspection_${kind}h_item_new` RENAME TO `inspection_${kind}h_item`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_inspection_${kind}h_item_inspectionId` ON `inspection_${kind}h_item` (`inspectionId`)")
    }
}
