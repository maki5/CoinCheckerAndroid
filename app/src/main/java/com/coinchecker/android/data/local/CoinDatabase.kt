package com.coinchecker.android.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CoinEntity::class,
        CoinImageEntity::class,
        VisualMatchEdgeEntity::class,
        ImageFeatureEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class CoinDatabase : RoomDatabase() {
    abstract fun coinDao(): CoinDao
    abstract fun visualMatchDao(): VisualMatchDao

    companion object {
        private const val DATABASE_NAME = "coin_checker.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_coins_createdAt ON coins (createdAt)",
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val statements = listOf(
                    "CREATE TABLE `coins_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
                    "INSERT INTO `coins_new` (`id`, `notes`, `createdAt`) SELECT `id`, `notes`, `createdAt` FROM `coins`",
                    "CREATE TABLE `coin_images_backup` (`id` INTEGER PRIMARY KEY NOT NULL, `coinId` INTEGER NOT NULL, `fileName` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
                    "INSERT INTO `coin_images_backup` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`) SELECT `id`, `coinId`, `fileName`, `width`, `height`, `createdAt` FROM `coin_images`",
                    "DROP TABLE `coin_images`",
                    "DROP TABLE `coins`",
                    "ALTER TABLE `coins_new` RENAME TO `coins`",
                    "CREATE TABLE `coin_images` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `coinId` INTEGER NOT NULL, `fileName` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`coinId`) REFERENCES `coins`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                    "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`) SELECT `id`, `coinId`, `fileName`, `width`, `height`, `createdAt` FROM `coin_images_backup`",
                    "DROP TABLE `coin_images_backup`",
                    "CREATE INDEX `index_coins_createdAt` ON `coins` (`createdAt`)",
                    "CREATE INDEX `index_coin_images_coinId` ON `coin_images` (`coinId`)",
                    "DELETE FROM `sqlite_sequence` WHERE `name` IN ('coins', 'coin_images', 'coins_new', 'coin_images_new')",
                    "INSERT INTO `sqlite_sequence` (`name`, `seq`) SELECT 'coins', COALESCE(MAX(`id`), 0) FROM `coins`",
                    "INSERT INTO `sqlite_sequence` (`name`, `seq`) SELECT 'coin_images', COALESCE(MAX(`id`), 0) FROM `coin_images`",
                )
                statements.forEach { statement -> db.execSQL(statement) }
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `coin_images` ADD COLUMN `visualGroupId` INTEGER")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_coin_images_visualGroupId` ON `coin_images` (`visualGroupId`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `visual_match_edges` (" +
                        "`sourceImageId` INTEGER NOT NULL, " +
                        "`targetImageId` INTEGER NOT NULL, " +
                        "`score` REAL NOT NULL, " +
                        "`method` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`sourceImageId`, `targetImageId`), " +
                        "FOREIGN KEY(`sourceImageId`) REFERENCES `coin_images`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`targetImageId`) REFERENCES `coin_images`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_visual_match_edges_targetImageId` ON `visual_match_edges` (`targetImageId`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `image_features` (" +
                        "`imageId` INTEGER NOT NULL, " +
                        "`algorithmVersion` INTEGER NOT NULL, " +
                        "`imageWidth` INTEGER NOT NULL, " +
                        "`imageHeight` INTEGER NOT NULL, " +
                        "`keypointsBlob` BLOB NOT NULL, " +
                        "`descriptorBytes` BLOB NOT NULL, " +
                        "`descriptorRows` INTEGER NOT NULL, " +
                        "`descriptorCols` INTEGER NOT NULL, " +
                        "`perceptualHash` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`imageId`), " +
                        "FOREIGN KEY(`imageId`) REFERENCES `coin_images`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_image_features_algorithmVersion` ON `image_features` (`algorithmVersion`)",
                )
            }
        }

        /** Version 4 already has the notes/photo-only schema. */
        val MIGRATION_4_6 = object : Migration(4, 6) {
            override fun migrate(db: SupportSQLiteDatabase) = Unit
        }

        /**
         * Removes the temporary identity and photo-side columns without losing collection data.
         * Child tables are dropped first so foreign-key cascades cannot delete backed-up rows.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val statements = listOf(
                    "CREATE TABLE `coins_backup` AS SELECT * FROM `coins`",
                    "CREATE TABLE `coin_images_backup` AS SELECT * FROM `coin_images`",
                    "CREATE TABLE `visual_match_edges_backup` AS SELECT * FROM `visual_match_edges`",
                    "CREATE TABLE `image_features_backup` AS SELECT * FROM `image_features`",
                    "CREATE TABLE `sequence_backup` AS SELECT `name`, `seq` FROM `sqlite_sequence` WHERE `name` IN ('coins', 'coin_images')",
                    "DROP TABLE `visual_match_edges`",
                    "DROP TABLE `image_features`",
                    "DROP TABLE `coin_images`",
                    "DROP TABLE `coins`",
                    "CREATE TABLE `coins` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
                    "CREATE TABLE `coin_images` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `coinId` INTEGER NOT NULL, `fileName` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `visualGroupId` INTEGER, FOREIGN KEY(`coinId`) REFERENCES `coins`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                    "CREATE TABLE `visual_match_edges` (`sourceImageId` INTEGER NOT NULL, `targetImageId` INTEGER NOT NULL, `score` REAL NOT NULL, `method` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`sourceImageId`, `targetImageId`), FOREIGN KEY(`sourceImageId`) REFERENCES `coin_images`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`targetImageId`) REFERENCES `coin_images`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                    "CREATE TABLE `image_features` (`imageId` INTEGER NOT NULL, `algorithmVersion` INTEGER NOT NULL, `imageWidth` INTEGER NOT NULL, `imageHeight` INTEGER NOT NULL, `keypointsBlob` BLOB NOT NULL, `descriptorBytes` BLOB NOT NULL, `descriptorRows` INTEGER NOT NULL, `descriptorCols` INTEGER NOT NULL, `perceptualHash` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`imageId`), FOREIGN KEY(`imageId`) REFERENCES `coin_images`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                    "CREATE INDEX `index_coins_createdAt` ON `coins` (`createdAt`)",
                    "CREATE INDEX `index_coin_images_coinId` ON `coin_images` (`coinId`)",
                    "CREATE INDEX `index_coin_images_visualGroupId` ON `coin_images` (`visualGroupId`)",
                    "CREATE INDEX `index_visual_match_edges_targetImageId` ON `visual_match_edges` (`targetImageId`)",
                    "CREATE INDEX `index_image_features_algorithmVersion` ON `image_features` (`algorithmVersion`)",
                    "INSERT INTO `coins` (`id`, `notes`, `createdAt`) SELECT `id`, `notes`, `createdAt` FROM `coins_backup`",
                    "INSERT INTO `coin_images` (`id`, `coinId`, `fileName`, `width`, `height`, `createdAt`, `visualGroupId`) SELECT `id`, `coinId`, `fileName`, `width`, `height`, `createdAt`, `visualGroupId` FROM `coin_images_backup`",
                    "INSERT INTO `visual_match_edges` (`sourceImageId`, `targetImageId`, `score`, `method`, `createdAt`) SELECT `sourceImageId`, `targetImageId`, `score`, `method`, `createdAt` FROM `visual_match_edges_backup`",
                    "INSERT INTO `image_features` (`imageId`, `algorithmVersion`, `imageWidth`, `imageHeight`, `keypointsBlob`, `descriptorBytes`, `descriptorRows`, `descriptorCols`, `perceptualHash`, `updatedAt`) SELECT `imageId`, `algorithmVersion`, `imageWidth`, `imageHeight`, `keypointsBlob`, `descriptorBytes`, `descriptorRows`, `descriptorCols`, `perceptualHash`, `updatedAt` FROM `image_features_backup`",
                    "DELETE FROM `sqlite_sequence` WHERE `name` IN ('coins', 'coin_images')",
                    "INSERT INTO `sqlite_sequence` (`name`, `seq`) SELECT 'coins', MAX((SELECT COALESCE(MAX(`id`), 0) FROM `coins`), COALESCE((SELECT `seq` FROM `sequence_backup` WHERE `name` = 'coins'), 0))",
                    "INSERT INTO `sqlite_sequence` (`name`, `seq`) SELECT 'coin_images', MAX((SELECT COALESCE(MAX(`id`), 0) FROM `coin_images`), COALESCE((SELECT `seq` FROM `sequence_backup` WHERE `name` = 'coin_images'), 0))",
                    "DROP TABLE `coins_backup`",
                    "DROP TABLE `coin_images_backup`",
                    "DROP TABLE `visual_match_edges_backup`",
                    "DROP TABLE `image_features_backup`",
                    "DROP TABLE `sequence_backup`",
                )
                statements.forEach { statement -> db.execSQL(statement) }
            }
        }

        @Volatile
        private var instance: CoinDatabase? = null

        fun getInstance(context: Context): CoinDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                CoinDatabase::class.java,
                DATABASE_NAME,
            ).addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_6,
                MIGRATION_5_6,
            ).build().also { instance = it }
        }
    }
}
