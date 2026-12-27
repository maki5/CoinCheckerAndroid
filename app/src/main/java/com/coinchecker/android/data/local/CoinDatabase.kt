package com.coinchecker.android.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CoinEntity::class, CoinImageEntity::class],
    version = 3,
    exportSchema = true,
)
abstract class CoinDatabase : RoomDatabase() {
    abstract fun coinDao(): CoinDao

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

        @Volatile
        private var instance: CoinDatabase? = null

        fun getInstance(context: Context): CoinDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                CoinDatabase::class.java,
                DATABASE_NAME,
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
        }
    }
}
