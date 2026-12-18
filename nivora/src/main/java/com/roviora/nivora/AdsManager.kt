package com.roviora.nivora

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAd
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAd
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdEventCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/**
 * Simple AdsManager for GMA Next-Gen SDK, built for a high show rate:
 *  - Load an ad only when it is about to be shown (counter - 1, reward button visible, app background)
 *  - Only one ad per format, no duplicate requests
 *  - Expiry check (1 hour full-screen, 4 hours App Open)
 *  - No requests when premium / ads off / no consent
 *  - An ad that loaded but was not shown is kept and reused at the next placement
 *
 * Note: Next-Gen SDK callbacks arrive on a BACKGROUND thread,
 * so all state changes here are posted to the main thread.
 */
object AdsManager {

    /** The four splash screen set-ups. Use [from] to read one from Remote Config. */
    enum class SplashVariant(internal val isAppOpen: Boolean, internal val hasBanner: Boolean) {
        APP_OPEN(true, false),
        APP_OPEN_WITH_BANNER(true, true),
        INTERSTITIAL(false, false),
        INTERSTITIAL_WITH_BANNER(false, true);

        companion object {
            /** "app_open_with_banner" -> APP_OPEN_WITH_BANNER. Unknown or null -> APP_OPEN. */
            fun from(key: String?): SplashVariant =
                entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: APP_OPEN
        }
    }

    // ================= CONFIG (set these from Remote Config) =================
    var adsEnabled = true
    var isPremium = false
    var appOpenEnabled = true
    var interstitialEvery = 3 // show an interstitial on every Nth user action

    // Google TEST IDs. Put your own IDs here before publishing.
    var appId = "ca-app-pub-3940256099942544~3347511713"
    var interstitialId = "ca-app-pub-3940256099942544/1033173712"
    var rewardedId = "ca-app-pub-3940256099942544/5224354917"
    var appOpenId = "ca-app-pub-3940256099942544/9257395921"
    var bannerId = "ca-app-pub-3940256099942544/9214589741"
    var nativeId = "ca-app-pub-3940256099942544/2247696110"

    /** Optional: hook this to Firebase Analytics to track show rate per format. */
    var onEvent: ((event: String, format: String) -> Unit)? = null

    /** Set to true before opening a file picker / share sheet, so App Open doesn't show on return. */
    var skipNextAppOpen = false

    // ================= INTERNAL STATE =================
    private const val TAG = "AdsManager"
    private const val ONE_HOUR = 60 * 60 * 1000L
    private const val FOUR_HOURS = 4 * ONE_HOUR

    private val main = Handler(Looper.getMainLooper())
    private val pending = mutableListOf<() -> Unit>()

    private var initStarted = false
    private var initialized = false
    private var lifecycleRegistered = false
    private var isShowingFullScreen = false
    private var currentActivity: Activity? = null
    private var actionCount = 0
    private var consentFormPending = false
    private var splash: Splash? = null

    private val interstitial = Slot<InterstitialAd>(ONE_HOUR)
    private val rewarded = Slot<RewardedAd>(ONE_HOUR)
    private val appOpen = Slot<AppOpenAd>(FOUR_HOURS)

    internal fun canRequest() = initialized && adsEnabled && !isPremium

    // ================= 1. START (consent + init) =================

