package com.pocketcore.assistant.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "alarm_items",
    foreignKeys = [
        ForeignKey(
            entity = AlarmGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("groupId")]
)
data class AlarmItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val groupId: Long? = null,
    val hour: Int,
    val minute: Int,
    val label: String = "",
    /** Comma-separated DayOfWeek numbers (1=Mon .. 7=Sun), or empty for one-time */
    val repeatDays: String = "",
    val isEnabled: Boolean = true
)
