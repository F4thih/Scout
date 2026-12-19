package com.pocketcore.assistant.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketcore.assistant.core.CommandActionType
import com.pocketcore.assistant.core.CommandDispatcher
import com.pocketcore.assistant.core.CommandResult
import com.pocketcore.assistant.core.FeatureRegistry
import com.pocketcore.assistant.data.PocketCoreDatabase
import com.pocketcore.assistant.data.entity.CommandLogEntity
import com.pocketcore.assistant.data.entity.NoteEntity
import com.pocketcore.assistant.data.entity.ReminderEntity
import com.pocketcore.assistant.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DefaultInputMode {
    VOICE,
    KEYBOARD
}

data class AssistantUiState(
    val inputText: String = "",
    val isExecuting: Boolean = false,
    val lastResult: CommandResult? = null,
    val isListening: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val defaultInputMode: DefaultInputMode = DefaultInputMode.VOICE,
    val aiStreamingText: String = "",
    val isAiGenerating: Boolean = false
)

class AssistantViewModel(application: Application) : AndroidViewModel(application) {

    private val db = PocketCoreDatabase.getInstance(application)
    private val dispatcher = CommandDispatcher()
    private val prefs = application.getSharedPreferences("scout_settings", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        AssistantUiState(
            themeMode = loadThemeMode(),
            defaultInputMode = loadDefaultInputMode()
        )
    )
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    // Database reactive streams (actively filter and purge expired passed reminders)
    val notes = db.noteDao().getAllNotes().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val reminders = db.reminderDao().getActiveReminders().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val alarmGroups = db.alarmDao().getAllGroups().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val alarmItems = db.alarmDao().getAllAlarms().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    init {
        // Automatically purge any one-time reminders that passed
        viewModelScope.launch {
            db.reminderDao().purgeExpiredReminders(System.currentTimeMillis())
        }
    }

    val recentLogs = db.commandLogDao().getRecentLogs().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private fun loadThemeMode(): ThemeMode {
        val saved = prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
        return try {
            ThemeMode.valueOf(saved)
        } catch (e: Exception) {
            ThemeMode.SYSTEM
        }
    }

