package com.example.data.local.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.BlockProjectDao
import com.example.data.local.dao.UserDao
import com.example.data.local.entity.BlockProject
import com.example.data.local.entity.User
import com.example.data.local.entity.ConsoleLog

@Database(entities = [BlockProject::class, User::class, ConsoleLog::class], version = 9, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun blockProjectDao(): BlockProjectDao
    abstract fun userDao(): UserDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE block_projects ADD COLUMN wallLayoutJson TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE block_projects ADD COLUMN mixCementParts REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE block_projects ADD COLUMN mixSandParts REAL NOT NULL DEFAULT 6.0")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE block_projects ADD COLUMN storeyCount INTEGER NOT NULL DEFAULT 1")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "block_calculator_database"
                )
                .addMigrations(MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                .fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
