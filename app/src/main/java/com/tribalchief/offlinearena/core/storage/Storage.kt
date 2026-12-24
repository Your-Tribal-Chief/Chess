package com.tribalchief.offlinearena.core.storage

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.tribalchief.offlinearena.core.ui.HistoryStore
import com.tribalchief.offlinearena.core.ui.MatchEntry
import com.tribalchief.offlinearena.core.ui.MatchResult
import com.tribalchief.offlinearena.core.ui.Settings
import com.tribalchief.offlinearena.core.ui.SettingsStore
import com.tribalchief.offlinearena.domain.Difficulty
import com.tribalchief.offlinearena.domain.GameType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.dataStore by preferencesDataStore("settings")

class DataStoreSettings(private val context: Context, private val scope: CoroutineScope) : SettingsStore {
    private val name = stringPreferencesKey("name"); private val avatar = intPreferencesKey("avatar")
    private val sound = booleanPreferencesKey("sound"); private val haptics = booleanPreferencesKey("haptics")
    private val chess = intPreferencesKey("chess_theme"); private val cloth = intPreferencesKey("pool_cloth")
    private fun level(g: GameType) = stringPreferencesKey("level_${g.name}")

    private val state = MutableStateFlow(Settings())
    override val settings: StateFlow<Settings> = state
    private var changed = false
    private val writes = Mutex()

    init {
        scope.launch {
            val p = context.dataStore.data.catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }.first()
            if (changed) return@launch
            val d = Settings()
            state.value = Settings(
                p[name] ?: d.playerName, p[avatar] ?: d.avatar, p[sound] ?: d.sound, p[haptics] ?: d.haptics,
                GameType.entries.mapNotNull { g -> p[level(g)]?.let { v -> Difficulty.entries.firstOrNull { it.name == v } }?.let { g to it } }.toMap(),
                p[chess] ?: d.chessTheme, p[cloth] ?: d.poolCloth,
            )
        }
    }

    override fun update(change: (Settings) -> Settings) {
        changed = true
        state.value = change(state.value)
        scope.launch(Dispatchers.IO) {
            writes.withLock {
                val s = state.value
                context.dataStore.edit { p ->
                    p[name] = s.playerName; p[avatar] = s.avatar; p[sound] = s.sound; p[haptics] = s.haptics; p[chess] = s.chessTheme; p[cloth] = s.poolCloth
                    s.difficulty.forEach { (g, d) -> p[level(g)] = d.name }
                }
            }
        }
    }
}

@Entity(tableName = "matches")
data class MatchRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val game: String, val result: String, val opponent: String, val reason: String, val time: Long)

@Dao
interface MatchDao {
    @Query("SELECT * FROM matches ORDER BY time DESC LIMIT 500") fun all(): Flow<List<MatchRow>>
    @Insert suspend fun insert(row: MatchRow)
    @Query("DELETE FROM matches") suspend fun clear()
}

@Database(entities = [MatchRow::class], version = 1, exportSchema = false)
abstract class ArenaDatabase : RoomDatabase() { abstract fun matches(): MatchDao }

class RoomHistory(context: Context, private val scope: CoroutineScope) : HistoryStore {
    private val dao = Room.databaseBuilder(context, ArenaDatabase::class.java, "arena.db").build().matches()
    override val matches: Flow<List<MatchEntry>> = dao.all().map { rows ->
        rows.mapNotNull { r ->
            val g = GameType.entries.firstOrNull { it.name == r.game } ?: return@mapNotNull null
            val w = MatchResult.entries.firstOrNull { it.name == r.result } ?: return@mapNotNull null
            MatchEntry(g, w, r.opponent, r.reason, r.time)
        }
    }
    override fun add(entry: MatchEntry) { scope.launch { dao.insert(MatchRow(game = entry.game.name, result = entry.result.name, opponent = entry.opponent, reason = entry.reason, time = entry.time)) } }
    override fun clear() { scope.launch { dao.clear() } }
}
