package com.unplug.app

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class SessionRecord(
    val startedAt: Long,
    val plannedMs: Long,
    val actualMs: Long,
    val completed: Boolean,
)

enum class BlockReason { STRICT_SESSION, SESSION, SCHEDULE, ALWAYS }

data class BlockInfo(val reason: BlockReason, val until: Long?, val scheduleName: String? = null)

data class AppState(
    val blocked: Set<String> = emptySet(),
    val alwaysBlock: Boolean = false,
    val sessionStart: Long = 0L,
    val sessionEnd: Long = 0L,
    val strict: Boolean = false,
    val history: List<SessionRecord> = emptyList(),
    val attemptsDay: String = "",
    val attempts: Int = 0,
    val blockShorts: Boolean = false,
    val blockReels: Boolean = false,
    val shortFormSessionsOnly: Boolean = false,
    val schedules: List<Schedule> = emptyList(),
    val pauseEnabled: Boolean = false,
    val pauseSeconds: Int = 10,
    val unlockMinutes: Int = 5,
    /** Apps opened after a pause: package -> time the short unlock ends. */
    val unlocks: Map<String, Long> = emptyMap(),
) {
    fun sessionActive(now: Long = System.currentTimeMillis()) = sessionEnd > now
    fun strictLocked(now: Long = System.currentTimeMillis()) = strict && sessionActive(now)
    fun attemptsToday(): Int = if (attemptsDay == LocalDate.now().toString()) attempts else 0

    fun activeSchedule(now: Long = System.currentTimeMillis()): Schedule? =
        if (schedules.isEmpty()) null else schedules.firstOrNull { it.activeAt(now) }

    /** Why [pkg] is blocked right now, or null if it isn't. */
    fun blockFor(pkg: String, now: Long = System.currentTimeMillis()): BlockInfo? {
        if (pkg !in blocked) return null
        if (sessionActive(now) && strict) return BlockInfo(BlockReason.STRICT_SESSION, sessionEnd)
        if ((unlocks[pkg] ?: 0L) > now) return null
        if (sessionActive(now)) return BlockInfo(BlockReason.SESSION, sessionEnd)
        activeSchedule(now)?.let { return BlockInfo(BlockReason.SCHEDULE, it.endAfter(now), it.name) }
        if (alwaysBlock) return BlockInfo(BlockReason.ALWAYS, null)
        return null
    }

    /** Strict sessions never offer the pause; everything else does when it's turned on. */
    fun canPause(info: BlockInfo) = pauseEnabled && info.reason != BlockReason.STRICT_SESSION
}

