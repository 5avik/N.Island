package pro.tngl.nisland.domain

enum class EventKind(val priority: Int) {
    VPN(10), MEDIA(20), NAVIGATION(30), DOWNLOAD(35), TIMER(40), BLUETOOTH(45),
    VOLUME(48), BATTERY(50), NOTIFICATION(60), SYSTEM(70), CALL(100)
}

enum class IslandMode { Hidden, Idle, Compact, Expanded, Split, Alert }

data class IslandState(val mode: IslandMode, val primary: String? = null, val secondary: String? = null)
data class EventKey(val id: String, val kind: EventKind, val timestamp: Long, val alert: Boolean = false)

object IslandEventPriorityManager {
    fun order(events: Collection<EventKey>) = events.sortedWith(
        compareByDescending<EventKey> { it.kind == EventKind.CALL }
            .thenByDescending { it.alert }
            .thenByDescending { it.kind.priority }
            .thenByDescending { it.timestamp }.thenBy { it.id }
    )
}

object IslandStateMachine {
    fun resolve(
        visible: Boolean,
        events: Collection<EventKey>,
        selected: String? = null,
        expanded: String? = null
    ): IslandState {
        if (!visible) return IslandState(IslandMode.Hidden)
        val ordered = IslandEventPriorityManager.order(events)
        val highest = ordered.firstOrNull() ?: return IslandState(IslandMode.Idle)
        val primary = if (highest.alert || highest.kind == EventKind.CALL) highest
            else ordered.firstOrNull { it.id == selected } ?: highest
        if (expanded == primary.id) return IslandState(IslandMode.Expanded, primary.id)
        if (primary.alert) return IslandState(IslandMode.Alert, primary.id)
        val secondary = ordered.firstOrNull {
            (primary.kind == EventKind.MEDIA && it.kind == EventKind.TIMER) ||
                (primary.kind == EventKind.TIMER && it.kind == EventKind.MEDIA)
        }
        return if (secondary != null) IslandState(IslandMode.Split, primary.id, secondary.id)
            else IslandState(IslandMode.Compact, primary.id)
    }
}