    private fun loadDefaultInputMode(): DefaultInputMode {
        val saved = prefs.getString("default_input_mode", DefaultInputMode.VOICE.name) ?: DefaultInputMode.VOICE.name
        return try {
            DefaultInputMode.valueOf(saved)
        } catch (e: Exception) {
            DefaultInputMode.VOICE
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString("theme_mode", mode.name).apply()
        _uiState.value = _uiState.value.copy(themeMode = mode)
    }

    fun setDefaultInputMode(mode: DefaultInputMode) {
        prefs.edit().putString("default_input_mode", mode.name).apply()
        _uiState.value = _uiState.value.copy(defaultInputMode = mode)
    }

    fun onInputChanged(newText: String) {
        _uiState.value = _uiState.value.copy(inputText = newText)
    }

    fun executeCommand(context: Context, command: String = _uiState.value.inputText) {
        if (command.isBlank()) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isExecuting = true,
                aiStreamingText = "",
                isAiGenerating = false
            )
            val result = dispatcher.dispatch(context, command)

            if (!result.success &&
                com.pocketcore.assistant.core.llm.LocalLlmManager.getModelPath(context) != null &&
                com.pocketcore.assistant.core.llm.LocalLlmManager.isAiFallbackEnabled(context)
            ) {
                _uiState.value = _uiState.value.copy(
                    inputText = "",
                    isExecuting = false,
                    lastResult = null,
                    isAiGenerating = true,
                    aiStreamingText = ""
                )
                val prompt = "You are Scout, a helpful offline assistant. Answer concisely.\nUser: $command\nAssistant:"
                com.pocketcore.assistant.core.llm.LocalLlmManager.generateStream(
                    context = context,
                    prompt = prompt,
                    scope = viewModelScope,
                    onPartial = { token ->
                        _uiState.value = _uiState.value.copy(
                            aiStreamingText = _uiState.value.aiStreamingText + token
                        )
                    },
                    onComplete = {
                        _uiState.value = _uiState.value.copy(isAiGenerating = false)
                    },
                    onError = { err ->
                        _uiState.value = _uiState.value.copy(
                            isAiGenerating = false,
                            lastResult = CommandResult(
                                success = false,
                                feedbackMessage = err
                            )
                        )
                    }
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    inputText = "",
                    isExecuting = false,
                    lastResult = result
                )
            }

            // Log command locally
            db.commandLogDao().insertLog(
                CommandLogEntity(
                    rawInput = command,
                    feedbackMessage = result.feedbackMessage,
                    success = result.success
                )
            )
        }
    }

    fun stopAiGeneration() {
        com.pocketcore.assistant.core.llm.LocalLlmManager.stopGeneration()
        _uiState.value = _uiState.value.copy(isAiGenerating = false)
    }

    fun deleteNote(note: NoteEntity) {
        viewModelScope.launch {
            note.imagePath?.let { path ->
                try {
                    java.io.File(path).delete()
                } catch (_: Exception) {}
            }
            db.noteDao().deleteNote(note)
        }
    }

    fun deleteReminder(reminder: ReminderEntity) {
        viewModelScope.launch {
            db.reminderDao().deleteReminder(reminder)
        }
    }

    fun addCustomReminder(
        context: Context,
        task: String,
        triggerMillis: Long,
        repeatInterval: String = "NONE"
    ) {
        if (task.isBlank()) return
        viewModelScope.launch {
            val entity = ReminderEntity.createEncrypted(
                taskDescription = task.trim(),
                triggerTimeMillis = triggerMillis,
                repeatInterval = repeatInterval
            )
            val id = db.reminderDao().insertReminder(entity)
            com.pocketcore.assistant.receiver.AlarmReceiver.scheduleReminderAlarm(
                context = context,
                reminderId = id,
                task = task.trim(),
                triggerMillis = triggerMillis
            )
        }
    }

    fun saveOrUpdateNote(
        existingNote: NoteEntity? = null,
        title: String,
        content: String,
        isLocked: Boolean,
        imagePath: String?
    ) {
        if (content.isBlank() && title.isBlank() && imagePath == null) return
        viewModelScope.launch {
            val encrypted = NoteEntity.createEncrypted(
                content = content.trim(),
                title = title.trim(),
                isLocked = isLocked,
                imagePath = imagePath
            )
            if (existingNote != null) {
                db.noteDao().insertNote(
                    encrypted.copy(id = existingNote.id, timestamp = System.currentTimeMillis())
                )
            } else {
                db.noteDao().insertNote(encrypted)
            }
        }
    }

    fun copyImageToInternalStorage(context: Context, uri: android.net.Uri): String? {
        return try {
            val dir = java.io.File(context.filesDir, "note_images")
            if (!dir.exists()) dir.mkdirs()
            val destFile = java.io.File(dir, "note_img_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            destFile.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun hasNotePin(): Boolean {
        val prefs = getApplication<Application>().getSharedPreferences("scout_prefs", Context.MODE_PRIVATE)
        return !prefs.getString("note_lock_pin", null).isNullOrBlank()
    }

    fun setNotePin(pin: String) {
        val prefs = getApplication<Application>().getSharedPreferences("scout_prefs", Context.MODE_PRIVATE)
        val encrypted = com.pocketcore.assistant.data.security.SecurityHelper.encrypt(pin)
        prefs.edit().putString("note_lock_pin", encrypted).apply()
    }

    fun verifyNotePin(pin: String): Boolean {
        val prefs = getApplication<Application>().getSharedPreferences("scout_prefs", Context.MODE_PRIVATE)
        val stored = prefs.getString("note_lock_pin", null) ?: return false
        return com.pocketcore.assistant.data.security.SecurityHelper.decrypt(stored) == pin
    }

    fun createAlarmGroup(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            db.alarmDao().insertGroup(
                com.pocketcore.assistant.data.entity.AlarmGroupEntity(name = name.trim(), isEnabled = true)
            )
        }
    }

    fun renameAlarmGroup(group: com.pocketcore.assistant.data.entity.AlarmGroupEntity, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            db.alarmDao().updateGroup(group.copy(name = newName.trim()))
        }
    }

    fun toggleAlarmGroup(context: Context, group: com.pocketcore.assistant.data.entity.AlarmGroupEntity, enabled: Boolean) {
        viewModelScope.launch {
            db.alarmDao().updateGroup(group.copy(isEnabled = enabled))
            val alarms = db.alarmDao().getAlarmsForGroup(group.id)
            alarms.forEach { alarm ->
                if (enabled && alarm.isEnabled) {
                    com.pocketcore.assistant.receiver.AlarmReceiver.scheduleGroupAlarm(
                        context, alarm.id, alarm.hour, alarm.minute, alarm.repeatDays, alarm.label
                    )
                } else {
                    com.pocketcore.assistant.receiver.AlarmReceiver.cancelGroupAlarm(context, alarm.id)
                }
            }
        }
    }

    fun deleteAlarmGroup(context: Context, group: com.pocketcore.assistant.data.entity.AlarmGroupEntity) {
        viewModelScope.launch {
            val alarms = db.alarmDao().getAlarmsForGroup(group.id)
            alarms.forEach { alarm ->
                com.pocketcore.assistant.receiver.AlarmReceiver.cancelGroupAlarm(context, alarm.id)
            }
            db.alarmDao().deleteGroup(group)
        }
    }

    fun saveAlarmItem(
        context: Context,
        existing: com.pocketcore.assistant.data.entity.AlarmItemEntity?,
        groupId: Long?,
        groupEnabled: Boolean,
        hour: Int,
        minute: Int,
        label: String,
        repeatDays: String,
        isEnabled: Boolean
    ) {
        viewModelScope.launch {
            val entity = existing?.copy(
                hour = hour,
                minute = minute,
                label = label.trim(),
                repeatDays = repeatDays,
                isEnabled = isEnabled
            ) ?: com.pocketcore.assistant.data.entity.AlarmItemEntity(
                groupId = groupId,
                hour = hour,
                minute = minute,
                label = label.trim(),
                repeatDays = repeatDays,
                isEnabled = isEnabled
            )
            val id = db.alarmDao().insertAlarm(entity)
            val actualId = existing?.id ?: id
            if (groupEnabled && isEnabled) {
                com.pocketcore.assistant.receiver.AlarmReceiver.scheduleGroupAlarm(
                    context, actualId, hour, minute, repeatDays, label.trim()
                )
            } else {
                com.pocketcore.assistant.receiver.AlarmReceiver.cancelGroupAlarm(context, actualId)
            }
        }
    }

    fun toggleAlarmItem(
        context: Context,
        alarm: com.pocketcore.assistant.data.entity.AlarmItemEntity,
        groupEnabled: Boolean,
        enabled: Boolean
    ) {
        viewModelScope.launch {
            db.alarmDao().updateAlarm(alarm.copy(isEnabled = enabled))
            if (groupEnabled && enabled) {
                com.pocketcore.assistant.receiver.AlarmReceiver.scheduleGroupAlarm(
                    context, alarm.id, alarm.hour, alarm.minute, alarm.repeatDays, alarm.label
                )
            } else {
                com.pocketcore.assistant.receiver.AlarmReceiver.cancelGroupAlarm(context, alarm.id)
            }
        }
    }

    fun deleteAlarmItem(context: Context, alarm: com.pocketcore.assistant.data.entity.AlarmItemEntity) {
        viewModelScope.launch {
            com.pocketcore.assistant.receiver.AlarmReceiver.cancelGroupAlarm(context, alarm.id)
            db.alarmDao().deleteAlarm(alarm)
        }
    }
}