/** All app state, kept in SharedPreferences and exposed as a StateFlow for the UI. */
object Store {
    private const val K_BLOCKED = "blocked"
    private const val K_ALWAYS = "always_block"
    private const val K_START = "session_start"
    private const val K_END = "session_end"
    private const val K_STRICT = "strict"
    private const val K_HISTORY = "history"
    private const val K_ATT_DAY = "attempts_day"
    private const val K_ATT = "attempts"
    private const val K_SHORTS = "block_shorts"
    private const val K_REELS = "block_reels"
    private const val K_SF_SESSIONS = "short_form_sessions_only"
    private const val K_SCHEDULES = "schedules"
    private const val K_PAUSE = "pause_enabled"
    private const val K_PAUSE_SEC = "pause_seconds"
    private const val K_UNLOCK_MIN = "unlock_minutes"
    private const val K_UNLOCKS = "unlocks"

    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("unplug", Context.MODE_PRIVATE)
        prefs = p
        _state.value = AppState(
            blocked = p.getStringSet(K_BLOCKED, emptySet())?.toSet() ?: emptySet(),
            alwaysBlock = p.getBoolean(K_ALWAYS, false),
            sessionStart = p.getLong(K_START, 0L),
            sessionEnd = p.getLong(K_END, 0L),
            strict = p.getBoolean(K_STRICT, false),
            history = parseHistory(p.getString(K_HISTORY, "[]") ?: "[]"),
            attemptsDay = p.getString(K_ATT_DAY, "") ?: "",
            attempts = p.getInt(K_ATT, 0),
            blockShorts = p.getBoolean(K_SHORTS, false),
            blockReels = p.getBoolean(K_REELS, false),
            shortFormSessionsOnly = p.getBoolean(K_SF_SESSIONS, false),
            schedules = parseSchedules(p.getString(K_SCHEDULES, "[]") ?: "[]"),
            pauseEnabled = p.getBoolean(K_PAUSE, false),
            pauseSeconds = p.getInt(K_PAUSE_SEC, 10),
            unlockMinutes = p.getInt(K_UNLOCK_MIN, 5),
            unlocks = parseUnlocks(p.getString(K_UNLOCKS, "{}") ?: "{}"),
        )
        finalizeIfEnded()
    }

    // ------------------------------------------------------------ queries

    fun shouldBlock(pkg: String): Boolean {
        finalizeIfEnded()
        return _state.value.blockFor(pkg) != null
    }

    fun shouldBlockShortForm(kind: ShortFormKind): Boolean {
        val s = _state.value
        val on = if (kind == ShortFormKind.SHORTS) s.blockShorts else s.blockReels
        return on && (!s.shortFormSessionsOnly || s.sessionActive() || s.activeSchedule() != null)
    }

    // ------------------------------------------------------------ block list & short videos

    @Synchronized
    fun setBlocked(pkg: String, block: Boolean) {
        val s = _state.value
        // During a strict session you can add apps but not remove them.
        if (!block && s.strictLocked()) return
        update(s.copy(blocked = if (block) s.blocked + pkg else s.blocked - pkg))
    }

    @Synchronized
    fun setAlwaysBlock(on: Boolean) {
        val s = _state.value
        if (!on && s.strictLocked()) return
        update(s.copy(alwaysBlock = on))
    }

    @Synchronized
    fun setBlockShortForm(kind: ShortFormKind, on: Boolean) {
        val s = _state.value
        if (!on && s.strictLocked()) return
        update(if (kind == ShortFormKind.SHORTS) s.copy(blockShorts = on) else s.copy(blockReels = on))
    }

    @Synchronized
    fun setShortFormSessionsOnly(on: Boolean) {
        val s = _state.value
        // "Only during sessions" loosens blocking, so strict mode doesn't allow turning it on.
        if (on && s.strictLocked()) return
        update(s.copy(shortFormSessionsOnly = on))
    }

    // ------------------------------------------------------------ schedules

    /** Adds a schedule (id 0) or replaces the one with the same id. */
    @Synchronized
    fun saveSchedule(schedule: Schedule) {
        val s = _state.value
        if (s.strictLocked() && schedule.id != 0L) return
        val saved = if (schedule.id == 0L) schedule.copy(id = System.currentTimeMillis()) else schedule
        val list = if (s.schedules.any { it.id == saved.id }) s.schedules.map { if (it.id == saved.id) saved else it }
        else s.schedules + saved
        update(s.copy(schedules = list))
    }

    @Synchronized
    fun deleteSchedule(id: Long) {
        val s = _state.value
        if (s.strictLocked()) return
        update(s.copy(schedules = s.schedules.filterNot { it.id == id }))
    }

    @Synchronized
    fun setScheduleEnabled(id: Long, on: Boolean) {
        val s = _state.value
        if (!on && s.strictLocked()) return
        update(s.copy(schedules = s.schedules.map { if (it.id == id) it.copy(enabled = on) else it }))
    }

    // ------------------------------------------------------------ pause before opening

    @Synchronized
    fun setPauseEnabled(on: Boolean) = update(_state.value.copy(pauseEnabled = on))

    @Synchronized
    fun setPauseSeconds(sec: Int) = update(_state.value.copy(pauseSeconds = sec))

    @Synchronized
    fun setUnlockMinutes(min: Int) = update(_state.value.copy(unlockMinutes = min))

    /** Lets [pkg] open for a few minutes after the pause. Returns false if that isn't allowed now. */
    @Synchronized
    fun grantUnlock(pkg: String): Boolean {
        val s = _state.value
        val now = System.currentTimeMillis()
        val info = s.blockFor(pkg, now) ?: return true
        if (!s.canPause(info)) return false
        val live = s.unlocks.filterValues { it > now }
        update(s.copy(unlocks = live + (pkg to now + s.unlockMinutes * 60_000L)))
        return true
    }

    // ------------------------------------------------------------ sessions

    /** Starts a session and returns its end time. */
    @Synchronized
    fun startSession(durationMs: Long, strict: Boolean): Long {
        finalizeIfEnded()
        val now = System.currentTimeMillis()
        val end = now + durationMs
        // A new session cancels any apps that were let in after a pause.
        update(_state.value.copy(sessionStart = now, sessionEnd = end, strict = strict, unlocks = emptyMap()))
        return end
    }

    /** Ends the running session early. Returns false when strict mode forbids it. */
    @Synchronized
    fun endSessionEarly(): Boolean {
        val s = _state.value
        if (!s.sessionActive()) {
            finalizeIfEnded()
            return true
        }
        if (s.strict) return false
        record(s, System.currentTimeMillis(), completed = false)
        return true
    }

    /** Records a session whose timer has run out. Returns true if one was finalized. */
    @Synchronized
    fun finalizeIfEnded(): Boolean {
        val s = _state.value
        if (s.sessionEnd == 0L || s.sessionActive()) return false
        record(s, s.sessionEnd, completed = true)
        return true
    }

    @Synchronized
    fun recordAttempt() {
        val s = _state.value
        val today = LocalDate.now().toString()
        update(s.copy(attemptsDay = today, attempts = if (s.attemptsDay == today) s.attempts + 1 else 1))
    }

    private fun record(s: AppState, endedAt: Long, completed: Boolean) {
        val rec = SessionRecord(
            startedAt = s.sessionStart,
            plannedMs = s.sessionEnd - s.sessionStart,
            actualMs = (endedAt - s.sessionStart).coerceAtLeast(0L),
            completed = completed,
        )
        update(
            s.copy(
                sessionStart = 0L,
                sessionEnd = 0L,
                strict = false,
                history = (listOf(rec) + s.history).take(200),
            )
        )
    }

    // ------------------------------------------------------------ persistence

    private fun update(new: AppState) {
        _state.value = new
        prefs?.edit()?.apply {
            putStringSet(K_BLOCKED, new.blocked)
            putBoolean(K_ALWAYS, new.alwaysBlock)
            putLong(K_START, new.sessionStart)
            putLong(K_END, new.sessionEnd)
            putBoolean(K_STRICT, new.strict)
            putString(K_HISTORY, historyToJson(new.history))
            putString(K_ATT_DAY, new.attemptsDay)
            putInt(K_ATT, new.attempts)
            putBoolean(K_SHORTS, new.blockShorts)
            putBoolean(K_REELS, new.blockReels)
            putBoolean(K_SF_SESSIONS, new.shortFormSessionsOnly)
            putString(K_SCHEDULES, schedulesToJson(new.schedules))
            putBoolean(K_PAUSE, new.pauseEnabled)
            putInt(K_PAUSE_SEC, new.pauseSeconds)
            putInt(K_UNLOCK_MIN, new.unlockMinutes)
            putString(K_UNLOCKS, JSONObject(new.unlocks.mapValues { it.value }).toString())
            apply()
        }
    }

    private fun historyToJson(list: List<SessionRecord>): String {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("s", it.startedAt)
                    .put("p", it.plannedMs)
                    .put("a", it.actualMs)
                    .put("c", it.completed)
            )
        }
        return arr.toString()
    }

    private fun parseHistory(json: String): List<SessionRecord> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SessionRecord(o.getLong("s"), o.getLong("p"), o.getLong("a"), o.getBoolean("c"))
        }
    }.getOrDefault(emptyList())

    private fun schedulesToJson(list: List<Schedule>): String {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("i", it.id)
                    .put("n", it.name)
                    .put("d", it.days)
                    .put("s", it.startMin)
                    .put("e", it.endMin)
                    .put("on", it.enabled)
            )
        }
        return arr.toString()
    }

    private fun parseSchedules(json: String): List<Schedule> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Schedule(o.getLong("i"), o.getString("n"), o.getInt("d"), o.getInt("s"), o.getInt("e"), o.getBoolean("on"))
        }
    }.getOrDefault(emptyList())

    private fun parseUnlocks(json: String): Map<String, Long> = runCatching {
        val o = JSONObject(json)
        val now = System.currentTimeMillis()
        o.keys().asSequence().associateWith { o.getLong(it) }.filterValues { it > now }
    }.getOrDefault(emptyMap())
}
