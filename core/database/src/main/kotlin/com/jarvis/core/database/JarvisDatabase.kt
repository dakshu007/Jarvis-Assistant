package com.jarvis.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.jarvis.core.model.AssistantSettings
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Database(
    entities = [
        ConversationEntity::class,
        ChatMessageEntity::class,
        MemoryFactEntity::class,
        ContactAliasEntity::class,
        KnowledgeDocEntity::class,
        KnowledgeChunkEntity::class,
        RoutineEntity::class,
        RoutineRunEntity::class,
        AuditLogEntity::class,
        ApiUsageEntity::class,
        NoteOrTaskEntity::class,
        NotificationDigestEntity::class,
        MeetingNoteEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class JarvisDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun memoryDao(): MemoryDao
    abstract fun routineDao(): RoutineDao
    abstract fun auditAndUsageDao(): AuditAndUsageDao
    abstract fun productivityDao(): ProductivityDao
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "jarvis_settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val settingsKey = stringPreferencesKey("assistant_settings_json")

    val settings: Flow<AssistantSettings> = context.settingsDataStore.data.map { prefs ->
        val raw = prefs[settingsKey]
        if (raw.isNullOrBlank()) {
            AssistantSettings()
        } else {
            runCatching { json.decodeFromString<AssistantSettings>(raw) }.getOrElse { AssistantSettings() }
        }
    }

    suspend fun current(): AssistantSettings = settings.first()

    suspend fun update(transform: (AssistantSettings) -> AssistantSettings) {
        context.settingsDataStore.edit { prefs ->
            val currentVal = prefs[settingsKey]?.let {
                runCatching { json.decodeFromString<AssistantSettings>(it) }.getOrNull()
            } ?: AssistantSettings()
            val updated = transform(currentVal)
            prefs[settingsKey] = json.encodeToString(updated)
        }
    }

    suspend fun exportSettingsJson(): String = json.encodeToString(current())

    suspend fun importSettingsJson(rawJson: String): Boolean {
        val parsed = runCatching { json.decodeFromString<AssistantSettings>(rawJson) }.getOrNull() ?: return false
        context.settingsDataStore.edit { prefs ->
            prefs[settingsKey] = json.encodeToString(parsed)
        }
        return true
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideJarvisDatabase(@ApplicationContext context: Context): JarvisDatabase {
        return Room.databaseBuilder(
            context,
            JarvisDatabase::class.java,
            "jarvis_assistant.db"
        ).fallbackToDestructiveMigration(false).build()
    }

    @Provides fun provideConversationDao(db: JarvisDatabase): ConversationDao = db.conversationDao()
    @Provides fun provideMemoryDao(db: JarvisDatabase): MemoryDao = db.memoryDao()
    @Provides fun provideRoutineDao(db: JarvisDatabase): RoutineDao = db.routineDao()
    @Provides fun provideAuditAndUsageDao(db: JarvisDatabase): AuditAndUsageDao = db.auditAndUsageDao()
    @Provides fun provideProductivityDao(db: JarvisDatabase): ProductivityDao = db.productivityDao()
}
