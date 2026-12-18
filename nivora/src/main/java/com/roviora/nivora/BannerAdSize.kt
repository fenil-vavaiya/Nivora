package com.roviora.nivora

import android.content.Context
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize

/**
 * Banner ad sizes. The names match [NativeAdSize], but the dimensions are Google's fixed ones.
 * Other heights are not possible for banner ads.
 */
enum class BannerAdSize(internal val maxHeightDp: Int) {
    /** Height chosen by Google (50 to 150dp). Made to sit at the top or bottom of a screen. */
    ADAPTIVE(0),
    /** Up to 50dp tall. */
    BANNER(50),
    /** Up to 100dp tall. */
    SMALL(100),
    /** Up to 250dp tall. Put it inside scrolling content, not fixed to the screen edge. */
    MEDIUM(250);

    internal fun toAdSize(context: Context, widthDp: Int): AdSize =
        if (this == ADAPTIVE) AdSize.getLargeAnchoredAdaptiveBannerAdSize(context, widthDp)
        else AdSize.getInlineAdaptiveBannerAdSize(widthDp, maxHeightDp)

    /** Height to keep free while it loads. Inline banners can come back shorter than this. */
    internal fun placeholderHeightDp(context: Context, widthDp: Int): Int =
        if (this == ADAPTIVE) toAdSize(context, widthDp).height else maxHeightDp

    companion object {
        fun from(key: String?): BannerAdSize =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: ADAPTIVE
    }
}