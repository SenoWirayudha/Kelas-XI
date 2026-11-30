package com.komputerkit.moview.ui.common

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.HorizontalScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.tabs.TabLayout
import com.komputerkit.moview.util.PagerSwipeGesture
import kotlin.math.floor

/**
 * Swipe between tabs, extracted verbatim from the Edit Profile tab switcher
 * (Profil | Setting) that already behaves correctly:
 *
 *  - [PagerSwipeGesture] drives the drag: the page follows the finger and snaps on
 *    release (past half a page or a fling).
 *  - The DESTINATION page is revealed during the drag (it rides in from the far
 *    edge), exactly like Edit Profile shows the other pane.
 *  - The tab is switched only AFTER the snap animation finished (the gesture calls
 *    onSwipe then onDragEnd). No state is changed mid-drag, which is what made the
 *    previous implementation jolt and fall back to the starting tab.
 *  - The TabLayout indicator is moved continuously with the same finger progress
 *    via [TabLayout.setScrollPosition] (Edit Profile moves its own line the same way).
 *
 * Screens whose tabs all render into ONE view instance cannot show two panes; the
 * component detects that, hides the stale rows as soon as the tab switches (so the
 * previous tab's content is never flashed) and reveals the page again with a short
 * fade once the screen reports its content for the new tab — see
 * [notifyPageContentReady]. Until then the screen's own loader is what the user sees.
 *
 * Home and Edit Profile keep their own wiring.
 */
