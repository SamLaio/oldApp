package tw.idv.samliao.quick.setting

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView
import kotlin.math.abs

internal class PanelPager(
    private val current: ScrollView,
    private val blockers: List<View>,
    private val number: Int,
    private val count: Int,
    private val preview: (Int) -> View,
    private val select: (Int) -> Unit
) : FrameLayout(current.context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var tracker: VelocityTracker? = null
    private var settling: ValueAnimator? = null

    init {
        addView(current)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val interrupted = settling != null
                reset()
                if (interrupted) return true
                startX = event.x
                startY = event.y
                val y = startY + current.scrollY
                if (blockers.none { startX >= it.left && startX < it.right && y >= it.top && y < it.bottom }) {
                    tracker = VelocityTracker.obtain().apply { addMovement(event) }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> releaseTracker()
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (tracker == null) return false
                val dx = abs(event.x - startX)
                val dy = abs(event.y - startY)
                if (dx > slop && dx > dy * 1.5f) {
                    // 攔截的第一筆移動只會送取消事件給子按鈕，這裡先移動頁面。
                    drag(event)
                    return true
                }
                if (dy > slop || event.actionMasked == MotionEvent.ACTION_UP) releaseTracker()
                else tracker?.addMovement(event)
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> reset()
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> drag(event)
        }
        return true
    }

    private fun drag(event: MotionEvent) {
        val velocity = tracker ?: return
        velocity.addMovement(event)
        moveTo((startX - event.x).toInt())
        if (event.actionMasked != MotionEvent.ACTION_UP) return

        velocity.computeCurrentVelocity(1000)
        val target = targetPage(number, count, width, scrollX, velocity.xVelocity)
        releaseTracker()
        val end = (target - number) * width
        if (end == 0 && scrollX == 0) {
            reset()
            return
        }
        val snap = ValueAnimator.ofInt(scrollX, end)
        settling = snap
        snap.duration = 200L
        snap.interpolator = DecelerateInterpolator()
        snap.addUpdateListener { moveTo(it.animatedValue as Int) }
        snap.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (settling !== animation || !isAttachedToWindow) return
                settling = null
                if (target == number) reset() else select(target)
            }
        })
        snap.start()
    }

    private fun moveTo(distance: Int) {
        val offset = distance.coerceIn(if (number > 1) -width else 0, if (number < count) width else 0)
        val side = offset.compareTo(0)
        val left = (side * width).toFloat()
        if (side != 0 && (1 until childCount).none { getChildAt(it).translationX == left }) {
            val page = preview(number + side)
            page.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            page.translationX = left
            addView(page)
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
        }
        scrollTo(offset, 0)
    }

    private fun releaseTracker() {
        tracker?.recycle()
        tracker = null
    }

    private fun reset() {
        releaseTracker()
        val snap = settling
        settling = null
        snap?.cancel()
        scrollTo(0, 0)
        if (childCount > 1) removeViews(1, childCount - 1)
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }

    companion object {
        internal fun targetPage(number: Int, count: Int, width: Int, offset: Int, velocityX: Float): Int {
            val step = when {
                velocityX <= -1000f -> 1
                velocityX >= 1000f -> -1
                offset > width / 2 -> 1
                offset < -width / 2 -> -1
                else -> 0
            }
            return (number + step).coerceIn(1, count)
        }
    }
}
