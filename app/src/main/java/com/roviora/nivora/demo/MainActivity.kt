package com.roviora.nivora.demo

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.roviora.nivora.AdsManager
import com.roviora.nivora.BannerAdSize
import com.roviora.nivora.NativeAdSize
import com.roviora.nivora.NativeAdSlot

class MainActivity : AppCompatActivity() {

    private var bannerView: AdView? = null
    private var bannerSize = BannerAdSize.ADAPTIVE
    private var nativeSlot: NativeAdSlot? = null
    private var nativeSize = NativeAdSize.MEDIUM
    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        logView = findViewById(R.id.logView)

        // ---- Every ad event shows up on screen (and in Logcat with tag "AdsManager") ----
        AdsManager.onEvent = { event, format -> log("$format → $event") }

        // ---- Test config: interstitial on every 3rd tap ----
        AdsManager.interstitialEvery = 3
        // The splash already called this. Again here, in case its timeout came before consent finished.
        AdsManager.start(this)

        // ---- 1. Interstitial: tap 2 = load, tap 3 = show ----
        var taps = 0
        findViewById<Button>(R.id.btnAction).setOnClickListener {
            taps++
            AdsManager.onUserAction(this) { log("Action #$taps done (continue)") }
        }

        // ---- 2. Interstitial left over from the splash (never makes a request) ----
        findViewById<Button>(R.id.btnCached).setOnClickListener {
            AdsManager.showInterstitialIfReady(this) { log("Cached interstitial: continue") }
        }

        // ---- 3. Rewarded: the button is on screen, so preload now ----
        // (preload only runs after the SDK is ready; it is also retried when you tap Show)
        findViewById<View>(R.id.main).postDelayed({ AdsManager.preloadRewarded() }, 3000)
        findViewById<Button>(R.id.btnRewarded).setOnClickListener {
            AdsManager.showRewarded(this) { earned ->
                log(if (earned) "REWARD EARNED ✅" else "No reward (closed early or ad not ready)")
            }
        }

        // ---- 4. Native, refreshed 35 seconds after each impression ----
        findViewById<Button>(R.id.btnNative).setOnClickListener {
            nativeSlot?.destroy()
            nativeSlot = AdsManager.showNative(
                activity = this,
                container = findViewById<FrameLayout>(R.id.nativeContainer),
                size = nativeSize,
                refreshIntervalMillis = 10_000L,
            )
        }
        val sizeButton = findViewById<Button>(R.id.btnNativeSize)
        sizeButton.text = "Size: ${nativeSize.name}"
        sizeButton.setOnClickListener {
            val all = NativeAdSize.entries
            nativeSize = all[(nativeSize.ordinal + 1) % all.size]
            sizeButton.text = "Size: ${nativeSize.name}"
        }

        // ---- 5. Banner (visible on this screen, so load it here) ----
        showBanner()
        findViewById<Button>(R.id.btnBannerSize).setOnClickListener {
            val all = BannerAdSize.entries
            bannerSize = all[(bannerSize.ordinal + 1) % all.size]
            showBanner()
        }

        // ---- 6. Splash: tap to change the variant, then close the app fully and open it again ----
        setUpSplashVariantButton()

        // ---- 7. App Open: press Home, wait ~5 sec, open the app again ----
        log("Ready. App Open test: Home → wait 5 sec → reopen the app")
    }

    private fun showBanner() {
        findViewById<Button>(R.id.btnBannerSize).text = "Banner size: ${bannerSize.name}"
        bannerView?.destroy()
        bannerView = AdsManager.showBanner(this, findViewById<FrameLayout>(R.id.bannerContainer), bannerSize)
    }

    private fun setUpSplashVariantButton() {
        val prefs = getSharedPreferences("demo", MODE_PRIVATE)
        val button = findViewById<Button>(R.id.btnSplashVariant)
        var variant = AdsManager.SplashVariant.from(prefs.getString("splash_variant", null))
        button.text = "Splash: ${variant.name}"
        button.setOnClickListener {
            val all = AdsManager.SplashVariant.entries
            variant = all[(variant.ordinal + 1) % all.size]
            prefs.edit().putString("splash_variant", variant.name).apply()
            button.text = "Splash: ${variant.name}"
        }
    }

    private fun log(msg: String) {
        logView.append("$msg\n")
    }

    override fun onDestroy() {
        bannerView?.destroy()
        nativeSlot?.destroy()
        super.onDestroy()
    }
}
