package app.yougram.feature.chat.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Локальное прочтение в режиме призрака: на сервер факт прочтения не уходит,
 * но у себя в клиенте чат считается прочитанным (счётчик и бейдж пропадают).
 *
 * [Mark.upTo] — id последнего сообщения, прочитанного локально.
 * [Mark.baseline] — серверный счётчик непрочитанных на тот момент; новые сообщения считаются сверх него.
 */
class GhostReadStore(context: Context) {

    data class Mark(val upTo: Long, val baseline: Int)

    private val prefs = context.getSharedPreferences("ghost_local_read", Context.MODE_PRIVATE)

    private val _marks = MutableStateFlow(load())
    val marks: StateFlow<Map<Long, Mark>> = _marks.asStateFlow()

    private fun load(): Map<Long, Mark> {
        val out = HashMap<Long, Mark>()
        for ((key, value) in prefs.all) {
            val chatId = key.toLongOrNull() ?: continue
            val parts = (value as? String)?.split(':') ?: continue
            val upTo = parts.getOrNull(0)?.toLongOrNull() ?: continue
            val baseline = parts.getOrNull(1)?.toIntOrNull() ?: continue
            out[chatId] = Mark(upTo, baseline)
        }
        return out
    }

    private fun save(chatId: Long, mark: Mark?) {
        prefs.edit().apply {
            if (mark == null) remove(chatId.toString()) else putString(chatId.toString(), "${mark.upTo}:${mark.baseline}")
        }.apply()
    }

    /** Чат прочитан локально до сообщения [upTo]; [serverUnread] — текущий серверный счётчик. */
    fun mark(chatId: Long, upTo: Long, serverUnread: Int) {
        val old = _marks.value[chatId]
        val mark = Mark(upTo = maxOf(upTo, old?.upTo ?: 0L), baseline = serverUnread)
        if (old == mark) return
        _marks.value = _marks.value + (chatId to mark)
        save(chatId, mark)
    }

    /** Сервер прислал новый счётчик непрочитанных: прочитано на другом устройстве или сообщения удалены. */
    fun onServerUnread(chatId: Long, unread: Int) {
        val old = _marks.value[chatId] ?: return
        when {
            unread <= 0 -> {
                _marks.value = _marks.value - chatId
                save(chatId, null)
            }
            unread < old.baseline -> {
                val mark = old.copy(baseline = unread)
                _marks.value = _marks.value + (chatId to mark)
                save(chatId, mark)
            }
        }
    }
}
