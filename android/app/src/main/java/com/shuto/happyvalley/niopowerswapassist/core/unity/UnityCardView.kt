package com.shuto.happyvalley.niopowerswapassist.core.unity

import android.content.Context
import android.view.MotionEvent
import android.view.ViewGroup

/**
 * Reuses the UnityPlayer created by MainActivity (which must extend
 * UnityPlayerActivity) as the background of the Compose vehicle card.
 * The Activity owns the player lifecycle; this view only moves the surface
 * between the Activity root and the card.
 */
class UnityCardView(context: Context) : ViewGroup(context) {
    private var player: com.unity3d.player.UnityPlayer? = null

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        clipChildren = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val unity = UnityPlayerHolder.player ?: return
        player = unity
        UnityPlayerHolder.onViewAttached()
        (unity.parent as? ViewGroup)?.removeView(unity)
        // Force a fresh surface when moving from the 1x1 preload host into
        // the card; otherwise the first preloaded frame can stay blank.
        unity.onPause()
        addView(unity, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        unity.requestFocus()
        unity.onResume()
    }


    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                parent?.requestDisallowInterceptTouchEvent(false)
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            getChildAt(i).layout(0, 0, r - l, b - t)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        val unity = player
        if (unity != null) {
            if (unity.parent === this) removeView(unity)
            if (UnityPlayerHolder.onViewDetached()) unity.onPause()
        }
        player = null
    }
}
