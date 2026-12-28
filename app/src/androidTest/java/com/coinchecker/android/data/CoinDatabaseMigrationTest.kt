package com.coinchecker.android.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.coinchecker.android.data.local.CoinDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoinDatabaseMigrationTest {
    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CoinDatabase::class.java,
    )

    @Test
    fun migrationFromV2PreservesNotesAndImageMetadata() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(DATABASE_NAME)
        val oldDatabase = migrationHelper.createDatabase(DATABASE_NAME, 2)
        oldDatabase.execSQL(
            "INSERT INTO `coins` (`id`, `identityKey`, `denomination`, `currency`, `country`, `variant`, `notes`, `createdAt`) " +
                "VALUES (1, 'old-key', '2', 'EUR', 'Germany', '', 'Remember this', 123)",
        )
        oldDatabase.execSQL(
            "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `side`, `width`, `height`, `createdAt`) " +
                "VALUES (1, 1, 'coin.jpg', 'front', 640, 480, 124)",
        )
        oldDatabase.close()

        val migratedDatabase = migrationHelper.runMigrationsAndValidate(
            DATABASE_NAME,
            3,
            true,
            CoinDatabase.MIGRATION_2_3,
        )
        try {
            assertString(migratedDatabase, "SELECT `notes` FROM `coins` WHERE `id` = 1", "Remember this")
            assertString(migratedDatabase, "SELECT `fileName` FROM `coin_images` WHERE `id` = 1", "coin.jpg")
            assertString(migratedDatabase, "SELECT `coinId` FROM `coin_images` WHERE `id` = 1", "1")

            migratedDatabase.execSQL(
                "INSERT INTO `coins` (`notes`, `createdAt`) VALUES ('New coin', 125)",
            )
            assertString(migratedDatabase, "SELECT `id` FROM `coins` WHERE `notes` = 'New coin'", "2")
            migratedDatabase.execSQL(
                "INSERT INTO `coin_images` (`coinId`, `fileName`, `width`, `height`, `createdAt`) " +
                    "VALUES (2, 'new.jpg', 1, 1, 126)",
            )
            assertString(migratedDatabase, "SELECT `id` FROM `coin_images` WHERE `fileName` = 'new.jpg'", "2")
        } finally {
            migrationHelper.closeWhenFinished(migratedDatabase)
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    @Test
    fun migrationFromV3AddsVisualMatchingSchema() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(DATABASE_NAME)
        val oldDatabase = migrationHelper.createDatabase(DATABASE_NAME, 3)
        oldDatabase.execSQL("INSERT INTO `coins` (`id`, `notes`, `createdAt`) VALUES (1, 'Legacy', 123)")
        oldDatabase.execSQL(
            "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`) " +
                "VALUES (1, 1, 'legacy.jpg', 640, 480, 124)",
        )
        oldDatabase.close()

        val migratedDatabase = migrationHelper.runMigrationsAndValidate(
            DATABASE_NAME,
            4,
            true,
            CoinDatabase.MIGRATION_3_4,
        )
        try {
            migratedDatabase.query("SELECT `visualGroupId` FROM `coin_images` WHERE `id` = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
            }
            migratedDatabase.query(
                "SELECT `name` FROM `sqlite_master` WHERE `type` = 'table' " +
                    "AND `name` IN ('visual_match_edges', 'image_features')",
            ).use { cursor ->
                assertEquals(2, cursor.count)
            }

            migratedDatabase.execSQL("INSERT INTO `coins` (`id`, `notes`, `createdAt`) VALUES (2, 'New', 125)")
            migratedDatabase.execSQL(
                "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`) " +
                    "VALUES (2, 2, 'new.jpg', 640, 480, 126)",
            )
            migratedDatabase.execSQL(
                "INSERT INTO `visual_match_edges` " +
                    "(`sourceImageId`, `targetImageId`, `score`, `method`, `createdAt`) " +
                    "VALUES (1, 2, 0.9, 'ORB_RANSAC', 127)",
            )
            assertString(
                migratedDatabase,
                "SELECT `method` FROM `visual_match_edges` WHERE `sourceImageId` = 1",
                "ORB_RANSAC",
            )
        } finally {
            migrationHelper.closeWhenFinished(migratedDatabase)
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    @Test
    fun migrationFromV4ToCurrentPreservesCollectionData() {
        // The current schema is v8; older fixture rows intentionally use notes.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(DATABASE_NAME)
        val oldDatabase = migrationHelper.createDatabase(DATABASE_NAME, 4)
        oldDatabase.execSQL("INSERT INTO `coins` (`id`, `notes`, `createdAt`) VALUES (1, 'Legacy', 123)")
        oldDatabase.execSQL(
            "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`) " +
                "VALUES (1, 1, 'legacy.jpg', 640, 480, 124)",
        )
        oldDatabase.close()

        val migratedDatabase = migrationHelper.runMigrationsAndValidate(
            DATABASE_NAME,
            8,
            true,
            CoinDatabase.MIGRATION_4_6,
            CoinDatabase.MIGRATION_5_6,
            CoinDatabase.MIGRATION_6_7,
            CoinDatabase.MIGRATION_7_8,
        )
        try {
            assertString(migratedDatabase, "SELECT `title` FROM `coins` WHERE `id` = 1", "Legacy")
            assertString(migratedDatabase, "SELECT `fileName` FROM `coin_images` WHERE `id` = 1", "legacy.jpg")
        } finally {
            migrationHelper.closeWhenFinished(migratedDatabase)
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    @Test
    fun migrationFromV5RemovesLegacyColumnsAndPreservesData() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(DATABASE_NAME)
        val oldDatabase = migrationHelper.createDatabase(DATABASE_NAME, 4)
        oldDatabase.execSQL("ALTER TABLE `coins` ADD COLUMN `identityKey` TEXT")
        oldDatabase.execSQL("ALTER TABLE `coin_images` ADD COLUMN `side` TEXT")
        oldDatabase.execSQL(
            "INSERT INTO `coins` (`id`, `notes`, `createdAt`, `identityKey`) " +
                "VALUES (1, 'Legacy', 123, 'legacy-key')",
        )
        oldDatabase.execSQL(
            "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`, `side`) " +
                "VALUES (1, 1, 'legacy.jpg', 640, 480, 124, 'front')",
        )
        oldDatabase.execSQL("PRAGMA user_version = 5")
        oldDatabase.close()

        val migratedDatabase = migrationHelper.runMigrationsAndValidate(
            DATABASE_NAME,
            8,
            true,
            CoinDatabase.MIGRATION_4_6,
            CoinDatabase.MIGRATION_5_6,
            CoinDatabase.MIGRATION_6_7,
            CoinDatabase.MIGRATION_7_8,
        )
        try {
            assertString(migratedDatabase, "SELECT `title` FROM `coins` WHERE `id` = 1", "Legacy")
            assertString(migratedDatabase, "SELECT `fileName` FROM `coin_images` WHERE `id` = 1", "legacy.jpg")
            migratedDatabase.query("SELECT * FROM `coins`").use { cursor ->
                assertEquals(-1, cursor.getColumnIndex("identityKey"))
            }
            migratedDatabase.query("SELECT * FROM `coin_images`").use { cursor ->
                assertEquals(-1, cursor.getColumnIndex("side"))
            }
        } finally {
            migrationHelper.closeWhenFinished(migratedDatabase)
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    @Test
    fun migrationFromV6RenamesNotesAndRepairsBlankOrDuplicateTitles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(DATABASE_NAME)
        val oldDatabase = migrationHelper.createDatabase(DATABASE_NAME, 6)
        oldDatabase.execSQL("INSERT INTO `coins` (`id`, `notes`, `createdAt`) VALUES (1, 'Legacy', 123)")
        oldDatabase.execSQL("INSERT INTO `coins` (`id`, `notes`, `createdAt`) VALUES (2, 'Legacy', 124)")
        oldDatabase.execSQL("INSERT INTO `coins` (`id`, `notes`, `createdAt`) VALUES (3, ' ', 125)")
        oldDatabase.execSQL("INSERT INTO `coins` (`id`, `notes`, `createdAt`) VALUES (4, 'legacy', 126)")
        oldDatabase.execSQL(
            "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`) " +
                "VALUES (1, 1, 'legacy.jpg', 640, 480, 127)",
        )
        oldDatabase.execSQL(
            "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`) " +
                "VALUES (2, 2, 'second.jpg', 640, 480, 128)",
        )
        oldDatabase.execSQL(
            "INSERT INTO `visual_match_edges` " +
                "(`sourceImageId`, `targetImageId`, `score`, `method`, `createdAt`) " +
                "VALUES (1, 2, 0.9, 'ORB_RANSAC', 129)",
        )
        oldDatabase.execSQL(
            "INSERT INTO `image_features` " +
                "(`imageId`, `algorithmVersion`, `imageWidth`, `imageHeight`, `keypointsBlob`, " +
                "`descriptorBytes`, `descriptorRows`, `descriptorCols`, `perceptualHash`, `updatedAt`) " +
                "VALUES (1, 1, 640, 480, x'0102', x'0304', 1, 2, 123, 130)",
        )
        oldDatabase.execSQL("UPDATE `sqlite_sequence` SET `seq` = 50 WHERE `name` = 'coins'")
        oldDatabase.close()

        val migratedDatabase = migrationHelper.runMigrationsAndValidate(
            DATABASE_NAME,
            7,
            true,
            CoinDatabase.MIGRATION_6_7,
        )
        try {
            assertString(migratedDatabase, "SELECT `title` FROM `coins` WHERE `id` = 1", "Legacy")
            assertString(migratedDatabase, "SELECT `title` FROM `coins` WHERE `id` = 2", "Legacy (2)")
            assertString(migratedDatabase, "SELECT `title` FROM `coins` WHERE `id` = 3", "Coin #3")
            assertString(migratedDatabase, "SELECT `title` FROM `coins` WHERE `id` = 4", "legacy (3)")
            assertString(migratedDatabase, "SELECT `fileName` FROM `coin_images` WHERE `id` = 1", "legacy.jpg")
            assertString(migratedDatabase, "SELECT `fileName` FROM `coin_images` WHERE `id` = 2", "second.jpg")
            assertString(
                migratedDatabase,
                "SELECT `method` FROM `visual_match_edges` WHERE `sourceImageId` = 1",
                "ORB_RANSAC",
            )
            assertString(migratedDatabase, "SELECT `algorithmVersion` FROM `image_features` WHERE `imageId` = 1", "1")
            migratedDatabase.query(
                "SELECT `sql` FROM `sqlite_master` WHERE `type` = 'index' AND `name` = 'index_coins_title'",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.getString(0).contains("UNIQUE", ignoreCase = true))
            }
            migratedDatabase.execSQL("INSERT INTO `coins` (`title`, `createdAt`) VALUES ('After migration', 131)")
            assertString(migratedDatabase, "SELECT `id` FROM `coins` WHERE `title` = 'After migration'", "51")
        } finally {
            migrationHelper.closeWhenFinished(migratedDatabase)
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    @Test
    fun migrationFromV7AllowsBlankAndDuplicateTitles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(DATABASE_NAME)
        val oldDatabase = migrationHelper.createDatabase(DATABASE_NAME, 7)
        oldDatabase.execSQL(
            "INSERT INTO `coins` (`id`, `title`, `createdAt`) VALUES " +
                "(1, 'Coin', 123), (2, 'coin', 124), (3, '', 125)",
        )
        oldDatabase.execSQL(
            "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`) " +
                "VALUES (1, 1, 'first.jpg', 640, 480, 126), (2, 2, 'second.jpg', 640, 480, 127)",
        )
        oldDatabase.execSQL(
            "INSERT INTO `visual_match_edges` " +
                "(`sourceImageId`, `targetImageId`, `score`, `method`, `createdAt`) " +
                "VALUES (1, 2, 0.9, 'ORB_RANSAC', 128)",
        )
        oldDatabase.execSQL(
            "INSERT INTO `image_features` " +
                "(`imageId`, `algorithmVersion`, `imageWidth`, `imageHeight`, `keypointsBlob`, " +
                "`descriptorBytes`, `descriptorRows`, `descriptorCols`, `perceptualHash`, `updatedAt`) " +
                "VALUES (1, 1, 640, 480, x'0102', x'0304', 1, 2, 123, 129)",
        )
        oldDatabase.execSQL("UPDATE `sqlite_sequence` SET `seq` = 50 WHERE `name` = 'coins'")
        oldDatabase.execSQL("UPDATE `sqlite_sequence` SET `seq` = 50 WHERE `name` = 'coin_images'")
        oldDatabase.close()

        val migratedDatabase = migrationHelper.runMigrationsAndValidate(
            DATABASE_NAME,
            8,
            true,
            CoinDatabase.MIGRATION_7_8,
        )
        try {
            assertString(migratedDatabase, "SELECT `title` FROM `coins` WHERE `id` = 1", "Coin")
            assertString(migratedDatabase, "SELECT `title` FROM `coins` WHERE `id` = 2", "coin")
            assertString(migratedDatabase, "SELECT `title` FROM `coins` WHERE `id` = 3", "")
            assertString(migratedDatabase, "SELECT `fileName` FROM `coin_images` WHERE `id` = 1", "first.jpg")
            assertString(migratedDatabase, "SELECT `fileName` FROM `coin_images` WHERE `id` = 2", "second.jpg")
            assertString(
                migratedDatabase,
                "SELECT `method` FROM `visual_match_edges` WHERE `sourceImageId` = 1",
                "ORB_RANSAC",
            )
            assertString(migratedDatabase, "SELECT `algorithmVersion` FROM `image_features` WHERE `imageId` = 1", "1")

            migratedDatabase.execSQL("INSERT INTO `coins` (`title`, `createdAt`) VALUES ('', 130)")
            assertString(migratedDatabase, "SELECT `id` FROM `coins` WHERE `createdAt` = 130", "51")
            migratedDatabase.execSQL("INSERT INTO `coins` (`title`, `createdAt`) VALUES ('COIN', 131)")
            migratedDatabase.query("SELECT `id` FROM `coins`").use { cursor ->
                assertEquals(5, cursor.count)
            }
            migratedDatabase.query(
                "SELECT `sql` FROM `sqlite_master` WHERE `type` = 'index' " +
                    "AND `name` = 'index_coins_title'",
            ).use { cursor ->
                assertEquals(0, cursor.count)
            }
            migratedDatabase.query(
                "SELECT `sql` FROM `sqlite_master` WHERE `type` = 'table' AND `name` = 'coins'",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.getString(0).contains("COLLATE NOCASE", ignoreCase = true))
            }
        } finally {
            migrationHelper.closeWhenFinished(migratedDatabase)
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    private fun assertString(database: SupportSQLiteDatabase, query: String, expected: String) {
        database.query(query).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(expected, cursor.getString(0))
        }
    }

    private companion object {
        const val DATABASE_NAME = "coin-migration-test.db"
    }
}
