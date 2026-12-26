package com.tileprint.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PrinterDao {
    @Query("SELECT * FROM printer_profiles ORDER BY isActive DESC, id ASC")
    fun observeAll(): Flow<List<PrinterProfileEntity>>

    @Query("SELECT * FROM printer_profiles")
    suspend fun getAll(): List<PrinterProfileEntity>

    @Query("SELECT * FROM printer_profiles WHERE isActive = 1 LIMIT 1")
    suspend fun getActive(): PrinterProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: PrinterProfileEntity): Long

    @Query("UPDATE printer_profiles SET isActive = (id = :id)")
    suspend fun setActive(id: Long)

    @Delete
    suspend fun delete(profile: PrinterProfileEntity)
}

@Dao
interface TemplateDao {
    @Query("SELECT * FROM receipt_templates ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<ReceiptTemplateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(template: ReceiptTemplateEntity): Long

    @Delete
    suspend fun delete(template: ReceiptTemplateEntity)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM print_history ORDER BY createdAtMs DESC LIMIT 50")
    fun observeRecent(): Flow<List<PrintHistoryEntity>>

    @Insert
    suspend fun insert(item: PrintHistoryEntity): Long

    @Query("DELETE FROM print_history")
    suspend fun clear()
}
