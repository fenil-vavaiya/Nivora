package com.roviora.nivora.demo

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.roviora.nivora.AdsManager

class SplashActivity : AppCompatActivity() {

    private var bannerView: AdView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_splash)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.splashRoot)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // Demo: the variant is picked on the main screen. In a real app, read it from Remote Config.
        val key = getSharedPreferences("demo", MODE_PRIVATE).getString("splash_variant", null)

        bannerView = AdsManager.showSplashAd(
            activity = this,
            variant = AdsManager.SplashVariant.from(key),
            bannerContainer = findViewById(R.id.splashBannerContainer),
        ) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }

    override fun onDestroy() {
        bannerView?.destroy()
        super.onDestroy()
    }
}