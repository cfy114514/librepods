/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.presentation.overlays

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log.e
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.AnticipateOvershootInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.animation.doOnEnd
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.AirPodsNotifications
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.databinding.IslandWindowBinding
import me.kavishdevar.librepods.services.ServiceManager
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs

enum class IslandType {
    CONNECTED,
    TAKING_OVER,
    MOVED_TO_REMOTE,
    MOVED_TO_OTHER_DEVICE,
}

class IslandWindow(private val context: Context) {
    private val windowManager: WindowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val views = IslandWindowBinding.inflate(LayoutInflater.from(context))
    private var isClosing = false
    private var params: WindowManager.LayoutParams? = null

    private var initialY = 0f
    private var initialTouchY = 0f
    private var lastTouchY = 0f
    private var velocityTracker: VelocityTracker? = null
    private var isBeingDragged = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { close() }
    private var initialHeight = 0
    private var screenHeight = 0
    private var isDraggingDown = false
    private var dragDistance = 0f

    private val containerView = FrameLayout(context)

    private lateinit var springAnimation: SpringAnimation
    private val flingAnimator = ValueAnimator()

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AirPodsNotifications.BATTERY_DATA) {
                val batteries = intent.overlayBatteries()
                if (!batteries.isNullOrEmpty()) updateBatteryDisplay(batteries)
            } else if (intent?.action == AirPodsNotifications.DISCONNECT_RECEIVERS) {
                updateOverlay { context?.unregisterReceiver(this) }
            }
        }
    }

    val isVisible: Boolean
        get() = containerView.parent != null && containerView.isVisible

    @SuppressLint("SetTextI18n")
    private fun updateBatteryDisplay(batteries: List<Battery>, fallback: Int = 0) {
        fun level(component: Int) = batteries.firstOrNull { it.component == component }?.level?.takeIf { it > 0 }
        val level = listOfNotNull(level(BatteryComponent.LEFT), level(BatteryComponent.RIGHT)).minOrNull()
            ?: fallback.takeIf { it > 0 }
        views.islandBatteryText.text = level?.let { "$it%" } ?: "?"
        views.islandBatteryProgress.progress = level ?: 0
        views.islandBatteryProgress.isIndeterminate = false
    }

    @SuppressLint("SetTextI18s", "ClickableViewAccessibility", "UnspecifiedRegisterReceiverFlag",
        "SetTextI18n"
    )
    fun show(name: String, batteryPercentage: Int, context: Context, type: IslandType = IslandType.CONNECTED, reversed: Boolean = false, otherDeviceName: String? = null, artworkRes: Int? = null) {
        if (ServiceManager.getService()?.islandOpen == true) return
        else ServiceManager.getService()?.islandOpen = true

        val displayMetrics = Resources.getSystem().displayMetrics
        val width = (displayMetrics.widthPixels * 0.95).toInt()
        screenHeight = displayMetrics.heightPixels

        updateBatteryDisplay(ServiceManager.getService()?.getBattery().orEmpty(), batteryPercentage)
        views.islandDeviceName.text = name

        val offerUndo = type == IslandType.MOVED_TO_OTHER_DEVICE && !reversed
        views.islandActionButton.isVisible = offerUndo
        if (offerUndo) {
            views.islandActionButton.setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceManager.getService()?.takeOver("reverse")
                close()
            }
        }
        views.islandBatteryText.isVisible = !offerUndo
        views.islandBatteryProgress.isVisible = !offerUndo
        views.islandBatteryBg.isVisible = !offerUndo

        val filter = IntentFilter(AirPodsNotifications.BATTERY_DATA)
        filter.addAction(AirPodsNotifications.DISCONNECT_RECEIVERS)
        context.registerOverlayReceiver(batteryReceiver, filter)
        ServiceManager.getService()?.sendBatteryBroadcast()

        containerView.removeAllViews()
        val containerParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )

        containerView.addView(views.root, containerParams)

        params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }

        views.root.visibility = View.VISIBLE
        containerView.visibility = View.VISIBLE

        containerView.setOnTouchListener { _, event -> handleTouch(event) }

        views.islandConnectedText.text = when (type) {
            IslandType.CONNECTED -> context.getString(R.string.island_connected_text)
            IslandType.TAKING_OVER -> context.getString(R.string.island_taking_over_text)
            IslandType.MOVED_TO_REMOTE -> context.getString(R.string.island_moved_to_remote_text)
            IslandType.MOVED_TO_OTHER_DEVICE -> {
                if (otherDeviceName.isNullOrEmpty()) {
                    e("IslandWindow", "Other device name is null or empty for MOVED_TO_OTHER_DEVICE type")
                }
                if (reversed) context.getString(R.string.island_moved_to_other_device_reversed_text)
                else context.getString(R.string.island_moved_to_other_device_text, otherDeviceName)
            }
        }

        showOverlayArtwork(views.islandVideoView, views.islandArtwork, artworkRes) {
            setVideoURI("android.resource://me.kavishdevar.librepods/${R.raw.island}".toUri())
            setOnPreparedListener { player ->
                player.isLooping = true
                start()
            }
        }

        updateOverlay { windowManager.addView(containerView, params) }

        views.root.post { initialHeight = views.root.height }

        springAnimation = SpringAnimation(containerView, DynamicAnimation.TRANSLATION_Y, 0f).apply {
            spring = spring(SpringForce.STIFFNESS_MEDIUM)
        }

        animateWindow(0.5f, 0.5f, -200f, 1f, 0f)
        resetAutoCloseTimer()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun handleTouch(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                mainHandler.removeCallbacks(autoClose)
                flingAnimator.cancel()
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                initialY = containerView.translationY
                initialTouchY = event.rawY
                lastTouchY = event.rawY
                initialHeight = views.root.height
                isBeingDragged = false
                isDraggingDown = false
                dragDistance = 0f
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val delta = event.rawY - initialTouchY
                val step = event.rawY - lastTouchY
                isDraggingDown = step > 0
                dragDistance += abs(step)
                isBeingDragged = isBeingDragged || abs(delta) > 5
                if (isBeingDragged) {
                    mainHandler.removeCallbacks(autoClose)
                    val damping = if (delta > 0) 0.6f else 0.9f
                    containerView.translationY = initialY + delta * damping
                    if (isDraggingDown && delta > 0) applyCustomStretchEffect((delta * 0.5f).coerceAtMost(200f))
                }
                lastTouchY = event.rawY
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val velocity = velocityTracker?.run {
                    addMovement(event)
                    computeCurrentVelocity(1000)
                    yVelocity
                } ?: 0f
                if (isBeingDragged) {
                    when {
                        velocity < -1200 || (containerView.translationY < -80 && !isDraggingDown) ->
                            animateDismissWithInertia(velocity)
                        velocity > 1200 || (isDraggingDown && dragDistance > 80) ->
                            animateExpandWithStretch(velocity)
                        else -> springBackWithInertia(velocity)
                    }
                } else if (dragDistance < 10) {
                    resetAutoCloseTimer()
                }
                velocityTracker?.recycle()
                velocityTracker = null
                isBeingDragged = false
            }
            else -> return false
        }
        return true
    }

    private fun animateWindow(
        fromScaleX: Float, fromScaleY: Float, fromY: Float, toScale: Float, toY: Float,
        onEnd: (() -> Unit)? = null
    ) {
        ObjectAnimator.ofPropertyValuesHolder(
            containerView,
            PropertyValuesHolder.ofFloat(View.SCALE_X, fromScaleX, toScale),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, fromScaleY, toScale),
            PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, fromY, toY)
        ).apply {
            duration = 700
            interpolator = AnticipateOvershootInterpolator()
            if (onEnd != null) doOnEnd { onEnd() }
            start()
        }
    }

    private fun resizeWindow(height: Int, resizeContainer: Boolean = false) {
        val layout = params ?: return
        layout.height = height
        if (resizeContainer) containerView.updateLayoutParams { this.height = height }
        updateOverlay { windowManager.updateViewLayout(containerView, layout) }
    }

    private fun setTextMargin(margin: Int) {
        views.islandDeviceName.updateLayoutParams<LinearLayout.LayoutParams> { topMargin = margin }
    }

    private fun applyCustomStretchEffect(stretchAmount: Float) = updateOverlay {
        val stretch = 1f + (stretchAmount / 300f).coerceAtMost(4f)
        views.root.minimumHeight = (initialHeight * stretch).toInt()
        setTextMargin((stretchAmount * 0.8f).toInt())
        (views.root.background as? GradientDrawable)?.cornerRadius = 56f
        resizeWindow(screenHeight, resizeContainer = true)
    }

    private fun resetAutoCloseTimer() {
        mainHandler.removeCallbacks(autoClose)
        mainHandler.postDelayed(autoClose, 4500)
    }

    private fun cancelMotion() {
        springAnimation.cancel()
        flingAnimator.cancel()
    }

    private fun spring(stiffness: Float) = SpringForce(0f)
        .setDampingRatio(SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY)
        .setStiffness(stiffness)

    private fun springBackWithInertia(velocity: Float) {
        cancelMotion()

        springAnimation.setStartVelocity(velocity)

        val baseStiffness = SpringForce.STIFFNESS_MEDIUM
        val dynamicStiffness = baseStiffness * (1f + (abs(velocity) / 3000f))
        springAnimation.spring = spring(dynamicStiffness)

        resetStretchEffects()

        resizeWindow(WindowManager.LayoutParams.WRAP_CONTENT)
        springAnimation.start()
    }

    private fun resetStretchEffects() = updateOverlay {
        fun restore(start: Int, end: Int, update: (Int) -> Unit) {
            ValueAnimator.ofInt(start, end).apply {
                duration = 300
                interpolator = OvershootInterpolator(1.5f)
                addUpdateListener { update(it.animatedValue as Int) }
                start()
            }
        }
        val margin = (views.islandDeviceName.layoutParams as LinearLayout.LayoutParams).topMargin
        restore(views.root.minimumHeight, initialHeight) { views.root.minimumHeight = it }
        restore(margin, 0, ::setTextMargin)
    }

    private fun animateDismissWithInertia(velocity: Float) {
        cancelMotion()

        val baseDistance = -screenHeight
        val velocityFactor = (abs(velocity) / 2000f).coerceIn(0.5f, 2.0f)
        val targetDistance = baseDistance * velocityFactor

        val baseDuration = 400L
        val velocityDurationFactor = (1500f / (abs(velocity) + 1500f))
        val duration = (baseDuration * velocityDurationFactor).toLong().coerceIn(200L, 500L)

        flingAnimator.setFloatValues(containerView.translationY, targetDistance)
        flingAnimator.duration = duration
        flingAnimator.addUpdateListener { animation ->
            containerView.translationY = animation.animatedValue as Float

            val progress = animation.animatedFraction
            containerView.scaleX = 1f - (progress * 0.5f)
            containerView.scaleY = 1f - (progress * 0.5f)

            containerView.alpha = 1f - progress
        }
        flingAnimator.doOnEnd { forceClose() }

        flingAnimator.interpolator = DecelerateInterpolator(1.2f)
        flingAnimator.start()
    }

    private fun animateExpandWithStretch(velocity: Float) {
        cancelMotion()

        val baseDuration = 600L
        val velocityFactor = (1800f / (abs(velocity) + 1800f)).coerceIn(0.5f, 1.5f)
        val expandDuration = (baseDuration * velocityFactor).toLong().coerceIn(300L, 700L)

        resizeWindow(screenHeight)

        fun animate(from: Float, to: Float, durationMs: Long, easing: TimeInterpolator, update: (Float) -> Unit) =
            ValueAnimator.ofFloat(from, to).apply {
                duration = durationMs
                interpolator = easing
                addUpdateListener { update(it.animatedValue as Float) }
            }

        val containerAnimator = animate(containerView.translationY, screenHeight * 0.6f, expandDuration, DecelerateInterpolator(0.8f)) {
            containerView.translationY = it
        }
        val stretchAnimator = animate(0f, 1f, expandDuration, OvershootInterpolator(0.5f), ::animateCustomStretch)
        val normalizeAnimator = animate(1f, 0f, 300, AccelerateInterpolator(1.2f)) { progress ->
            containerView.alpha = progress
            if (progress < 0.7f) {
                views.islandVideoView.visibility = View.GONE
                views.islandArtwork.visibility = View.GONE
            }
        }
        normalizeAnimator.startDelay = expandDuration - 150
        normalizeAnimator.doOnEnd {
            ServiceManager.getService()?.startMainActivity()
            forceClose()
        }

        containerAnimator.start()
        stretchAnimator.start()
        normalizeAnimator.start()
    }

    private fun animateCustomStretch(progress: Float) = updateOverlay {
        val targetHeight = (screenHeight * 0.7f).toInt()
        views.root.minimumHeight = (initialHeight + (targetHeight - initialHeight) * progress).toInt()
        views.root.updateLayoutParams { height = LinearLayout.LayoutParams.MATCH_PARENT }
        setTextMargin((400 * progress).toInt())
        views.islandDeviceName.textSize = 24f + progress * 8f
        views.islandConnectedText.textSize = 16f + progress * 4f
    }

    fun close() = close(immediate = false)
    fun forceClose() = close(immediate = true)

    private fun close(immediate: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { close(immediate) }
            return
        }
        if (isClosing) return
        isClosing = true
        try {
            try {
                context.unregisterReceiver(batteryReceiver)
            } catch (error: Exception) {
                if (immediate) error.printStackTrace()
            }
            ServiceManager.getService()?.islandOpen = false
            mainHandler.removeCallbacks(autoClose)
            if (immediate) {
                cancelMotion()
                cleanupAndRemoveView()
            } else {
                resetStretchEffects()
                updateOverlay { views.islandVideoView.stopPlayback() }
                animateWindow(containerView.scaleX, containerView.scaleY, containerView.translationY,
                    0.5f, -200f, ::cleanupAndRemoveView)
            }
        } catch (error: Exception) {
            error.printStackTrace()
            if (immediate) isClosing = false else cleanupAndRemoveView()
        }
    }

    private fun cleanupAndRemoveView() {
        fun clean(action: String, perform: () -> Unit) {
            try {
                perform()
            } catch (error: Exception) {
                e("IslandWindow", "Error $action: $error")
            }
        }
        clean("setting visibility") { containerView.visibility = View.GONE }
        clean("removing view") { if (containerView.parent != null) windowManager.removeView(containerView) }
        isClosing = false
        clean("cancelling spring animation") { springAnimation.cancel() }
        clean("cancelling fling animation") { flingAnimator.cancel() }
    }
}
