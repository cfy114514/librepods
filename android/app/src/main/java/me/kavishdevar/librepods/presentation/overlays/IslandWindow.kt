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

package me.kavishdevar.librepods.presentation.overlays

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager.LayoutParams
import android.view.animation.AccelerateInterpolator
import android.view.animation.AnticipateOvershootInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.animation.doOnEnd
import androidx.core.view.isVisible
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.databinding.IslandWindowBinding
import me.kavishdevar.librepods.services.ServiceManager
import kotlin.math.abs

enum class IslandType {
    CONNECTED,
    TAKING_OVER,
    MOVED_TO_REMOTE,
    MOVED_TO_OTHER_DEVICE,
}

class IslandWindow(private val context: Context) {
    private val views = IslandWindowBinding.inflate(LayoutInflater.from(context))
    private val containerView = FrameLayout(context).apply {
        addView(views.root, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    }
    private val restingHeight = views.root.minimumHeight
    private val spring = SpringAnimation(containerView, DynamicAnimation.TRANSLATION_Y, 0f)
    private val flingAnimator = ValueAnimator()
    private var expansion: AnimatorSet? = null
    private var restore: AnimatorSet? = null
    private var visibilityMotion: ObjectAnimator? = null
    private var finishing = false
    private var velocityTracker: VelocityTracker? = null
    private var initialY = 0f
    private var initialTouchY = 0f
    private var lastTouchY = 0f
    private var initialHeight = 0
    private var screenHeight = 0
    private var isBeingDragged = false
    private var isDraggingDown = false
    private var dragDistance = 0f
    private val window: OverlayWindow = OverlayWindow(containerView, views.islandVideoView, 4500, ::close, onClosing = {
        finishing = true
        stopMotion()
        stopVisibilityMotion()
        velocityTracker?.recycle()
        velocityTracker = null
        ServiceManager.getService()?.islandOpen = false
    }, onRemoved = {
        stopMotion()
        stopVisibilityMotion()
    })

    val isVisible: Boolean get() = window.isVisible

    @SuppressLint("SetTextI18n")
    private fun updateBatteryDisplay(batteries: List<Battery>, fallback: Int = 0) {
        fun level(component: Int) = batteries.firstOrNull { it.component == component }?.level?.takeIf { it > 0 }
        val level = listOfNotNull(level(BatteryComponent.LEFT), level(BatteryComponent.RIGHT)).minOrNull()
            ?: fallback.takeIf { it > 0 }
        views.islandBatteryText.text = level?.let { "$it%" } ?: "?"
        views.islandBatteryProgress.progress = level ?: 0
        views.islandBatteryProgress.isIndeterminate = false
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(name: String, batteryPercentage: Int, context: Context, type: IslandType = IslandType.CONNECTED,
             reversed: Boolean = false, otherDeviceName: String? = null, artworkRes: Int? = null) {
        val service = ServiceManager.getService()
        if (service?.islandOpen == true) return
        val metrics = Resources.getSystem().displayMetrics
        val params = overlayLayout((metrics.widthPixels * 0.95).toInt(), Gravity.TOP, LayoutParams.FLAG_NOT_TOUCH_MODAL)
        val opened = window.open(this.context, params, watchDisconnect = true, onBattery = {
            if (it.isNotEmpty()) updateBatteryDisplay(it)
        }) {
            service?.islandOpen = true
            finishing = false
            setMinimumHeight(restingHeight)
            setContentHeight(LayoutParams.WRAP_CONTENT)
            views.islandDeviceName.textSize = 24f
            views.islandConnectedText.textSize = 16f
            setTextMargin(0)
            screenHeight = metrics.heightPixels
            updateBatteryDisplay(service?.getBattery().orEmpty(), batteryPercentage)
            views.islandDeviceName.text = name
            setConnectionStatus(context, type, reversed, otherDeviceName)
            showOverlayArtwork(views.islandVideoView, views.islandArtwork, artworkRes, R.raw.island)
            containerView.setOnTouchListener { _, event -> finishing || handleTouch(event) }
            containerView.translationY = -200f
            containerView.scaleX = 0.5f
            containerView.scaleY = 0.5f
            containerView.alpha = 1f
        }
        if (opened) {
            views.root.post { initialHeight = views.root.height }
            service?.sendBatteryBroadcast()
            animateWindow(0f, 1f)
        }
    }

    private fun setConnectionStatus(context: Context, type: IslandType, reversed: Boolean, otherDeviceName: String?) {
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

        views.islandConnectedText.text = when (type) {
            IslandType.CONNECTED -> context.getString(R.string.island_connected_text)
            IslandType.TAKING_OVER -> context.getString(R.string.island_taking_over_text)
            IslandType.MOVED_TO_REMOTE -> context.getString(R.string.island_moved_to_remote_text)
            IslandType.MOVED_TO_OTHER_DEVICE -> {
                if (otherDeviceName.isNullOrEmpty()) {
                    Log.e("IslandWindow", "Other device name is null or empty for MOVED_TO_OTHER_DEVICE type")
                }
                if (reversed) context.getString(R.string.island_moved_to_other_device_reversed_text)
                else context.getString(R.string.island_moved_to_other_device_text, otherDeviceName)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun handleTouch(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                window.pauseTimer()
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
                    window.pauseTimer()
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
                    window.restartTimer()
                }
                velocityTracker?.recycle()
                velocityTracker = null
                isBeingDragged = false
            }
            else -> return false
        }
        return true
    }

    private fun animateWindow(y: Float, scale: Float, done: (() -> Unit)? = null) {
        visibilityMotion = ObjectAnimator.ofPropertyValuesHolder(containerView,
            PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, containerView.translationY, y),
            PropertyValuesHolder.ofFloat(View.SCALE_X, containerView.scaleX, scale),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, containerView.scaleY, scale)
        ).apply {
            duration = 700
            interpolator = AnticipateOvershootInterpolator()
            if (done != null) doOnEnd { done() }
            start()
        }
    }

