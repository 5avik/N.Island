package pro.tngl.nisland.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.view.*
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.*
import androidx.savedstate.*
import pro.tngl.nisland.R
import pro.tngl.nisland.domain.IslandMode
import pro.tngl.nisland.events.*
import pro.tngl.nisland.settings.IslandSettings
import pro.tngl.nisland.ui.IslandSurface
import kotlin.math.roundToInt

class IslandWindowManager(service: Context) {
    private val display = service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private val context = service.createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val manager = context.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var previous: Geometry? = null
    private val content = mutableStateOf<Pair<IslandFrame, IslandSettings>?>(null)

    fun render(frame: IslandFrame, settings: IslandSettings): Boolean {
        if (frame.state.mode == IslandMode.Hidden) {
            close()
            return true
        }
        val geometry = geometry(frame.state.mode, settings)
        content.value = frame to settings
        return runCatching {
            val existing = view
            if (existing == null) {
                val lifecycleOwner = OverlayOwner()
                owner = lifecycleOwner
                val compose = ComposeView(context).apply {
                    setViewTreeLifecycleOwner(lifecycleOwner)
                    setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    setContent {
                        content.value?.let { (state, preferences) ->
                            IslandSurface(state, preferences, onExpand = {
                                IslandEventManager.expand(if (state.state.mode == IslandMode.Expanded) null else state.primary?.id)
                            }, onCollapse = { IslandEventManager.expand(null) }, onCycle = {
                                IslandEventManager.cycle(preferences, state.primary?.id, it)
                            })
                        }
                    }
                }
                manager.addView(compose, geometry.params(context.getString(R.string.app_name)))
                view = compose
                lifecycleOwner.resume()
            } else if (previous != geometry) manager.updateViewLayout(existing, geometry.params(context.getString(R.string.app_name)))
            previous = geometry
        }.isSuccess
    }

    private data class Geometry(val x: Int, val y: Int, val width: Int, val interactive: Boolean) {
        fun params(appName: String) = WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                if (interactive) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = this@Geometry.x
            this.y = this@Geometry.y
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            // Android permits touches through a single non-touchable overlay below its obscuring limit.
            if (!interactive) alpha = 0.79f
            title = appName
        }
    }

    private fun geometry(mode: IslandMode, settings: IslandSettings): Geometry {
        val metrics = manager.currentWindowMetrics
        val bounds = metrics.bounds
        val insets = metrics.windowInsets
        val status = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        val cutout = insets.displayCutout
        val camera = cutout?.boundingRectTop?.takeUnless(Rect::isEmpty)
        val navigation = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
        val density = context.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).roundToInt()
        val left = navigation.left
        val available = (bounds.width() - left - navigation.right).coerceAtLeast(1)
        val center = if (settings.automatic) camera?.centerX() ?: bounds.width() / 2
            else bounds.width() / 2
        val width = px(when (mode) {
            IslandMode.Idle -> settings.width
            IslandMode.Expanded -> 350
            IslandMode.Split -> maxOf(settings.width, 280)
            else -> maxOf(settings.width, 202)
        }).coerceIn(1, available)
        val x = (center + px(settings.x) - width / 2).coerceIn(left, left + available - width)
        val safeTop = maxOf(status, cutout?.safeInsetTop ?: 0)
        val y = if (mode == IslandMode.Idle && settings.automatic && camera != null &&
            camera.centerX() in (bounds.width() / 3)..(bounds.width() * 2 / 3)) {
            (camera.centerY() - px(settings.height) / 2 + px(settings.y - 10)).coerceAtLeast(0)
        } else safeTop + px(settings.y)
        return Geometry(x, y, width, mode != IslandMode.Idle)
    }

    fun close() {
        view?.let { runCatching { manager.removeViewImmediate(it) } }
        view = null
        owner?.destroy()
        owner = null
        previous = null
        content.value = null
    }

    private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry get() = controller.savedStateRegistry

        init {
            controller.performAttach()
            controller.performRestore(null)
            registry.currentState = Lifecycle.State.CREATED
        }

        fun resume() { registry.currentState = Lifecycle.State.RESUMED }
        fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
    }
}
