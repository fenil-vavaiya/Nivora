package com.roviora.nivora

import android.content.Context
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize

/**
 * Banner ad sizes. The names match [NativeAdSize], but the dimensions are Google's fixed ones.
 * Other heights are not possible for banner ads.
 */
enum class BannerAdSize(internal val widthDp: Int) {
    /** Full screen width. Google picks the height for the device. */
    ADAPTIVE(0),

    /** 320 x 50dp. Google's BANNER. */
    BANNER(320),

    /** 320 x 100dp. Google's LARGE_BANNER. */
    SMALL(320),

    /** 300 x 250dp. Google's MEDIUM_RECTANGLE. */
    MEDIUM(300);

    /** A fixed banner that is wider than the screen would not show at all, so use ADAPTIVE there. */
    internal fun toAdSize(context: Context): AdSize {
        val dm = context.resources.displayMetrics
        val screenWidthDp = (dm.widthPixels / dm.density).toInt()
        return when (if (widthDp > screenWidthDp) ADAPTIVE else this) {
            ADAPTIVE -> AdSize.getLargeAnchoredAdaptiveBannerAdSize(context, screenWidthDp)
            BANNER -> AdSize.BANNER
            SMALL -> AdSize.LARGE_BANNER
            MEDIUM -> AdSize.MEDIUM_RECTANGLE
        }
    }

    companion object {
        /** "small" -> SMALL, for Remote Config. Unknown or null -> ADAPTIVE. */
        fun from(key: String?): BannerAdSize =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: ADAPTIVE
    }
}
