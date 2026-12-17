package com.unity3d.player;

import android.os.Bundle;
import androidx.activity.ComponentActivity;

/** Minimal base activity used when the optional private Unity module is not present. */
public class UnityPlayerActivity extends ComponentActivity {
    protected UnityPlayer mUnityPlayer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mUnityPlayer = new UnityPlayer(this);
    }
}
