package com.pocketcore.assistant.data.dao

import androidx.room.*
import com.pocketcore.assistant.data.entity.AlarmGroupEntity
import com.pocketcore.assistant.data.entity.AlarmItemEntity
import com.pocketcore.assistant.data.entity.CommandLogEntity
import com.pocketcore.assistant.data.entity.NoteEntity
import com.pocketcore.assistant.data.entity.ReminderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY timestamp DESC")
    fun getAllNotes(): Flow<List<NoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: NoteEntity): Long

    @Delete
    suspend fun deleteNote(note: NoteEntity)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE isCompleted = 0 AND (triggerTimeMillis >= :currentTimeMillis OR repeatInterval != 'NONE') ORDER BY triggerTimeMillis ASC")
    fun getActiveReminders(currentTimeMillis: Long = System.currentTimeMillis()): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders ORDER BY triggerTimeMillis ASC")
    fun getAllReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders ORDER BY triggerTimeMillis ASC")
    suspend fun getAllRemindersList(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE triggerTimeMillis >= :startTime AND triggerTimeMillis <= :endTime ORDER BY triggerTimeMillis ASC")
    suspend fun getRemindersBetween(startTime: Long, endTime: Long): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminder(reminder: ReminderEntity): Long

    @Update
    suspend fun updateReminder(reminder: ReminderEntity)

    @Delete
    suspend fun deleteReminder(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminderById(id: Long)

    @Query("DELETE FROM reminders WHERE isCompleted = 1 OR (repeatInterval = 'NONE' AND triggerTimeMillis < :cutoffTimeMillis)")
    suspend fun purgeExpiredReminders(cutoffTimeMillis: Long)
}


@Dao
interface CommandLogDao {
    @Query("SELECT * FROM command_logs ORDER BY timestamp DESC LIMIT 50")
    fun getRecentLogs(): Flow<List<CommandLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: CommandLogEntity): Long
}

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarm_groups ORDER BY id ASC")
    fun getAllGroups(): Flow<List<AlarmGroupEntity>>

    @Query("SELECT * FROM alarm_items ORDER BY hour ASC, minute ASC")
    fun getAllAlarms(): Flow<List<AlarmItemEntity>>

    @Query("SELECT * FROM alarm_items WHERE groupId = :groupId")
    suspend fun getAlarmsForGroup(groupId: Long): List<AlarmItemEntity>

    @Query("SELECT * FROM alarm_items WHERE id = :id")
    suspend fun getAlarmById(id: Long): AlarmItemEntity?

    @Query("SELECT * FROM alarm_groups WHERE id = :id")
    suspend fun getGroupById(id: Long): AlarmGroupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(group: AlarmGroupEntity): Long

    @Update
    suspend fun updateGroup(group: AlarmGroupEntity)

    @Delete
    suspend fun deleteGroup(group: AlarmGroupEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlarm(alarm: AlarmItemEntity): Long

    @Update
    suspend fun updateAlarm(alarm: AlarmItemEntity)

    @Delete
    suspend fun deleteAlarm(alarm: AlarmItemEntity)
}
