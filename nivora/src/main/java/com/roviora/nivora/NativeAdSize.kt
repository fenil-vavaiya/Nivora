package com.roviora.nivora

import android.os.Build
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.google.android.libraries.ads.mobile.sdk.nativead.MediaView
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView

/** Ready-made native ad layouts. Heights are in res/values/nivora_native.xml. */
enum class NativeAdSize(internal val layoutRes: Int, internal val skeletonRes: Int) {
    /** 60dp: icon, "Ad" badge, headline, button. */
    BANNER(R.layout.nivora_native_banner, R.layout.nivora_native_banner_skeleton),

    /** 90dp: as BANNER but larger, plus the star rating. */
    SMALL(R.layout.nivora_native_small, R.layout.nivora_native_small_skeleton),

    /** 300dp: as SMALL, plus body text and an image or video. */
    MEDIUM(R.layout.nivora_native_medium, R.layout.nivora_native_medium_skeleton);

    companion object {
        /** "small" -> SMALL, for Remote Config. Unknown or null -> MEDIUM. */
        fun from(key: String?): NativeAdSize =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: MEDIUM
    }
}

/** One binding for every size. A layout leaves out the views it doesn't use. */
internal object NativeAdBinder {

    fun bind(ad: NativeAd, parent: ViewGroup, size: NativeAdSize): View {
        val adView = LayoutInflater.from(parent.context).inflate(size.layoutRes, parent, false) as NativeAdView

        // In every size
        val headline = adView.findViewById<TextView>(R.id.nivora_headline)
        val cta = adView.findViewById<TextView>(R.id.nivora_cta)
        val icon = adView.findViewById<ImageView>(R.id.nivora_icon)
        // Only in some sizes
        val rating = adView.findViewById<TextView?>(R.id.nivora_rating)
        val body = adView.findViewById<TextView?>(R.id.nivora_body)
        val media = adView.findViewById<MediaView?>(R.id.nivora_media)

        headline.setTextOrHide(ad.headline)
        cta.setTextOrHide(ad.callToAction)
        body?.setTextOrHide(ad.body)
        rating?.setTextOrHide(ad.starRating?.let { adView.context.getString(R.string.nivora_rating, it.toDouble()) })

        val iconDrawable = ad.icon?.drawable
        icon.setImageDrawable(iconDrawable)
        icon.visibility = if (iconDrawable == null) View.GONE else View.VISIBLE

        headline.shrinkToFit(minDp = 11f)
        cta.shrinkToFit(minDp = 10f)
        body?.shrinkToFit(minDp = 11f)

        adView.headlineView = headline
        adView.callToActionView = cta
        adView.iconView = icon
        if (rating != null) adView.starRatingView = rating
        if (body != null) adView.bodyView = body
        adView.registerNativeAd(ad, media) // always last
        return adView
    }

    private fun TextView.setTextOrHide(value: String?) {
        text = value
        visibility = if (value.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    /**
     * The layouts have fixed heights, so long text, narrow screens and large system fonts
     * must shrink the text instead of cutting it. The XML text size is the maximum.
     */
    private fun TextView.shrinkToFit(minDp: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val min = (minDp * resources.displayMetrics.density).toInt()
            val max = textSize.toInt()
            // Android throws if max <= min, which a small system font can cause.
            if (max > min) setAutoSizeTextTypeUniformWithConfiguration(min, max, 1, TypedValue.COMPLEX_UNIT_PX)
        } else {
            // Android 7 can't auto-size, so ignore the system font scale there.
            setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize / resources.configuration.fontScale)
        }
    }
}
