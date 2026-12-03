package com.aura.music.data.repository

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** Test-only: rebuild the two v11 tables as pre-ISRC tables on SQLite without DROP COLUMN. */
internal fun SQLiteConnection.restorePreIsrcTables() {
    // This connection only constructs historical fixtures. Production migrations keep FK enforcement.
    execSQL("PRAGMA foreign_keys=OFF")
    for ((table, column) in listOf("tracks" to "isrc", "playlist_items" to "source_isrc")) {
        val ddl = prepare("SELECT sql FROM sqlite_master WHERE type='table' AND name='$table'").use {
            check(it.step())
            it.getText(0)
        }
        val indexes = prepare("SELECT name, sql FROM sqlite_master WHERE type='index' AND tbl_name='$table' AND sql IS NOT NULL").use {
            buildList {
                while (it.step()) if (it.getText(0) != "index_tracks_isrc") add(it.getText(1))
            }
        }
        val columns = prepare("PRAGMA table_info(`$table`)").use {
            buildList {
                while (it.step()) if (it.getText(1) != column) add("`${it.getText(1)}`")
            }.joinToString(",")
        }
        val legacyDdl = ddl.replaceFirst("`$table`", "`legacy_fixture_$table`").replace(", `$column` TEXT", "")
        check(legacyDdl != ddl && !legacyDdl.contains("`$column`"))
        execSQL(legacyDdl)
        execSQL("INSERT INTO `legacy_fixture_$table` ($columns) SELECT $columns FROM `$table`")
        execSQL("DROP TABLE `$table`")
        execSQL("ALTER TABLE `legacy_fixture_$table` RENAME TO `$table`")
        indexes.forEach { execSQL(it) }
    }
}
