package com.roviora.nivora

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdEventCallback

/**
 * One native ad position with optional auto-refresh. Create it with AdsManager.showNative().
 *
 * One cycle:  impression --(interval - lead)--> request next ad --(lead)--> swap
 *
 * If the next ad isn't there at swap time, the current ad stays and a new cycle starts.
 * A late ad is kept for that next cycle, so no request is wasted.
 */
@SuppressLint("ViewConstructor")
class NativeAdSlot internal constructor(
    private val activity: Activity,
    refreshIntervalMillis: Long,
    leadTimeMillis: Long,
    private val skeletonRes: Int, // 0 = no skeleton
    private val bind: (ad: NativeAd, parent: ViewGroup) -> View,
) : FrameLayout(activity) {

    /** The interval really used: 0, or at least 30 seconds. */
    val intervalMillis: Long =
        if (refreshIntervalMillis <= 0L) 0L else refreshIntervalMillis.coerceAtLeast(MIN_INTERVAL)

    /** The lead time really used: at least 1 second, and always shorter than the interval. */
    val leadMillis: Long =
        if (intervalMillis == 0L) 0L else leadTimeMillis.coerceIn(1_000L, intervalMillis - 1_000L)

    private val main = Handler(Looper.getMainLooper())
    private val preloadTick = Runnable { onPreloadTick() }
    private val swapTick = Runnable { onSwapTick() }

    private var current: NativeAd? = null
    private var next: NativeAd? = null
    private var nextLoadedAt = 0L
    private var impressed = false // has the current ad recorded its impression?
    private var loading = false
    private var slotVisible = false
    private var destroyed = false
    private var skeleton: View? = null
    private var skeletonUsed = false // only before the first ad, never during a refresh
    private val skeletonTimeout = Runnable { if (current == null) hideSkeleton() }

    init {
        if (intervalMillis != 0L && intervalMillis != refreshIntervalMillis) {
            Log.w(TAG, "native: refresh interval raised from $refreshIntervalMillis to $intervalMillis ms")
        }
    }

    /** Stops the timer and destroys the ads. Call from onDestroy. */
    fun destroy() {
        if (destroyed) return
        destroyed = true
        stopCycle()
        hideSkeleton()
        removeAllViews()
        current?.destroy()
        next?.destroy()
        current = null
        next = null
        (parent as? ViewGroup)?.removeView(this)
    }

    internal fun load() {
        if (loading || destroyed) return
        loading = true
        if (current == null && !skeletonUsed && skeletonRes != 0) {
            skeletonUsed = true
            skeleton = LayoutInflater.from(context).inflate(skeletonRes, this, false).also { addView(it) }
            // If no ad can come (no consent, offline for long), don't leave a fake ad on screen.
            main.postDelayed(skeletonTimeout, SKELETON_TIMEOUT)
        }
        AdsManager.loadNative(activity, onFailed = ::onLoadFailed, onLoaded = ::onLoaded)
    }

    private fun onLoaded(ad: NativeAd) {
        loading = false
        when {
            destroyed -> ad.destroy()
            current == null -> show(ad)
            else -> {
                next = ad // waits for the swap
                nextLoadedAt = SystemClock.elapsedRealtime()
            }
        }
    }

    private fun onLoadFailed() {
        loading = false
        if (current == null) hideSkeleton()
        // Slot still empty: no impression will ever start a cycle, so start one to try again.
        if (current == null) startCycle()
    }

    private fun show(ad: NativeAd) {
        stopCycle()
        hideSkeleton()
        val old = current
        current = ad
        impressed = false
        ad.adEventCallback = object : NativeAdEventCallback {
            override fun onAdImpression() {
                main.post {
                    if (current !== ad || impressed) return@post
                    impressed = true
                    AdsManager.log("shown", "native")
                    startCycle()
                }
            }
        }
        removeAllViews()
        addView(bind(ad, this))
        old?.destroy()
    }

    private fun hideSkeleton() {
        main.removeCallbacks(skeletonTimeout)
        skeleton?.let { removeView(it) }
        skeleton = null
    }

    // ---------------- Timer ----------------

    private fun startCycle() {
        stopCycle()
        if (intervalMillis == 0L || !slotVisible || destroyed) return
        main.postDelayed(preloadTick, intervalMillis - leadMillis)
        main.postDelayed(swapTick, intervalMillis)
    }

    private fun stopCycle() {
        main.removeCallbacks(preloadTick)
        main.removeCallbacks(swapTick)
    }

    private fun onPreloadTick() {
        if (next != null && SystemClock.elapsedRealtime() - nextLoadedAt >= MAX_AGE) {
            next?.destroy()
            next = null
        }
        if (next == null && AdsManager.canRequest() && isOnScreen()) load()
    }

    private fun onSwapTick() {
        val ad = next
        if (ad != null && AdsManager.canRequest() && isOnScreen()) {
            next = null
            show(ad) // the new ad's impression starts the next cycle
        } else {
            startCycle()
        }
    }

    /** False when scrolled out of view. An empty slot has no size, so it can't be checked. */
    private fun isOnScreen() = current == null || getGlobalVisibleRect(Rect())

    /** Called when this view, any parent or the window is shown or hidden, including app background. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible == slotVisible) return
        slotVisible = isVisible
        if (!isVisible) {
            stopCycle()
        } else if (impressed || (current == null && !loading)) {
            // An ad records only one impression, so the same ad can't restart the timer by itself.
            startCycle()
        }
    }

    private companion object {
        const val TAG = "AdsManager"
        const val MIN_INTERVAL = 30_000L
        const val MAX_AGE = 60 * 60 * 1000L
        const val SKELETON_TIMEOUT = 10_000L
    }
}