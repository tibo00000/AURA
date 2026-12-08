package com.aura.music.data.local

import androidx.room3.Room
import androidx.sqlite.SQLiteDriver
import java.io.File

/**
 * Crée le driver SQLite adapté à l'architecture courante de la JVM Desktop.
 * Sur Windows ARM64 (aarch64 / Snapdragon), BundledSQLiteDriver échoue car Google ne fournit pas
 * de binaire natives/windows_arm64/sqliteJni.dll. On utilise alors JdbcSQLiteDriver (xerial).
 */
internal fun createDesktopSQLiteDriver(): SQLiteDriver {
    return JdbcSQLiteDriver()
}

actual fun createAuraDatabase(context: Any?): AuraDatabase {
    val dbFile = when (context) {
        is File -> context
        is String -> if (context.isNotBlank()) File(context) else File(System.getProperty("user.home"), ".aura/aura.db")
        else -> File(System.getProperty("user.home"), ".aura/aura.db")
    }
    dbFile.parentFile?.let { parent ->
        if (!parent.exists()) {
            parent.mkdirs()
        }
    }
    return Room.databaseBuilder<AuraDatabase>(
        name = dbFile.absolutePath,
        factory = { AuraDatabaseConstructor.initialize() }
    )
    .setDriver(createDesktopSQLiteDriver())
    .addMigrations(
        AuraDatabase.MIGRATION_1_2,
        AuraDatabase.MIGRATION_2_3,
        AuraDatabase.MIGRATION_3_4,
        AuraDatabase.MIGRATION_4_5,
        AuraDatabase.MIGRATION_5_6,
        AuraDatabase.MIGRATION_6_7,
        AuraDatabase.MIGRATION_7_8,
        AuraDatabase.MIGRATION_8_9,
        AuraDatabase.MIGRATION_9_10,
        AuraDatabase.MIGRATION_10_11, AuraDatabase.MIGRATION_11_12, AuraDatabase.MIGRATION_12_13, AuraDatabase.MIGRATION_13_14,
    )
    .build()
}

@Volatile
private var INSTANCE: AuraDatabase? = null

actual fun getAuraDatabase(context: Any?): AuraDatabase {
    if (context is File || (context is String && context.isNotBlank())) {
        return createAuraDatabase(context)
    }
    return INSTANCE ?: synchronized(AuraDatabase::class.java) {
        INSTANCE ?: createAuraDatabase(null).also { INSTANCE = it }
    }
}