class SwipeTabPager(
    private val context: android.content.Context,
    /** Current number of tabs (some screens show/hide a tab at runtime). */
    private val tabCount: () -> Int,
    /** Index of the tab currently shown. */
    private val currentIndex: () -> Int,
    /** Every view that makes up the page of a tab (one or more, in draw order). */
    private val pagesForTab: (Int) -> List<View>,
    /** Runs the screen's own tab switch (`tabLayout.getTabAt(i)?.select()`). */
    private val selectTab: (Int) -> Unit,
    /** TabLayout whose own line represents the tabs (null when the screen draws its own). */
    private val tabLayout: TabLayout? = null,
    /** Custom indicator driver, in tab units (0 = first tab, 1 = second, ...). */
    private val indicatorProgress: ((Float) -> Unit)? = null,
    /** True when the touch must not start a page drag (e.g. a horizontal carousel). */
    private val isBlocked: (MotionEvent) -> Boolean = { false },
    /**
     * Optional: true when a tab's rows are already bound, so the single-page hand-over
     * can slide in immediately instead of waiting for content.
     */
    private val isContentReady: ((Int) -> Boolean)? = null,
    /** Optional: a neighbour tab is about to be shown — a chance to prefetch it. */
    private val onPageNeeded: ((Int) -> Unit)? = null,
    /** Optional: after a committed swipe has settled on the new tab. */
    private val onSettled: () -> Unit = {}
) {
    private var gesture: PagerSwipeGesture? = null
    private var settleAnimator: ValueAnimator? = null
    /** Guards the listener while the component drives the selection itself. */
    private var selectingProgrammatically = false
    /** Remembers the last committed direction for the single-page hand-over. */
    private var handoverDirection = 0
    private var handoverOnSameView = false
    private var switchedThisGesture = false
    /** Single shared page waiting for the new tab's rows (kept invisible meanwhile). */
    private var awaitingContent = false

    /** A tap on the tabs wins over a half-finished page animation. */
    private val tapWatcher = object : TabLayout.OnTabSelectedListener {
        override fun onTabSelected(tab: TabLayout.Tab) {
            if (selectingProgrammatically) return
            cancelSettle()
            pagesForTab(tab.position).forEach { it.translationX = 0f }
            setIndicatorProgress(tab.position.toFloat())
        }

        override fun onTabUnselected(tab: TabLayout.Tab) {}
        override fun onTabReselected(tab: TabLayout.Tab) {}
    }

    private fun count(): Int = tabCount().coerceAtLeast(1)

    private fun index(): Int = currentIndex().coerceIn(0, count() - 1)

    private fun pageWidth(): Float {
        val pageWidth = pagesForTab(index()).firstOrNull()?.width
            ?: tabLayout?.width
            ?: 0
        return pageWidth.toFloat().coerceAtLeast(1f)
    }

    private fun targetFor(offset: Float): Int {
        val direction = if (offset < 0f) 1 else -1
        return (index() + direction).coerceIn(0, count() - 1)
    }

    init {
        tabLayout?.addOnTabSelectedListener(tapWatcher)

        gesture = PagerSwipeGesture(
            context = context,
            pageWidth = { pageWidth() },
            translate = { offset -> translate(offset) },
            canGoLeft = { index() < count() - 1 },
            canGoRight = { index() > 0 },
            // Same order as Edit Profile: the tab flips only once the snap finished.
            onSwipe = { direction -> performSwitch(direction) },
            onCancelChildren = {
                tabLayout?.parent?.requestDisallowInterceptTouchEvent(true)
            },
            isBlocked = isBlocked,
            onDragStart = { direction ->
                val target = (index() + direction).coerceIn(0, count() - 1)
                // Prefetch with the screen's existing loaders when it supports it.
                onPageNeeded?.invoke(target)

                // Reveal the incoming page on the far edge so it is visible while dragging.
                val targetViews = pagesForTab(target)
                if (!sameInstances(targetViews, pagesForTab(index()))) {
                    val base = if (direction > 0) pageWidth() else -pageWidth()
                    targetViews.forEach {
                        it.visibility = View.VISIBLE
                        it.translationX = base
                    }
                }
            },
            onDragEnd = { finishHandover() }
        )
    }

    /** Attaches to the tab's RecyclerViews: events arrive before the rows see them. */
    fun attach(vararg recyclerViews: RecyclerView) {
        val onItemTouch = object : RecyclerView.OnItemTouchListener {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean =
                gesture?.onTouch(e) ?: false

            // After the first intercepted event RecyclerView sends the rest here only,
            // so the same stream has to keep flowing into the gesture.
            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                gesture?.onTouch(e)
            }

            override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit
        }
        recyclerViews.forEach { it.addOnItemTouchListener(onItemTouch) }
    }

    /** Attaches to plain views (empty states, containers, padding areas). */
    fun attachTo(vararg targets: View) {
        val listener = View.OnTouchListener { _, event -> gesture?.onTouch(event) ?: false }
        targets.forEach { it.setOnTouchListener(listener) }
    }

    /**
     * The current tab's rows are bound (or the load finished): reveal the shared page
     * that was hidden during the hand-over. Call it from the screen's data/loading
     * observers; it is a no-op when nothing is pending.
     */
    fun notifyPageContentReady() {
        val currentViews = pagesForTab(index())
        if (!awaitingContent) {
            // Never leave a page stuck invisible (e.g. a tap arrived mid hand-over).
            currentViews.forEach { if (it.alpha != 1f) it.alpha = 1f }
            return
        }

        awaitingContent = false
        cancelSettle()
        currentViews.forEach {
            it.translationX = 0f
            it.alpha = 0f
        }
        settleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = REVEAL_MS
            addUpdateListener { anim ->
                val value = anim.animatedValue as Float
                currentViews.forEach { it.alpha = value }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    currentViews.forEach { it.alpha = 1f }
                }
            })
            start()
        }
    }

    fun detach() {
        tabLayout?.removeOnTabSelectedListener(tapWatcher)
        awaitingContent = false
        pagesForTab(index()).forEach { it.alpha = 1f }
        cancelSettle()
    }

    /** Finger → page offset + indicator progress (continuous, like Edit Profile). */
    private fun translate(offset: Float) {
        val width = pageWidth()
        val current = index()

        val currentViews = pagesForTab(current)
        currentViews.forEach { it.translationX = offset }

        val targetViews = pagesForTab(targetFor(offset))
        if (!sameInstances(currentViews, targetViews)) {
            // Incoming pane: starts fully off-screen and rides in as the finger moves.
            val base = if (offset < 0f) width else -width
            targetViews.forEach { it.translationX = base + offset }
        }

        setIndicatorProgress(current - offset / width)
    }

    /** Called by the gesture once the snap animation has finished (commit only). */
    private fun performSwitch(direction: Int) {
        val target = (index() + direction).coerceIn(0, count() - 1)
        val outgoing = pagesForTab(index())

        selectingProgrammatically = true
        selectTab(target)
        selectingProgrammatically = false

        // Screens with a single shared page cannot pre-render the destination. The same
        // view still holds the PREVIOUS tab's rows at this point, so hide it right away:
        // the screen's loader is shown instead, never the stale content.
        handoverDirection = direction
        handoverOnSameView = sameInstances(outgoing, pagesForTab(index()))
        switchedThisGesture = true

        if (handoverOnSameView) {
            val ready = isContentReady?.invoke(index()) ?: false
            if (!ready) {
                awaitingContent = true
                pagesForTab(index()).forEach { it.alpha = 0f }
            }
        }
    }

    /** Normalises every page after the gesture finished (commit or cancel). */
    private fun finishHandover() {
        val width = pageWidth()
        val current = index()
        val currentViews = pagesForTab(current)

        if (awaitingContent) {
            // Waiting for the new tab's rows: keep the page hidden and still until the
            // screen calls notifyPageContentReady(). Nothing old is visible meanwhile.
            currentViews.forEach {
                it.translationX = 0f
                it.alpha = 0f
            }
        } else if (handoverDirection != 0 && handoverOnSameView) {
            // The page was replaced behind the finger: bring it in from the far edge.
            val from = if (handoverDirection > 0) width else -width
            currentViews.forEach {
                it.alpha = 1f
                it.translationX = from
            }
            animateTo(currentViews, from, 0f)
        } else {
            currentViews.forEach {
                it.translationX = 0f
                it.alpha = 1f
            }
        }

        handoverDirection = 0
        handoverOnSameView = false

        // Reset + hide every page that is not the active one (Edit Profile does the same).
        for (i in 0 until count()) {
            val views = pagesForTab(i)
            if (sameInstances(views, currentViews)) continue
            views.forEach {
                it.translationX = 0f
                it.alpha = 1f
                it.visibility = View.GONE
            }
        }

        // After a switch the screen's own tab logic already placed the indicator (a tap
        // on a TabLayout selects it; Edit Profile animates its own line). Only a
        // cancelled drag has to be put back here.
        if (!switchedThisGesture) setIndicatorProgress(current.toFloat())
        switchedThisGesture = false

        onSettled()
    }

    private fun animateTo(views: List<View>, from: Float, to: Float) {
        cancelSettle()
        settleAnimator = ValueAnimator.ofFloat(from, to).apply {
            duration = HANDOVER_MS
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { anim ->
                val value = anim.animatedValue as Float
                views.forEach { it.translationX = value }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    views.forEach { it.translationX = 0f }
                }
            })
            start()
        }
    }

    /** Moves the indicator to a fractional tab position (1.4 = 40% into tab #2). */
    private fun setIndicatorProgress(progress: Float) {
        indicatorProgress?.let {
            it(progress)
            return
        }
        val tabs = count()
        val clamped = progress.coerceIn(0f, (tabs - 1).toFloat())
        val position = floor(clamped).toInt().coerceIn(0, tabs - 1)
        val fraction = (clamped - position).coerceIn(0f, 1f)
        tabLayout?.setScrollPosition(position, fraction, true)
    }

    private fun cancelSettle() {
        settleAnimator?.cancel()
        settleAnimator = null
    }

    /** Same view instances (and count) in the same order. */
    private fun sameInstances(a: List<View>, b: List<View>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) {
            if (a[i] !== b[i]) return false
        }
        return true
    }

    companion object {
        private const val HANDOVER_MS = 170L
        private const val REVEAL_MS = 140L

        /**
         * True when the touch lands on something that scrolls horizontally (poster
         * strips, carousels, a nested pager): that gesture must stay with the child.
         */
        fun isOverHorizontalScroller(root: View?, ev: MotionEvent): Boolean {
            val target = findDeepestChild(root, ev.rawX.toInt(), ev.rawY.toInt()) ?: return false
            var view: View? = target
            while (view != null) {
                when (view) {
                    is ViewPager2, is ViewPager, is HorizontalScrollView -> return true
                    is RecyclerView -> {
                        val lm = view.layoutManager
                        if (lm is LinearLayoutManager && lm.orientation == LinearLayoutManager.HORIZONTAL) {
                            return true
                        }
                    }
                }
                view = view.parent as? View
            }
            return false
        }

        private fun findDeepestChild(view: View?, x: Int, y: Int): View? {
            if (view == null || view.visibility != View.VISIBLE) return null
            val rect = Rect()
            view.getGlobalVisibleRect(rect)
            if (!rect.contains(x, y)) return null

            if (view is ViewGroup) {
                for (i in view.childCount - 1 downTo 0) {
                    val child = findDeepestChild(view.getChildAt(i), x, y)
                    if (child != null) return child
                }
            }
            return view
        }
    }
}
