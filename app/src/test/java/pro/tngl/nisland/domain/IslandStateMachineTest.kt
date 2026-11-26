package pro.tngl.nisland.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class IslandStateMachineTest {
    private val media = EventKey("media", EventKind.MEDIA, 12)
    private val timer = EventKey("timer", EventKind.TIMER, 8)
    private val call = EventKey("call", EventKind.CALL, 1, alert = true)

    @Test fun hiddenTakesPrecedenceOverCall() =
        assertEquals(IslandMode.Hidden, IslandStateMachine.resolve(false, listOf(call)).mode)

    @Test fun idleWhenNoEvents() =
        assertEquals(IslandMode.Idle, IslandStateMachine.resolve(true, emptyList()).mode)

    @Test fun callInterruptsExpandedMediaAndMediaReturns() {
        assertEquals(IslandState(IslandMode.Alert, "call"),
            IslandStateMachine.resolve(true, listOf(media, call), "media", "media"))
        assertEquals(IslandState(IslandMode.Expanded, "media"),
            IslandStateMachine.resolve(true, listOf(media), "media", "media"))
    }

    @Test fun timerAndMediaCanShareIsland() =
        assertEquals(IslandState(IslandMode.Split, "timer", "media"),
            IslandStateMachine.resolve(true, listOf(media, timer)))

    @Test fun completedTimerInterruptsNormalNotification() {
        val completed = timer.copy(alert = true)
        val message = EventKey("message", EventKind.NOTIFICATION, 20)
        assertEquals(IslandState(IslandMode.Alert, "timer"),
            IslandStateMachine.resolve(true, listOf(message, completed)))
    }

    @Test fun resolvingExpiredSelectionFallsBackToCurrentEvent() =
        assertEquals(IslandState(IslandMode.Compact, "media"),
            IslandStateMachine.resolve(true, listOf(media), "expired", "expired"))
}

class IslandEventPriorityManagerTest {
    @Test fun sortsByPriorityThenRecencyThenStableIdentifier() {
        val media = EventKey("music", EventKind.MEDIA, 500)
        val call = EventKey("call", EventKind.CALL, 1)
        val later = EventKey("b", EventKind.NOTIFICATION, 250)
        val sameTime = EventKey("a", EventKind.NOTIFICATION, 250)
        val older = EventKey("older", EventKind.NOTIFICATION, 5)
        assertEquals(listOf(call, sameTime, later, older, media),
            IslandEventPriorityManager.order(listOf(media, later, call, older, sameTime)))
    }
}
