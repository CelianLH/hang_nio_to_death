package com.unity3d.player;

import android.content.Context;
import android.widget.FrameLayout;

/** No-op compile/runtime fallback used only when the private Unity build is absent. */
public class UnityPlayer extends FrameLayout {
    public UnityPlayer(Context context) {
        super(context);
    }

    public void onResume() {}
    public void onPause() {}
    public void onStart() {}
    public void onStop() {}
}
