package com.pocketcore.assistant.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.pocketcore.assistant.data.security.SecurityHelper

/**
 * Stores local encrypted note items.
 * The content is encrypted using AES-256-GCM backed by Android KeyStore.
 */
@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val title: String = "",
    val isLocked: Boolean = false,
    val imagePath: String? = null
) {
    /**
     * Transparently decrypts the note content for UI rendering.
     */
    val displayContent: String
        get() = SecurityHelper.decrypt(content)

    /**
     * Transparently decrypts the note title for UI rendering.
     */
    val displayTitle: String
        get() = if (title.isBlank()) "" else SecurityHelper.decrypt(title)

    companion object {
        /**
         * Creates a new NoteEntity with its title and content encrypted.
         */
        fun createEncrypted(
            content: String,
            title: String = "",
            isLocked: Boolean = false,
            imagePath: String? = null
        ): NoteEntity {
            return NoteEntity(
                content = SecurityHelper.encrypt(content),
                title = if (title.isBlank()) "" else SecurityHelper.encrypt(title),
                isLocked = isLocked,
                imagePath = imagePath
            )
        }
    }
}
