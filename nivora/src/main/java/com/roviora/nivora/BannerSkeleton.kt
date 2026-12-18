package com.roviora.nivora

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/** Placeholder with the banner's exact size: a row for short banners, a card for 300 x 250. */
internal object BannerSkeleton {

    private const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT

    fun create(context: Context, heightDp: Int): View {
        val d = context.resources.displayMetrics.density
        fun px(dp: Int) = (dp * d).toInt()
        fun bone(w: Int, h: Int, weight: Float = 0f) = View(context).apply {
            setBackgroundResource(R.drawable.nivora_skeleton_bone)
            layoutParams = LinearLayout.LayoutParams(w, h, weight)
        }
        /** A bar [fraction] of the available width wide. */
        fun bar(fraction: Float, hDp: Int, topDp: Int = 0) = LinearLayout(context).apply {
            weightSum = 1f
            addView(bone(0, px(hDp), fraction))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, px(hDp)).apply { topMargin = px(topDp) }
        }

        val content = LinearLayout(context).apply { setPadding(px(8), px(8), px(8), px(8)) }
        if (heightDp >= 200) {
            content.orientation = LinearLayout.VERTICAL
            content.addView(bone(MATCH_PARENT, 0, 1f))
            val footer = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, px(32)).apply { topMargin = px(8) }
            }
            footer.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)
                gravity = Gravity.CENTER_VERTICAL
                addView(bar(0.9f, 10))
                addView(bar(0.6f, 10, topDp = 6))
            })
            footer.addView(bone(px(80), px(32)).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = px(12)
            })
            content.addView(footer)
        } else {
            content.orientation = LinearLayout.HORIZONTAL
            content.gravity = Gravity.CENTER_VERTICAL
            val inner = (heightDp - 16).coerceAtLeast(8)
            content.addView(bone(px(inner.coerceAtMost(64)), px(inner.coerceAtMost(64))))
            content.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply {
                    marginStart = px(8)
                    marginEnd = px(8)
                }
                addView(bar(0.9f, 10))
                if (inner >= 26) addView(bar(0.6f, 10, topDp = 6))
            })
            content.addView(bone(px(72), px(inner.coerceAtMost(32))))
        }
        return NivoraShimmerLayout(context).apply { addView(content, MATCH_PARENT, MATCH_PARENT) }
    }
}