    private fun stopVisibilityMotion() {
        visibilityMotion?.removeAllListeners()
        visibilityMotion?.cancel()
    }

    private fun stopMotion() {
        spring.cancel()
        flingAnimator.removeAllListeners()
        flingAnimator.cancel()
        expansion?.removeAllListeners()
        expansion?.cancel()
        restore?.cancel()
    }

    private fun setContentHeight(height: Int) {
        val params = views.root.layoutParams
        if (params.height == height) return
        params.height = height
        views.root.layoutParams = params
    }

    private fun setMinimumHeight(height: Int) {
        if (views.root.minimumHeight != height) views.root.minimumHeight = height
    }

    private fun setTextMargin(margin: Int) {
        val params = views.islandDeviceName.layoutParams as LinearLayout.LayoutParams
        if (params.topMargin == margin) return
        params.topMargin = margin
        views.islandDeviceName.layoutParams = params
    }

    private fun applyCustomStretchEffect(amount: Float) {
        setMinimumHeight((initialHeight * (1f + (amount / 300f).coerceAtMost(4f))).toInt())
        setTextMargin((amount * 0.8f).toInt())
        (views.root.background as? GradientDrawable)?.cornerRadius = 56f
        window.resize(screenHeight)
    }

    private fun restoreStretch() {
        fun restoreInt(start: Int, end: Int, update: (Int) -> Unit) = ValueAnimator.ofInt(start, end).apply {
            duration = 300
            interpolator = OvershootInterpolator(1.5f)
            addUpdateListener { update(it.animatedValue as Int) }
        }
        val margin = (views.islandDeviceName.layoutParams as LinearLayout.LayoutParams).topMargin
        restore = AnimatorSet().apply {
            playTogether(restoreInt(views.root.minimumHeight, initialHeight, ::setMinimumHeight),
                restoreInt(margin, 0, ::setTextMargin))
            start()
        }
    }

    private fun springBackWithInertia(velocity: Float) {
        stopMotion()
        restoreStretch()
        window.resize(LayoutParams.WRAP_CONTENT)
        spring.spring = SpringForce(0f)
            .setDampingRatio(SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY)
            .setStiffness(SpringForce.STIFFNESS_MEDIUM * (1f + abs(velocity) / 3000f))
        spring.setStartVelocity(velocity).start()
    }

    private fun animateDismissWithInertia(velocity: Float) {
        stopMotion()
        val distance = -screenHeight * (abs(velocity) / 2000f).coerceIn(0.5f, 2f)
        flingAnimator.apply {
            setFloatValues(containerView.translationY, distance)
            duration = (400 * (1500f / (abs(velocity) + 1500f))).toLong().coerceIn(200L, 500L)
            interpolator = DecelerateInterpolator(1.2f)
            removeAllUpdateListeners()
            addUpdateListener {
                containerView.translationY = it.animatedValue as Float
                val progress = it.animatedFraction
                containerView.scaleX = 1f - progress * 0.5f
                containerView.scaleY = 1f - progress * 0.5f
                containerView.alpha = 1f - progress
            }
            doOnEnd { forceClose() }
            start()
        }
    }

    private fun animateExpandWithStretch(velocity: Float) {
        stopMotion()
        finishing = true
        window.resize(screenHeight)
        val factor = (1800f / (abs(velocity) + 1800f)).coerceIn(0.5f, 1.5f)
        val expandMs = (600 * factor).toLong().coerceIn(300L, 700L)

        fun animate(from: Float, to: Float, ms: Long, easing: TimeInterpolator, update: (Float) -> Unit) =
            ValueAnimator.ofFloat(from, to).apply {
                duration = ms
                interpolator = easing
                addUpdateListener { update(it.animatedValue as Float) }
            }

        val translation = animate(containerView.translationY, screenHeight * 0.6f, expandMs, DecelerateInterpolator(0.8f)) {
            containerView.translationY = it
        }
        val stretch = animate(0f, 1f, expandMs, OvershootInterpolator(0.5f)) { progress ->
            val targetHeight = (screenHeight * 0.7f).toInt()
            setMinimumHeight((initialHeight + (targetHeight - initialHeight) * progress).toInt())
            setContentHeight(LayoutParams.MATCH_PARENT)
            setTextMargin((400 * progress).toInt())
            views.islandDeviceName.textSize = 24f + progress * 8f
            views.islandConnectedText.textSize = 16f + progress * 4f
        }
        val fade = animate(1f, 0f, 300, AccelerateInterpolator(1.2f)) { alpha ->
            containerView.alpha = alpha
            if (alpha < 0.7f) {
                views.islandVideoView.isVisible = false
                views.islandArtwork.isVisible = false
            }
        }
        fade.startDelay = expandMs - 150
        expansion = AnimatorSet().apply {
            playTogether(translation, stretch, fade)
            doOnEnd {
                ServiceManager.getService()?.startMainActivity()
                forceClose()
            }
            start()
        }
    }

    fun close() = window.close { done ->
        restoreStretch()
        animateWindow(-200f, 0.5f, done)
    }

    fun forceClose() = window.close(immediate = true) {}
}
