package pro.tngl.nisland.events

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import pro.tngl.nisland.domain.*
import pro.tngl.nisland.settings.IslandSettings

data class IslandAction(val label: String, val run: () -> Unit)
data class IslandEvent(
    val id: String,
    val kind: EventKind,
    val title: String,
    val body: String = "",
    val timestamp: Long = SystemClock.elapsedRealtime(),
    val alert: Boolean = false,
    val packageName: String? = null,
    val bitmap: Bitmap? = null,
    val icon: Drawable? = null,
    val playing: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val sampledAt: Long = SystemClock.elapsedRealtime(),
    val rate: Float = 0f,
    val actions: List<IslandAction> = emptyList()
) {
    val key get() = EventKey(id, kind, timestamp, alert)
    fun positionAt(now: Long): Long = (position + ((now - sampledAt) * rate).toLong())
        .coerceIn(0L, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
}

data class IslandFrame(
    val state: IslandState,
    val primary: IslandEvent?,
    val secondary: IslandEvent?
)

object IslandEventManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val entries = MutableStateFlow<Map<String, IslandEvent>>(emptyMap())
    private val expiry = mutableMapOf<String, Job>()
    private val selection = MutableStateFlow<Pair<String?, String?>>(null to null)

    fun publish(event: IslandEvent, expires: Long? = null) {
        expiry.remove(event.id)?.cancel()
        entries.update { it + (event.id to event) }
        if (expires != null) expiry[event.id] = scope.launch {
            delay(expires)
            remove(event.id)
        }
    }

    fun remove(id: String) {
        expiry.remove(id)?.cancel()
        entries.update { it - id }
        selection.update { (selected, expanded) ->
            selected.takeUnless { it == id } to expanded.takeUnless { it == id }
        }
    }

    fun clearPrefix(prefix: String) = entries.value.keys.filter { it.startsWith(prefix) }.forEach(::remove)

    fun eligible(settings: IslandSettings, events: Collection<IslandEvent> = entries.value.values) =
        events.filter { it.kind !in settings.disabled && it.packageName?.let(settings::accepts) != false }
            .map { if (settings.privateText && it.packageName != null && it.kind != EventKind.MEDIA)
                it.copy(title = eventLabel(it.kind), body = "Content hidden", actions = it.actions.filter { action -> action.label == "Open" })
                else it }

    fun frames(settings: IslandSettings, visible: Boolean): Flow<IslandFrame> =
        combine(entries, selection) { events, (selected, expanded) ->
            val eligible = eligible(settings, events.values).associateBy { it.id }
            val state = IslandStateMachine.resolve(visible, eligible.values.map { it.key }, selected, expanded)
            IslandFrame(state, eligible[state.primary], eligible[state.secondary])
        }

    fun expand(id: String?) { selection.update { it.first to id } }

    fun cycle(settings: IslandSettings, current: String?, direction: Int) {
        val order = IslandEventPriorityManager.order(eligible(settings).map { it.key })
        if (order.isEmpty()) return
        val index = order.indexOfFirst { it.id == current }
        val next = order[Math.floorMod(index + direction, order.size)].id
        selection.update { next to it.second?.let { next } }
    }

    fun eventLabel(kind: EventKind) = kind.name.lowercase().replaceFirstChar(Char::uppercase)
}
