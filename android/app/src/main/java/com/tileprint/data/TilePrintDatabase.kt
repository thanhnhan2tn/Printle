package com.tileprint.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PrinterProfileEntity::class,
        ReceiptTemplateEntity::class,
        PrintHistoryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class TilePrintDatabase : RoomDatabase() {
    abstract fun printerDao(): PrinterDao
    abstract fun templateDao(): TemplateDao
    abstract fun historyDao(): HistoryDao

    companion object {
        @Volatile
        private var INSTANCE: TilePrintDatabase? = null

        fun getInstance(context: Context): TilePrintDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TilePrintDatabase::class.java,
                    "printile.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