    /**
     * Call from your first Activity's onCreate (after Remote Config values are set).
     * With a splash screen, showSplashAd() calls this for you. Calling it again is safe.
     */
    fun start(activity: Activity) {
        if (!lifecycleRegistered) {
            lifecycleRegistered = true
            activity.application.registerActivityLifecycleCallbacks(activityTracker)
            ProcessLifecycleOwner.get().lifecycle.addObserver(appLifecycle)
        }
        if (!adsEnabled || isPremium) return

        val info = UserMessagingPlatform.getConsentInformation(activity)
        info.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                // The splash may have moved on already. The next start() shows the form instead.
                if (!activity.isFinishing && !activity.isDestroyed) {
                    consentFormPending = info.consentStatus == ConsentInformation.ConsentStatus.REQUIRED
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                        formError?.let { Log.e(TAG, "Consent form error: ${it.errorCode} ${it.message}") }
                        val formWasShown = consentFormPending && formError == null
                        consentFormPending = false
                        initSdk(activity, info)
                        onConsentFinished(formWasShown)
                    }
                }
            },
            { formError ->
                Log.e(TAG, "Consent update FAILED: ${formError.errorCode} ${formError.message}")
                initSdk(activity, info)
                onConsentFinished(formWasShown = false)
            },
        )
        // If consent was already given in a previous session, start right away.
        initSdk(activity, info)
    }

    private fun initSdk(activity: Activity, info: ConsentInformation) {
        if (initStarted || !info.canRequestAds()) return
        initStarted = true
        val appContext = activity.applicationContext
        Thread {
            MobileAds.initialize(appContext, InitializationConfig.Builder(appId).build()) { _ ->
                main.post {
                    initialized = true
                    loadSplashAd() // full-screen ad first, then the queued banner / native
                    val queued = pending.toList()
                    pending.clear()
                    queued.forEach { it() }
                }
            }
        }.start()
    }

    /** Runs [block] once the SDK is ready. The block must check canRequest(): the flags can change while it waits. */
    private fun whenReady(block: () -> Unit) {
        if (initialized) block() else pending += block
    }

    // ================= 2. INTERSTITIAL (counter based) =================

    /**
     * Call on every user action (save, export, back...).
     * With interstitialEvery = 3: the ad loads on action 2 and shows on action 3.
     * onContinue always runs (after the ad closes, or right away if there's no ad).
     */
    fun onUserAction(activity: Activity, onContinue: () -> Unit) {
        if (!canRequest()) { onContinue(); return }
        actionCount++
        val every = interstitialEvery.coerceAtLeast(1)
        val pos = actionCount % every
        if (pos == 0) {
            showInterstitial(activity, onContinue)
        } else {
            if (pos == every - 1) preloadInterstitial()
            onContinue()
        }
    }

    /** Flow-based: call this when the user enters a flow that ends in an interstitial. */
    fun preloadInterstitial() {
        if (!canRequest() || !interstitial.shouldLoad()) return
        log("requested", "interstitial")
        InterstitialAd.load(
            AdRequest.Builder(interstitialId).build(),
            object : AdLoadCallback<InterstitialAd> {
                override fun onAdLoaded(ad: InterstitialAd) {
                    main.post { interstitial.onLoaded(ad); log("loaded", "interstitial"); advanceSplash() }
                }
                override fun onAdFailedToLoad(adError: LoadAdError) {
                    main.post { interstitial.onFailed(); log("load_failed", "interstitial"); onSplashLoadFailed(isAppOpen = false) }
                }
            },
        )
    }

    private fun showInterstitial(activity: Activity, onContinue: () -> Unit) {
        val ad = if (isShowingFullScreen || activity.isFinishing) null else interstitial.take()
        if (ad == null) {
            // Not ready: try again on the next action instead of skipping the slot.
            actionCount--
            log("show_miss", "interstitial")
            preloadInterstitial()
            onContinue()
            return
        }
        presentInterstitial(activity, ad, onContinue)
    }

    /**
     * Shows an interstitial only if one is already waiting, such as one that missed the splash timeout.
     * Never makes a request. Call it at a natural break (opening a tool, leaving a screen).
     * onContinue always runs. If an ad shows, the onUserAction counter starts again from 0.
     */
    fun showInterstitialIfReady(activity: Activity, onContinue: () -> Unit) {
        val blocked = !canRequest() || isShowingFullScreen || activity.isFinishing
        val ad = if (blocked) null else interstitial.take()
        if (ad == null) { onContinue(); return }
        actionCount = 0
        presentInterstitial(activity, ad, onContinue)
    }

    private fun presentInterstitial(activity: Activity, ad: InterstitialAd, onClosed: () -> Unit) {
        isShowingFullScreen = true
        ad.adEventCallback = object : InterstitialAdEventCallback {
            override fun onAdImpression() {
                main.post { log("shown", "interstitial") }
            }
            override fun onAdDismissedFullScreenContent() {
                main.post { isShowingFullScreen = false; onClosed() }
            }
            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                main.post { isShowingFullScreen = false; log("show_failed", "interstitial"); onClosed() }
            }
        }
        ad.show(activity)
    }

    // ================= 3. REWARDED =================

    /** Call when the reward button becomes visible on screen (not at app start). */
    fun preloadRewarded() {
        if (!canRequest() || !rewarded.shouldLoad()) return
        log("requested", "rewarded")
        RewardedAd.load(
            AdRequest.Builder(rewardedId).build(),
            object : AdLoadCallback<RewardedAd> {
                override fun onAdLoaded(ad: RewardedAd) {
                    main.post { rewarded.onLoaded(ad); log("loaded", "rewarded") }
                }
                override fun onAdFailedToLoad(adError: LoadAdError) {
                    main.post { rewarded.onFailed(); log("load_failed", "rewarded") }
                }
            },
        )
    }

    fun isRewardedReady() = rewarded.isReady()

    /** onResult(true) = user earned the reward. */
    fun showRewarded(activity: Activity, onResult: (earned: Boolean) -> Unit) {
        val ad = if (isShowingFullScreen) null else rewarded.take()
        if (ad == null) {
            log("show_miss", "rewarded")
            preloadRewarded()
            onResult(false)
            return
        }
        var earned = false
        isShowingFullScreen = true
        ad.adEventCallback = object : RewardedAdEventCallback {
            override fun onAdImpression() {
                main.post { log("shown", "rewarded") }
            }
            override fun onAdDismissedFullScreenContent() {
                main.post { isShowingFullScreen = false; onResult(earned) }
            }
            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                main.post { isShowingFullScreen = false; log("show_failed", "rewarded"); onResult(false) }
            }
        }
        ad.show(activity) { _ -> main.post { earned = true } }
    }

    // ================= 4. APP OPEN (load in background, show in foreground) =================

    private fun loadAppOpen() {
        if (!canRequest() || !appOpenEnabled || !appOpen.shouldLoad()) return
        log("requested", "app_open")
        AppOpenAd.load(
            AdRequest.Builder(appOpenId).build(),
            object : AdLoadCallback<AppOpenAd> {
                override fun onAdLoaded(ad: AppOpenAd) {
                    main.post { appOpen.onLoaded(ad); log("loaded", "app_open"); advanceSplash() }
                }
                override fun onAdFailedToLoad(adError: LoadAdError) {
                    main.post { appOpen.onFailed(); log("load_failed", "app_open"); onSplashLoadFailed(isAppOpen = true) }
                }
            },
        )
    }

    private fun showAppOpen() {
        if (splash?.activity?.isDestroyed == false) return // the splash screen decides what to show
        if (skipNextAppOpen) { skipNextAppOpen = false; return }
        val activity = currentActivity ?: return
        if (!canRequest() || !appOpenEnabled || isShowingFullScreen) return
        val ad = appOpen.take() ?: return
        presentAppOpen(activity, ad) {}
    }

    private fun presentAppOpen(activity: Activity, ad: AppOpenAd, onClosed: () -> Unit) {
        isShowingFullScreen = true
        ad.adEventCallback = object : AppOpenAdEventCallback {
            override fun onAdImpression() {
                main.post { log("shown", "app_open") }
            }
            override fun onAdDismissedFullScreenContent() {
                main.post { isShowingFullScreen = false; onClosed() }
            }
            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                main.post { isShowingFullScreen = false; log("show_failed", "app_open"); onClosed() }
            }
        }
        ad.show(activity)
    }

    private val appLifecycle = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            showAppOpen() // app came to foreground
        }
        override fun onResume(owner: LifecycleOwner) {
            advanceSplash() // anything the splash held back while in the background
        }
        override fun onStop(owner: LifecycleOwner) {
            if (!isShowingFullScreen) loadAppOpen() // app went to background
        }
    }

    // ================= 5. SPLASH (App Open or interstitial, with or without banner) =================

    /**
     * Call from your splash Activity's onCreate. Runs consent + init, loads the ad and shows it.
     *
     * [onNext] runs exactly once: after the ad closes, as soon as the load fails, or after
     * [timeoutMillis]. Open your next screen and finish() the splash in it.
     * It never runs if the user leaves the splash with Back.
     *
     * If the ad arrives after the timeout it is kept, not discarded:
     *  - App Open: shown the next time the app comes to the foreground (valid for 4 hours)
     *  - Interstitial: shown by showInterstitialIfReady() or onUserAction() (valid for 1 hour)
     *
     * The timeout does not run out while the consent form is on screen.
     * Returns the banner for the *_WITH_BANNER variants. Destroy it in onDestroy.
     */
    fun showSplashAd(
        activity: Activity,
        variant: SplashVariant,
        bannerContainer: ViewGroup? = null,
        timeoutMillis: Long = 8_000L,
        onNext: () -> Unit,
    ): AdView? {
        val old = splash
        // Screen rotated: continue the same splash, with its original timeout and ad.
        val isSameSplash = old != null && !old.activity.isFinishing && old.activity.javaClass == activity.javaClass
        val s: Splash
        if (old != null && isSameSplash) {
            s = old
            s.activity = activity
            s.onNext = onNext
        } else {
            old?.let { endSplash(it) }
            s = Splash(activity, variant, timeoutMillis, onNext)
            splash = s
            main.postDelayed(s.onTimeout, timeoutMillis)
        }
        s.bannerContainer = bannerContainer

        start(activity)
        if (initialized) loadSplashAd() // app was still in memory

        bannerContainer?.visibility = View.GONE
        val banner = if (s.variant.hasBanner && bannerContainer != null) showBanner(activity, bannerContainer) else null
        main.post { advanceSplash() }
        return banner
    }

    private class Splash(
        var activity: Activity,
        val variant: SplashVariant,
        val timeoutMillis: Long,
        var onNext: () -> Unit,
    ) {
        var bannerContainer: ViewGroup? = null
        var showing = false
        var goNext = false // timed out, failed, or the ad was closed
        val onTimeout = Runnable { goNext = true; advanceSplash() }
    }

    private fun loadSplashAd() {
        val s = splash ?: return
        // Both loaders do nothing if an ad is already loading or waiting.
        if (!s.variant.isAppOpen) preloadInterstitial()
        else if (appOpenEnabled) loadAppOpen()
        else s.goNext = true
        main.post { advanceSplash() }
    }

    /** The only place that shows the splash ad or leaves the splash. Safe to call at any time. */
    private fun advanceSplash() {
        val s = splash ?: return
        if (s.activity.isFinishing) { endSplash(s); return } // user pressed Back
        val appResumed = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (s.showing || s.activity.isDestroyed || !appResumed) return // continues from onResume

        if (s.goNext || !adsEnabled || isPremium) {
            // The consent form is a dialog on top of the splash. Don't close the screen under it.
            if (consentFormPending && !s.activity.hasWindowFocus()) return
            endSplash(s) // before onNext, so it can never run twice
            s.onNext()
            return
        }
        if (consentFormPending || isShowingFullScreen) return

        val onClosed = { onSplashAdClosed(s) }
        if (s.variant.isAppOpen) {
            val ad = appOpen.take() ?: return
            s.showing = true
            s.bannerContainer?.removeAllViews() // App Open must not cover another ad
            presentAppOpen(s.activity, ad, onClosed)
        } else {
            val ad = interstitial.take() ?: return
            s.showing = true
            presentInterstitial(s.activity, ad, onClosed)
        }
    }

    private fun onSplashAdClosed(s: Splash) {
        s.showing = false
        s.goNext = true
        advanceSplash()
    }

    private fun onSplashLoadFailed(isAppOpen: Boolean) {
        val s = splash ?: return
        if (s.variant.isAppOpen != isAppOpen) return
        s.goNext = true // no reason to wait for the timeout
        advanceSplash()
    }

    private fun onConsentFinished(formWasShown: Boolean) {
        val s = splash ?: return
        if (!initStarted) {
            s.goNext = true // ads are not allowed, so don't wait
        } else if (formWasShown && !s.showing) {
            // Time spent reading the form doesn't count.
            s.goNext = false
            main.removeCallbacks(s.onTimeout)
            main.postDelayed(s.onTimeout, s.timeoutMillis)
            if (initialized) loadSplashAd()
        }
        advanceSplash()
    }

    private fun endSplash(s: Splash) {
        main.removeCallbacks(s.onTimeout)
        if (splash === s) splash = null
    }

    // ================= 6. BANNER (load only when screen is visible) =================

    /**
     * Call from the screen where the banner is VISIBLE (for tabs: when that tab gets selected).
     * The container stays hidden until an ad loads, so there's no empty gap.
     * Fixed sizes are centred. Use a FrameLayout that is at least as wide as the banner.
     * With [showSkeleton], a shimmering placeholder of the banner's exact size shows while it loads
     * (FrameLayout containers only). It goes away if no ad arrives within 10 seconds.
     * Call adView?.destroy() in onDestroy, and before you call this again for the same container.
     */
    fun showBanner(
        activity: Activity,
        container: ViewGroup,
        size: BannerAdSize = BannerAdSize.ADAPTIVE,
        showSkeleton: Boolean = true,
    ): AdView? {
        container.visibility = View.GONE
        if (!adsEnabled || isPremium) return null
        val adSize = size.toAdSize(activity)
        val adView = AdView(activity)
        container.removeAllViews()
        // the AdView always fills the width
        container.addView(adView, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val density = activity.resources.displayMetrics.density
        val screenWidthDp = (activity.resources.displayMetrics.widthPixels / density).toInt()
        var loaded = false
        val skeleton = if (showSkeleton && container is FrameLayout) {
            val heightDp = size.placeholderHeightDp(activity, screenWidthDp)
            BannerSkeleton.create(activity, heightDp).also {
                container.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (heightDp * density).toInt()))
                container.visibility = View.VISIBLE
            }
        } else null

        fun hideSkeleton() {
            if (skeleton?.parent === container) container.removeView(skeleton)
        }
        if (skeleton != null) {
            val width = if (size == BannerAdSize.ADAPTIVE) ViewGroup.LayoutParams.MATCH_PARENT else adSize.getWidthInPixels(activity)
            container.addView(skeleton, FrameLayout.LayoutParams(width, adSize.getHeightInPixels(activity), Gravity.CENTER_HORIZONTAL))
            container.visibility = View.VISIBLE
            main.postDelayed({
                if (!loaded && skeleton.parent === container) {
                    hideSkeleton()
                    container.visibility = View.GONE
                }
            }, 10_000L)
        }

        whenReady {
            // After one layout pass, so the container's real width is known.
            container.post {
                // Gone if destroy() was called, showBanner() ran again, or the splash removed it.
                if (adView.parent !== container) return@post
                if (!canRequest() || activity.isFinishing || activity.isDestroyed) {
                    hideSkeleton()
                    container.visibility = View.GONE
                    return@post
                }
                val innerWidthPx = container.width - container.paddingLeft - container.paddingRight
                val widthDp = if (innerWidthPx > 0) (innerWidthPx / density).toInt() else screenWidthDp
                log("requested", "banner")
                adView.loadAd(
                    BannerAdRequest.Builder(bannerId, size.toAdSize(activity, widthDp)).build(),
                object : AdLoadCallback<BannerAd> {
                    override fun onAdLoaded(ad: BannerAd) {
                        main.post {
                            loaded = true
                            hideSkeleton()
                            container.visibility = View.VISIBLE
                            log("loaded", "banner")
                        }
                    }
                    override fun onAdFailedToLoad(adError: LoadAdError) {
                        main.post {
                            if (!loaded) {
                                hideSkeleton()
                                container.visibility = View.GONE
                            }
                            log("load_failed", "banner")
                        }
                    }
                },
            )
        }}
        return adView
    }

    // ================= 7. NATIVE (one slot, with optional auto-refresh) =================

    /**
     * Shows a native ad in one of the ready-made layouts: BANNER (60dp), SMALL (90dp) or MEDIUM (300dp).
     * Refresh works as in the other showNative(). Use that one for your own layout.
     * With [showSkeleton], a shimmering copy of the layout shows until the first ad arrives.
     * Returns null when ads are off. Call destroy() on the result in onDestroy.
     */
    fun showNative(
        activity: Activity,
        container: ViewGroup,
        size: NativeAdSize = NativeAdSize.MEDIUM,
        refreshIntervalMillis: Long = 0L,
        leadTimeMillis: Long = 5_000L,
        showSkeleton: Boolean = true,
    ): NativeAdSlot? = showNative(
        activity, container, refreshIntervalMillis, leadTimeMillis,
        skeletonLayoutRes = if (showSkeleton) size.skeletonRes else 0,
    ) { ad, parent ->
        NativeAdBinder.bind(ad, parent, size)
    }

    /**
     * Shows a native ad in your own layout and, if [refreshIntervalMillis] > 0, replaces it on a timer.
     *
     * - 0 (default) = no refresh. Anything from 1 to 29999 is raised to 30 seconds.
     * - The countdown starts when the ad records its impression, not when it loads.
     * - The next ad is requested [leadTimeMillis] before the interval ends.
     * - No timer and no requests while the slot is hidden or the app is in the background.
     *
     * [skeletonLayoutRes]: your own placeholder layout, shown until the first ad arrives (0 = none).
     * Wrap its grey shapes in a NivoraShimmerLayout to make them shimmer.
     * [bind] inflates and fills your NativeAdView, calls registerNativeAd() and returns the view.
     * It runs again for every new ad. Returns null when ads are off.
     * Call destroy() on the result in onDestroy. It destroys the ads for you.
     */
    fun showNative(
        activity: Activity,
        container: ViewGroup,
        refreshIntervalMillis: Long = 0L,
        leadTimeMillis: Long = 5_000L,
        skeletonLayoutRes: Int = 0,
        bind: (ad: NativeAd, parent: ViewGroup) -> View,
    ): NativeAdSlot? {
        container.removeAllViews()
        if (!adsEnabled || isPremium) return null
        val slot = NativeAdSlot(activity, refreshIntervalMillis, leadTimeMillis, skeletonLayoutRes, bind)
        container.addView(slot)
        slot.load()
        return slot
    }

    /**
     * Loads ONE native ad and leaves the rest to you (no refresh). Most screens should use showNative().
     * Bind it with nativeAdView.registerNativeAd(ad, mediaView), and call ad.destroy() when the screen closes.
     */
    fun loadNative(activity: Activity, onFailed: () -> Unit = {}, onLoaded: (NativeAd) -> Unit) {
        if (!adsEnabled || isPremium) { onFailed(); return }
        whenReady {
            if (!canRequest() || activity.isFinishing || activity.isDestroyed) { onFailed(); return@whenReady }
            log("requested", "native")
            NativeAdLoader.load(
                NativeAdRequest.Builder(nativeId, listOf(NativeAd.NativeAdType.NATIVE)).build(),
                object : NativeAdLoaderCallback {
                    override fun onNativeAdLoaded(nativeAd: NativeAd) {
                        main.post {
                            if (activity.isFinishing || activity.isDestroyed) {
                                nativeAd.destroy()
                            } else {
                                log("loaded", "native")
                                onLoaded(nativeAd)
                            }
                        }
                    }
                    override fun onAdFailedToLoad(adError: LoadAdError) {
                        main.post { log("load_failed", "native"); onFailed() }
                    }
                },
            )
        }
    }

    // ================= HELPERS =================

    internal fun log(event: String, format: String) {
        Log.d(TAG, "$format: $event")
        onEvent?.invoke(event, format)
    }

    private val activityTracker = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) { currentActivity = activity }
        override fun onActivityResumed(activity: Activity) {
            currentActivity = activity
            // Safety net: the splash is back on top, so its ad is gone. If the SDK never
            // reported that (for example, the ad screen was killed), don't leave the user stuck.
            val s = splash
            if (s != null && s.showing && s.activity === activity) {
                main.postDelayed({
                    if (splash === s && s.showing) { isShowingFullScreen = false; onSplashAdClosed(s) }
                }, 1_000L)
            }
        }
        override fun onActivityDestroyed(activity: Activity) {
            if (currentActivity === activity) currentActivity = null
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    }

    /** Holds one ad per format, with expiry and a "loading" flag so requests never duplicate. */
    private class Slot<T>(private val maxAgeMs: Long) {
        private var ad: T? = null
        private var loadedAt = 0L
        private var loading = false

        fun isReady() = ad != null && SystemClock.elapsedRealtime() - loadedAt < maxAgeMs

        /** true = go ahead and load. false = already loading or a fresh ad is waiting. */
        fun shouldLoad(): Boolean {
            if (loading || isReady()) return false
            ad = null // drop the expired one
            loading = true
            return true
        }

        fun onLoaded(newAd: T) {
            ad = newAd
            loadedAt = SystemClock.elapsedRealtime()
            loading = false
        }

        fun onFailed() { loading = false }

        /** Returns a fresh ad (and clears the slot), or null if missing/expired. */
        fun take(): T? {
            val result = if (isReady()) ad else null
            ad = null
            return result
        }
    }
}