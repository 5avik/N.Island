package pro.tngl.nisland.events

import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import pro.tngl.nisland.domain.EventKind

data class StopwatchState(val elapsed: Long = 0, val startedAt: Long? = null)
data class CountdownState(val total: Long, val remaining: Long, val deadline: Long?)

object TimerEventProvider {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var completion: Job? = null
    private val countdown = MutableStateFlow<CountdownState?>(null)
    val timer = countdown.asStateFlow()
    private val stopwatch = MutableStateFlow(StopwatchState())
    val watch = stopwatch.asStateFlow()

    fun start(seconds: Int) {
        val duration = seconds.coerceIn(1, 86400) * 1000L
        runTimer(duration, duration)
    }

    private fun runTimer(total: Long, remaining: Long) {
        val deadline = SystemClock.elapsedRealtime() + remaining
        update(CountdownState(total, remaining, deadline))
        completion?.cancel()
        completion = scope.launch {
            delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            countdown.value = null
            IslandEventManager.publish(IslandEvent("timer", EventKind.TIMER, "Time is up", alert = true), 6500)
        }
    }

    fun toggle() {
        val current = countdown.value ?: return
        val deadline = current.deadline
        if (deadline == null) runTimer(current.total, current.remaining)
        else {
            completion?.cancel()
            update(current.copy(remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0), deadline = null))
        }
    }

    fun stop() {
        completion?.cancel()
        countdown.value = null
        IslandEventManager.remove("timer")
    }

    private fun update(state: CountdownState) {
        countdown.value = state
        IslandEventManager.publish(IslandEvent("timer", EventKind.TIMER, "Countdown",
            position = state.remaining, duration = state.total, rate = if (state.deadline == null) 0f else -1f,
            actions = listOf(IslandAction(if (state.deadline == null) "Resume" else "Pause", ::toggle),
                IslandAction("Stop", ::stop))))
    }

    fun toggleWatch() {
        val now = SystemClock.elapsedRealtime()
        val previous = stopwatch.value
        val startedAt = previous.startedAt
        stopwatch.value = if (startedAt == null) previous.copy(startedAt = now)
            else StopwatchState(previous.elapsed + now - startedAt)
        publishWatch()
    }

    fun resetWatch() {
        stopwatch.value = StopwatchState()
        IslandEventManager.remove("stopwatch")
    }

    private fun publishWatch() {
        val value = stopwatch.value
        IslandEventManager.publish(IslandEvent("stopwatch", EventKind.TIMER, "Stopwatch",
            position = value.elapsed, rate = if (value.startedAt == null) 0f else 1f,
            sampledAt = value.startedAt ?: SystemClock.elapsedRealtime(),
            actions = listOf(IslandAction(if (value.startedAt == null) "Resume" else "Pause", ::toggleWatch),
                IslandAction("Reset", ::resetWatch))))
    }
}
