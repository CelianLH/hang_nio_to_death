package com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.media3.common.util.UnstableApi;
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.rtmp.RtmpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.flv.FlvExtractor;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;

/**
 * 车外实况播放页。
 *
 * <p>完整链路：
 * <pre>
 *   turn_on_remote_video(identity_digest)  →  轮询 command/{id}/ms
 *     → data.additionalInfo.remote_video_info{url(rtmp), session_id, ts}
 *     → E2EE 派生 AES key/iv  →  RTMP + FLV tag 解密  →  Media3 播放
 * </pre>
 *
 * <p>播放时长：与官方 RemoteVideoLiveActivity 一致，**不设任何时长上限**，
 * 只要用户不退出就一直播。唯一的自动动作是官方的追帧自愈：
 * 落后直播点 &gt; 40s 重连到最新，缓冲超前 &gt; 5s 用 2 倍速追赶。
 *
 * <p>界面：沉浸式全屏（隐藏状态栏/导航栏），控件层默认 3.2 秒后自动淡出、
 * 点画面任意处再唤出；横屏时控件贴边悬浮、竖屏时按视频真实显示区域把控件
 * 压到画面外的黑边上，任何时候都不遮住视频内容。
 */
@UnstableApi
public class RemoteVideoActivity extends ComponentActivity {

    private static volatile NioDirectConfig pendingConfig;

    /** Starts the official remote-video session without putting the token in an Intent. */
    public static void start(Context context, NioDirectConfig config) {
        pendingConfig = config;
        context.startActivity(new Intent(context, RemoteVideoActivity.class));
    }

    private static final String TAG = "NioKey/RV";
    private static final String[] SCENES = {"前视", "后视", "左视", "右视"};
    private static final String[] RESOLUTIONS = {"标清", "高清"};

    /** 控件在无操作后自动淡出的时间。 */
    private static final long CONTROLS_IDLE_MS = 3200L;

    /** 调试开关：只抓原始流，不播放。 */
    private static final boolean DEBUG_DUMP = false;
    /** 调试开关：正常播放的同时把上游原始流落盘（<8MB）。 */
    private static final boolean DEBUG_SAVE_STREAM = false;

    private Prefs prefs;
    private NioApi api;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private FrameLayout root;
    private PlayerView playerView;
    private ExoPlayer player;
    private FrameLayout controls;
    private LinearLayout topBar, bottomBar, sceneRow, resRow, mirrorRow, overlay, overlayButtons;
    private TextView titleView, hintView, bufferHintView, toastView;
    private ProgressBar spinner;

    private String commandId;
    private int scene = 0;
    private int resolution = 0;

    private String streamUrl;
    private E2ee.Keys keys;
    private AesFlvDataSource lastSource;

    /** 调试：本地回放已抓下来的加密 FLV（只对 debuggable 包生效，正式包忽略）。 */
    private boolean localMode;
    private String localPath;
    private String localSid;
    private long localTs;

    private boolean sessionOver;      // 已 endSession，避免重复关流
    private boolean playerReady;
    private boolean controlsVisible = true;
    private boolean userLockedOrientation;

    private int insetTop, insetBottom, insetLeft, insetRight;
    private int videoW, videoH;       // 视频真实尺寸，用于算显示区域

    // ---- 以下常量与逻辑全部照搬官方 RemoteVideoLiveActivity ----
    /** 官方 HANDLER_MSG_TICK 的重发间隔。 */
    private static final long TICK_MS = 1300L;
    /** 官方 VIDEO_SYNC_FAST：缓冲超前这么多就 2 倍速追帧。 */
    private static final long SYNC_FAST_MS = 5000L;
    /** 官方 VIDEO_SYNC_REPLAY_VALVE：落后直播点超过这个值就重连追到最新。 */
    private static final long SYNC_REPLAY_MS = 40000L;
    /** 官方：进入页面 10s 后仍在缓冲，提示用户降清晰度。 */
    private static final long BUFFER_HINT_AFTER_MS = 10000L;

    private long trackElapsed = -1L;   // 官方 videoTrackElapsed
    private long videoCurPos = 0L;     // 官方 videoCurPosition
    private long videoRealPos = 0L;    // 官方 videoRealPosition
    private long videoInitialDiff = -1L;// 官方 videoInitialDiff
    private long playStartedAt;
    private boolean bufferHintShown;
    private int replayCount;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        NioDirectConfig current = pendingConfig;
        prefs = current != null ? new Prefs(current) : new Prefs(this);
        api = new NioApi(prefs);
        Tls.init(this);   // 4430 车控网关强制 mTLS，必须先装客户端证书
        readLocalIntent();
        buildUi();
        applyImmersive();
        if (localMode) startLocal();
        else startSession();
    }

    /** 调试入口：am start -n .../.RemoteVideoActivity --es flv_path /sdcard/x.flv --es sid .. --el ts .. */
    private void readLocalIntent() {
        if (getIntent() == null) return;
        String p = getIntent().getStringExtra("flv_path");
        if (p == null || p.isEmpty()) return;
        boolean debuggable =
                (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (!debuggable) {
            Log.w(TAG, "正式包忽略本地回放参数");
            return;
        }
        localPath = p;
        localSid = getIntent().getStringExtra("sid");
        localTs = getIntent().getLongExtra("ts", 0L);
        localMode = localSid != null && localTs > 0;
        if (!localMode) Log.w(TAG, "本地回放缺少 sid/ts，退回正常流程");
    }

    private void startLocal() {
        Log.d(TAG, "本地回放 " + localPath + " sid=" + localSid + " ts=" + localTs);
        showOverlay("本地回放调试…", true);
        try {
            keys = E2ee.derive(localTs, localSid);
        } catch (Exception e) {
            fail("会话密钥派生失败：" + e.getMessage());
            return;
        }
        titleView.setText("本地回放调试");
        hideOverlay();
        play(android.net.Uri.fromFile(new java.io.File(localPath)).toString());
    }

    // ---------------- UI ----------------

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView text(String s, float sp, int color, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", style));
        t.setIncludeFontPadding(false);
        return t;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFFF2F7FC);

        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setBackgroundColor(Color.BLACK);
        playerView.setResizeMode(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT);
        root.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        playerView.setOnClickListener(v -> toggleControls());

        controls = new FrameLayout(this);
        root.addView(controls, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // New dark HUD top bar: guard identity + back + orientation.
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(12), dp(12), dp(16));
        topBar.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xEEF8FBFF, 0x00F8FBFF}));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView guardTitle = text("守卫", 16f, 0xFF172A3E, Typeface.BOLD);
        titleCol.addView(guardTitle);
        titleView = text("车外实况 · 前视", 9.5f, 0xFF6F8396, Typeface.NORMAL);
        titleView.setLetterSpacing(0.06f);
        titleCol.addView(titleView);
        topBar.addView(titleCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout back = guardRound(GuardIconView.BACK, "返回", this::finish);
        topBar.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
        FrameLayout rotate = guardRound(GuardIconView.ROTATE, "横竖屏切换", this::toggleOrientation);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(40), dp(40));
        rlp.leftMargin = dp(8);
        topBar.addView(rotate, rlp);

        controls.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Buffer hint, same dark glass language.
        bufferHintView = text("网络较慢，缓冲中… 点此切换标清", 12f, 0xFF172A3E, Typeface.NORMAL);
        bufferHintView.setGravity(Gravity.CENTER);
        GradientDrawable hg = new GradientDrawable();
        hg.setColor(0xF2FFFFFF);
        hg.setStroke(dp(1), 0x337397B8);
        hg.setCornerRadius(dp(20));
        bufferHintView.setBackground(hg);
        bufferHintView.setPadding(dp(14), dp(9), dp(14), dp(9));
        bufferHintView.setVisibility(View.GONE);
        bufferHintView.setOnClickListener(v -> {
            bufferHintView.setVisibility(View.GONE);
            switchResolution(0);
        });
        controls.addView(bufferHintView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        // New guard control dock: glass card with icon+text controls.
        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable dockBg = new GradientDrawable();
        dockBg.setColor(0xF2FFFFFF);
        dockBg.setStroke(dp(1), 0x337397B8);
        dockBg.setCornerRadius(dp(24));
        bottomBar.setBackground(dockBg);
        bottomBar.setElevation(dp(8));

        bottomBar.addView(sectionLabel("视角 CAMERA"));
        sceneRow = new LinearLayout(this);
        sceneRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.addView(sceneRow);

        bottomBar.addView(spacer(dp(9)));
        bottomBar.addView(sectionLabel("后视镜 MIRROR"));
        mirrorRow = new LinearLayout(this);
        mirrorRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.addView(mirrorRow);

        bottomBar.addView(spacer(dp(9)));
        bottomBar.addView(sectionLabel("画质 QUALITY"));
        resRow = new LinearLayout(this);
        resRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.addView(resRow);

        controls.addView(bottomBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        // Loading / error overlay.
        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setPadding(dp(24), dp(24), dp(24), dp(24));

        spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(34), dp(34));
        plp.bottomMargin = dp(14);
        overlay.addView(spinner, plp);

        hintView = text("正在唤醒车外摄像头…", 14, 0xFFEDEDED, Typeface.NORMAL);
        hintView.setGravity(Gravity.CENTER);
        overlay.addView(hintView);

        overlayButtons = new LinearLayout(this);
        overlayButtons.setOrientation(LinearLayout.HORIZONTAL);
        overlayButtons.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(18);
        overlay.addView(overlayButtons, blp);

        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        overlay.setVisibility(View.GONE);

        // In-app toast host (never android.widget.Toast, so it cannot leak
        // outside the app window). Consecutive calls replace and reset 3s.
        toastView = text("", 12f, 0xFF172A3E, Typeface.NORMAL);
        toastView.setGravity(Gravity.CENTER);
        GradientDrawable toastBg = new GradientDrawable();
        toastBg.setColor(0xF2FFFFFF);
        toastBg.setStroke(dp(1), 0x337397B8);
        toastBg.setCornerRadius(dp(22));
        toastView.setBackground(toastBg);
        toastView.setPadding(dp(16), dp(10), dp(16), dp(10));
        toastView.setElevation(dp(10f));
        toastView.setVisibility(View.GONE);
        FrameLayout.LayoutParams toastLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        toastLp.bottomMargin = dp(134);
        root.addView(toastView, toastLp);

        root.setOnClickListener(v -> toggleControls());
        root.addOnLayoutChangeListener((v, l, t, r, bo, ol, ot, or, ob) -> relayout());

        setContentView(root);
        refreshChips();
    }

    private TextView sectionLabel(String label) {
        TextView t = text(label, 9f, 0xFF6F8396, Typeface.BOLD);
        t.setLetterSpacing(0.05f);
        return t;
    }

    private FrameLayout guardRound(int iconKind, String desc, Runnable onClick) {
        FrameLayout box = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE6FFFFFF);
        bg.setStroke(dp(1), 0x337397B8);
        bg.setShape(GradientDrawable.OVAL);
        box.setBackground(bg);
        GuardIconView icon = new GuardIconView(this, iconKind, 0xFF3D70B8);
        box.addView(icon, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        box.setContentDescription(desc);
        box.setOnClickListener(v -> onClick.run());
        return box;
    }

    private LinearLayout guardControl(String label, String sub, int iconKind, boolean active, Runnable onClick) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(dp(3), dp(8), dp(3), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(active ? 0xFFEAF3FF : 0xCCFFFFFF);
        bg.setStroke(dp(1), active ? 0x663D70B8 : 0x337397B8);
        bg.setCornerRadius(dp(18));
        item.setBackground(bg);
        item.setElevation(dp(2));

        FrameLayout iconWrap = new FrameLayout(this);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setColor(active ? 0xFFDCEBFF : 0xFFE5F0FF);
        iconBg.setCornerRadius(dp(14));
        iconWrap.setBackground(iconBg);
        GuardIconView icon = new GuardIconView(this, iconKind, 0xFF3D70B8);
        iconWrap.addView(icon, new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER));
        item.addView(iconWrap, new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView title = text(label, 10.5f, 0xFF172A3E, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(4);
        item.addView(title, tlp);
        TextView small = text(sub, 7f, 0xFF98A9B9, Typeface.NORMAL);
        small.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(1);
        item.addView(small, slp);
        item.setContentDescription(label);
        item.setOnClickListener(v -> onClick.run());
        return item;
    }

    private LinearLayout guardMirror(String label, String sub, int iconKind, Runnable onClick) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(9), dp(8), dp(9), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCCFFFFFF);
        bg.setStroke(dp(1), 0x337397B8);
        bg.setCornerRadius(dp(15));
        item.setBackground(bg);

        GuardIconView icon = new GuardIconView(this, iconKind, 0xFF3D70B8);
        item.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp.leftMargin = dp(8);
        TextView title = text(label, 9f, 0xFF172A3E, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.addView(title);
        TextView small = text(sub, 6.5f, 0xFF98A9B9, Typeface.NORMAL);
        words.addView(small);
        item.addView(words, wlp);
        item.setContentDescription(label);
        item.setOnClickListener(v -> onClick.run());
        return item;
    }

    private View spacer(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, h));
        return v;
    }

    private TextView chip(String s, boolean on) {
        TextView t = text(s, 12.5f, on ? 0xFFFFFFFF : 0xFF172A3E,
                on ? Typeface.BOLD : Typeface.NORMAL);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? 0xFF3D70B8 : 0xE6FFFFFF);
        g.setStroke(dp(1), on ? 0x003D70B8 : 0x337397B8);
        g.setCornerRadius(dp(20));
        t.setBackground(g);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        return t;
    }

    private void refreshChips() {
        sceneRow.removeAllViews();
        String[] subs = {"FRONT", "REAR", "LEFT", "RIGHT"};
        int[] icons = {GuardIconView.FRONT, GuardIconView.REAR, GuardIconView.LEFT, GuardIconView.RIGHT};
        for (int i = 0; i < SCENES.length; i++) {
            final int idx = i;
            LinearLayout c = guardControl(SCENES[i], subs[i], icons[i], scene == i,
                    () -> switchScene(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(6);
            sceneRow.addView(c, lp);
        }

        mirrorRow.removeAllViews();
        LinearLayout expand = guardMirror("展开后视镜", "EXPAND MIRRORS", GuardIconView.MIRROR_EXPAND,
                () -> sendMirror("stretch_rearview_mirror", "后视镜展开"));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mirrorRow.addView(expand, elp);
        LinearLayout fold = guardMirror("折叠后视镜", "FOLD MIRRORS", GuardIconView.MIRROR_FOLD,
                () -> sendMirror("shrink_rearview_mirror", "后视镜折叠"));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        flp.leftMargin = dp(6);
        mirrorRow.addView(fold, flp);

        resRow.removeAllViews();
        int[] qIcons = {GuardIconView.QUALITY_SD, GuardIconView.QUALITY_HD};
        for (int i = 0; i < RESOLUTIONS.length; i++) {
            final int idx = i;
            LinearLayout c = guardControl(RESOLUTIONS[i], "", qIcons[i], resolution == i,
                    () -> switchResolution(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(6);
            resRow.addView(c, lp);
        }
    }

    // ---------------- 控件显隐 / 全屏 ----------------

    private void applyImmersive() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat c =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (c != null) {
            c.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsetsCompat.Type.systemBars());
        }
        if (root != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
                androidx.core.graphics.Insets cut =
                        insets.getInsets(WindowInsetsCompat.Type.displayCutout());
                int t = Math.max(cut.top, 0);
                int bo = Math.max(cut.bottom, 0);
                int l = Math.max(cut.left, 0);
                int r = Math.max(cut.right, 0);
                if (t != insetTop || bo != insetBottom || l != insetLeft || r != insetRight) {
                    insetTop = t;
                    insetBottom = bo;
                    insetLeft = l;
                    insetRight = r;
                    // 横屏时挖孔在侧边：让整层控件避开，返回键/旋转键不会被遮住
                    if (controls != null) controls.setPadding(insetLeft, 0, insetRight, 0);
                    relayout();
                }
                return WindowInsetsCompat.CONSUMED;
            });
            androidx.core.view.ViewCompat.requestApplyInsets(root);
        }
    }

    /**
     * 按视频真实宽高比算出画面显示区域，把顶栏/底栏压到画面外的黑边上；
     * 黑边不够时（横屏满屏）贴边悬浮，此时靠自动淡出保证不挡内容。
     */
    private void relayout() {
        if (root == null || topBar == null || bottomBar == null) return;
        if (root.getWidth() <= 0 || root.getHeight() <= 0) return;

        FrameLayout.LayoutParams tlp = (FrameLayout.LayoutParams) topBar.getLayoutParams();
        int wantTop = insetTop + dp(6);
        if (tlp.topMargin != wantTop) {
            tlp.topMargin = wantTop;
            topBar.setLayoutParams(tlp);
        }

        boolean landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        if (landscape) {
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    dp(240), ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.END | Gravity.TOP);
            blp.topMargin = insetTop + dp(64);
            blp.rightMargin = dp(12);
            blp.bottomMargin = 0;
            bottomBar.setPadding(dp(9), dp(10), dp(9), dp(10));
            bottomBar.setLayoutParams(blp);
        } else {
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            blp.leftMargin = dp(12);
            blp.rightMargin = dp(12);
            blp.bottomMargin = insetBottom + dp(12);
            blp.topMargin = 0;
            bottomBar.setPadding(dp(12), dp(12), dp(12), dp(12));
            bottomBar.setLayoutParams(blp);
        }

        FrameLayout.LayoutParams hlp =
                (FrameLayout.LayoutParams) bufferHintView.getLayoutParams();
        int wantHint = wantTop + dp(60);
        if (hlp.topMargin != wantHint) {
            hlp.topMargin = wantHint;
            bufferHintView.setLayoutParams(hlp);
        }
    }

    private void toggleControls() {
        if (controlsVisible) {
            hideControls();
        } else {
            showControls(true);
        }
    }

    private void showControls(boolean autoHide) {
        controlsVisible = true;
        ui.removeCallbacks(hideControlsTask);
        controls.setVisibility(View.VISIBLE);
        controls.animate().cancel();
        controls.animate().alpha(1f).setDuration(150).start();
        if (autoHide) scheduleHide();
    }

    private void scheduleHide() {
        ui.removeCallbacks(hideControlsTask);
        if (playerReady && overlay.getVisibility() != View.VISIBLE) {
            ui.postDelayed(hideControlsTask, CONTROLS_IDLE_MS);
        }
    }

    private final Runnable hideControlsTask = this::hideControls;

    private void hideControls() {
        if (!controlsVisible) return;
        controlsVisible = false;
        ui.removeCallbacks(hideControlsTask);
        controls.animate().cancel();
        controls.animate().alpha(0f).setDuration(220).withEndAction(() -> {
            if (!controlsVisible) controls.setVisibility(View.GONE);
        }).start();
    }

    /** 横竖屏切换：先锁到目标方向，再次点击可切回另一种。 */
    private void toggleOrientation() {
        boolean landscape =
                getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (landscape) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
        userLockedOrientation = true;
        showControls(true);
        ui.postDelayed(this::relayout, 420);
    }

    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        applyImmersive();
        refreshChips();
        ui.postDelayed(this::relayout, 80);
        ui.postDelayed(this::relayout, 320);
        showControls(true);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersive();
    }

    private void showOverlay(String msg, boolean loading, String... actions) {
        overlay.setVisibility(View.VISIBLE);
        spinner.setVisibility(loading ? View.VISIBLE : View.GONE);
        hintView.setText(msg);
        overlayButtons.removeAllViews();
        for (int i = 0; i + 1 < actions.length; i += 2) {
            TextView b = chip(actions[i], i == 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(10);
            final String act = actions[i + 1];
            b.setOnClickListener(v -> onAction(act));
            overlayButtons.addView(b, lp);
        }
        // 加载/错误期间控件常驻，方便看到标题与返回
        showControls(false);
    }

    private void hideOverlay() {
        overlay.setVisibility(View.GONE);
    }

    private void onAction(String act) {
        switch (act) {
            case "retry":
                rebuild();
                break;
            case "close":
                finish();
                break;
            default:
                break;
        }
    }

    // ---------------- 会话 ----------------

    private void rebuild() {
        releasePlayer();
        sessionOver = false;
        playerReady = false;
        streamUrl = null;
        refreshChips();
        titleView.setText("车外实况 · " + SCENES[scene]);
        startSession();
    }

    private void startSession() {
        showOverlay("正在唤醒车外摄像头…", true);
        titleView.setText("车外实况 · 连接中");
        api.remoteVideo(true, prefs.identityDigest(), (ok, body, detail) -> {
            Log.d(TAG, "turn_on_remote_video ok=" + ok);
            if (!ok) {
                fail("无法建立车外实况连接，请稍后重试");
                return;
            }
            commandId = str(body, "command_id");
            // 注意：响应里的 max_duration 是「车控命令等回执的超时」（见官方 RbCmdMsgHandler），
            // 不是观看时长。原版实况页对它完全不读，这里也不使用。
            if (commandId == null) {
                fail("车辆未响应，请稍后重试");
                return;
            }
            poll(0);
        });
    }

    private void poll(int n) {
        if (n > 16 || isFinishing()) {
            fail("车辆响应超时");
            return;
        }
        showOverlay(n == 0 ? "正在建立安全通道…" : "正在建立安全通道… (" + n + ")", true);
        api.commandStatus(commandId, (ok, body, detail) -> {
            String st = str(body, "status");
            Log.d(TAG, "poll#" + n + " status=" + st);
            if ("success".equals(st)) {
                onReady(body);
            } else if ("failure".equals(st) || "failed".equals(st) || "fail".equals(st)
                    || "partial_success".equals(st) || "timeout".equals(st)) {
                fail("车辆未接受车外实况请求，请稍后重试");
            } else {
                ui.postDelayed(() -> poll(n + 1), 1400);
            }
        });
    }

    private void onReady(String body) {
        JSONObject info = findInfo(safeJson(body));
        if (info == null) {
            fail("无法获取视频地址，请稍后重试");
            return;
        }
        streamUrl = optString(info, "url");
        String sid = optString(info, "session_id");
        String ts = optString(info, "ts");
        Log.d(TAG, "remote_video_info ready");
        if (streamUrl == null || sid == null || ts == null) {
            fail("实况地址不完整");
            return;
        }
        try {
            keys = E2ee.derive(Long.parseLong(ts), sid);
        } catch (Exception e) {
            fail("会话密钥派生失败：" + e.getMessage());
            return;
        }
        play(streamUrl);
        // 车辆新建会话时视角/清晰度会回到默认，稍等推流起来后再把我们选的视角补发一次
        if (scene != 0 || resolution > 0) ui.postDelayed(this::applyView, 1500);
    }

    /** 把当前选中的视角与清晰度补发到车端（仅当不是默认值时）。 */
    private void applyView() {
        if (isFinishing() || sessionOver) return;
        if (scene != 0) {
            api.remoteVideoScene(scene, (ok, body, detail) ->
                    Log.d(TAG, "apply scene=" + scene + " ok=" + ok));
        }
        if (resolution > 0) {
            api.remoteVideoResolution(resolution, (ok, body, detail) ->
                    Log.d(TAG, "apply resolution=" + resolution + " ok=" + ok));
        }
    }

    private void play(String url) {
        releasePlayer();

        // 调试：把原始（未解密）FLV 落盘，便于用 Python 离线验证 tag 偏移
        if (DEBUG_SAVE_STREAM) {
            java.io.File dir = getExternalFilesDir(null);
            if (dir != null) FlvAesDecryptor.dumpFile = new java.io.File(dir, "rv_raw.flv");
        }
        if (DEBUG_DUMP) {
            dumpRaw(url);
            return;
        }

        DataSource.Factory upstream;
        if (localMode) {
            upstream = androidx.media3.datasource.FileDataSource::new;
        } else {
            upstream = new RtmpDataSource.Factory();
        }
        DataSource.Factory decrypting = () -> {
            AesFlvDataSource d = new AesFlvDataSource(upstream.createDataSource(), keys.aesKey, keys.iv);
            lastSource = d;
            return d;
        };
        ExtractorsFactory flvOnly = new ExtractorsFactory() {
            @Override
            public Extractor[] createExtractors() {
                return new Extractor[]{new FlvExtractor()};
            }
        };

        player = new ExoPlayer.Builder(this).build();
        if (localMode) player.setRepeatMode(Player.REPEAT_MODE_ONE);
        playerView.setPlayer(player);
        playStartedAt = System.currentTimeMillis();
        bufferHintShown = false;
        trackElapsed = -1L;
        videoCurPos = 0L;
        videoRealPos = 0L;
        videoInitialDiff = -1L;
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                Log.d(TAG, "playbackState=" + state);
                if (state == Player.STATE_READY) {
                    // 官方在 onPlaybackStateChanged(3) 里重置追帧基准并启动 tick
                    if (trackElapsed == -1L) trackElapsed = android.os.SystemClock.elapsedRealtime();
                    if (!localMode) restartWatchdog();   // 本地文件没有直播点，不追帧
                    if (!playerReady) {
                        playerReady = true;
                        hideOverlay();
                        bufferHintView.setVisibility(View.GONE);
                        titleView.setText("车外实况 · " + SCENES[scene]);
                        relayout();
                        showControls(true);   // 显示一会儿后自动淡出，画面保持无遮挡
                        if (lastSource != null) Log.d(TAG, "FLV " + lastSource.stats());
                    }
                }
            }

            @Override
            public void onVideoSizeChanged(VideoSize size) {
                videoW = size.width;
                videoH = size.height;
                Log.d(TAG, "videoSize=" + videoW + "x" + videoH);
                relayout();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.e(TAG, "playerError", error);
                fail("拉流失败：" + error.getErrorCodeName()
                        + (error.getCause() != null ? "\n" + error.getCause().getMessage() : ""));
            }
        });

        MediaSource src = new ProgressiveMediaSource.Factory(decrypting, flvOnly)
                .createMediaSource(MediaItem.fromUri(url));
        player.setMediaSource(src);
        player.prepare();
        player.setPlayWhenReady(true);
    }

    /**
     * 调试：只把 RTMP 原始字节流拉下来存盘（不解密、不起播放器），
     * 用于离线分析 FLV tag 结构与加密偏移。
     */
    private void dumpRaw(String url) {
        final java.io.File out = new java.io.File(getExternalFilesDir(null), "rv_raw.flv");
        showOverlay("调试：正在抓取原始流…", true);
        new Thread(() -> {
            DataSource ds = new RtmpDataSource.Factory().createDataSource();
            long total = 0;
            try {
                android.net.Uri uri = android.net.Uri.parse(url);
                ds.open(new androidx.media3.datasource.DataSpec(uri));
                java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
                byte[] buf = new byte[64 * 1024];
                long deadline = System.currentTimeMillis() + 25_000L;
                while (total < 6L * 1024 * 1024 && System.currentTimeMillis() < deadline) {
                    int n = ds.read(buf, 0, buf.length);
                    if (n < 0) break;
                    fos.write(buf, 0, n);
                    total += n;
                }
                fos.close();
            } catch (Exception e) {
                Log.w(TAG, "dumpRaw 中断: " + e);
            } finally {
                try {
                    ds.close();
                } catch (Exception ignored) {
                }
            }
            final long got = total;
            Log.d(TAG, "dumpRaw 完成 " + got + " 字节 -> " + out);
            ui.post(() -> showOverlay("已抓取 " + got + " 字节\n" + out, false, "退出", "close"));
        }).start();
    }

    // ---------------- 控制 ----------------

    private void sendMirror(String command, String label) {
        if (localMode) return;
        showControls(true);
        api.cmd(command, null, null, null, (ok, body, detail) -> {
            Log.d(TAG, command + " ok=" + ok + " " + body);
            toast(ok ? label + "已发送" : label + "失败");
        });
    }

    private void switchScene(int idx) {
        if (idx == scene) return;
        scene = idx;
        refreshChips();
        titleView.setText("车外实况 · " + SCENES[scene]);
        showControls(true);
        if (!playerReady || localMode) return;   // 未起播等 applyView 补发；本地回放不发车控
        api.remoteVideoScene(idx, (ok, body, detail) -> {
            Log.d(TAG, "switch_scene(" + idx + ") ok=" + ok + " " + body);
            if (!ok) toast("该视角切换失败");
        });
    }

    private void switchResolution(int idx) {
        if (idx == resolution) return;
        resolution = idx;
        refreshChips();
        showControls(true);
        if (!playerReady || localMode) return;
        api.remoteVideoResolution(idx, (ok, body, detail) ->
                Log.d(TAG, "switch_resolution(" + idx + ") ok=" + ok + " " + body));
    }

    private final Runnable toastHideTask = () -> {
        if (toastView != null) toastView.setVisibility(View.GONE);
    };

    private void toast(String s) {
        if (toastView == null || s == null || s.isEmpty()) return;
        ui.removeCallbacks(toastHideTask);
        toastView.setText(s);
        toastView.setVisibility(View.VISIBLE);
        ui.postDelayed(toastHideTask, 3000L);
    }

    // ---------------- 追帧 / 卡顿自愈（照搬官方 playerHandler） ----------------

    private void restartWatchdog() {
        ui.removeCallbacks(watchdog);
        ui.post(watchdog);
    }

    /**
     * 官方 HANDLER_MSG_TICK 的等价实现：每 1300ms 比对一次播放进度与墙钟，
     * 落后直播点超过 40s 就重连回最新位置；缓冲超前 5s 就 2 倍速追帧。
     * <p>注意：这里没有、也不该有「播放时长上限」——原版可以一直看下去。
     */
    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            ExoPlayer p = player;
            if (p == null || isFinishing() || sessionOver) return;
            int state = p.getPlaybackState();
            if (state != Player.STATE_BUFFERING && state != Player.STATE_READY) return;

            if (state == Player.STATE_BUFFERING && !bufferHintShown
                    && System.currentTimeMillis() - playStartedAt > BUFFER_HINT_AFTER_MS) {
                bufferHintShown = true;
                bufferHintView.setVisibility(View.VISIBLE);
                showControls(false);
                ui.postDelayed(() -> {
                    bufferHintView.setVisibility(View.GONE);
                    if (playerReady) showControls(true);
                }, 5000);
            }

            if (trackElapsed != -1L) {
                long pos = Math.max(0, p.getCurrentPosition());
                long buffered = Math.max(0, p.getBufferedPosition());

                // 时间线回绕（重连/重开流）时把已播长度累加到 real position
                if (pos > videoCurPos) {
                    videoCurPos = pos;
                } else if (pos < videoCurPos) {
                    videoRealPos += videoCurPos;
                    videoCurPos = pos;
                }

                long elapsed = android.os.SystemClock.elapsedRealtime();
                long diff = (elapsed - trackElapsed) - (videoCurPos + videoRealPos);
                if (videoInitialDiff < 0) {
                    videoInitialDiff = Math.max(diff, 500L);
                }
                long ahead = buffered - pos;
                Log.d(TAG, "tick pos=" + pos + " buf=" + buffered + " diff=" + diff
                        + " ahead=" + ahead);

                if (diff > SYNC_REPLAY_MS) {
                    Log.d(TAG, "落后直播点 " + diff + "ms > 40s，重连到最新位置");
                    replayLive();
                    return;
                }

                if (ahead > SYNC_FAST_MS) {
                    if (p.getPlaybackParameters().speed != 2f) {
                        Log.d(TAG, "缓冲超前 " + ahead + "ms，2.0x 追帧");
                        p.setPlaybackSpeed(2f);
                    }
                } else if (p.getPlaybackParameters().speed != 1f) {
                    p.setPlaybackSpeed(1f);
                }
            }
            ui.postDelayed(this, TICK_MS);
        }
    };

    /** 官方 replayVideo()：重置追帧基准后重新 prepare，直接回到直播最新位置。 */
    private void replayLive() {
        replayCount++;
        trackElapsed = -1L;
        videoCurPos = 0L;
        videoRealPos = 0L;
        videoInitialDiff = -1L;
        ExoPlayer p = player;
        if (p != null) {
            p.setPlaybackSpeed(1f);
            p.stop();
            p.prepare();
            p.setPlayWhenReady(true);
        }
    }

    // ---------------- 收尾 ----------------

    private void fail(String msg) {
        Log.w(TAG, "fail: " + msg);
        releasePlayer();
        bufferHintView.setVisibility(View.GONE);
        titleView.setText("车外实况");
        showOverlay(msg, false, "重试", "retry", "退出", "close");
        endSession();
    }

    /** 关闭本次会话（停播 + 通知车辆关摄像头）。 */
    private void endSession() {
        releasePlayer();
        if (sessionOver || localMode) return;
        sessionOver = true;
        api.remoteVideo(false, null, (ok, body, detail) ->
                Log.d(TAG, "turn_off_remote_video ok=" + ok + " " + body));
    }

    private void releasePlayer() {
        ui.removeCallbacks(watchdog);
        if (player != null) {
            try {
                player.stop();
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        if (playerView != null) playerView.setPlayer(null);
        playerReady = false;
        trackElapsed = -1L;
    }

    /** 官方 onStop 里暂停播放，onResume 里恢复。 */
    @Override
    protected void onStop() {
        super.onStop();
        if (player != null) player.setPlayWhenReady(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersive();
        if (player != null) player.setPlayWhenReady(true);
        showControls(true);
    }

    @Override
    protected void onDestroy() {
        releasePlayer();
        if (!sessionOver && !localMode) {
            sessionOver = true;
            api.remoteVideo(false, null, (ok, body, detail) ->
                    Log.d(TAG, "turn_off(onDestroy) ok=" + ok));
        }
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ---------------- JSON 小工具 ----------------

    private static JSONObject safeJson(String s) {
        try {
            return new JSONObject(s);
        } catch (Exception e) {
            return null;
        }
    }

    private static JSONObject findInfo(Object node) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            if (o.has("url") && (o.has("session_id") || o.has("ts"))) return o;
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                JSONObject r = findInfo(o.opt(it.next()));
                if (r != null) return r;
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                JSONObject r = findInfo(a.opt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    private static String optString(JSONObject o, String k) {
        if (o == null || !o.has(k) || o.isNull(k)) return null;
        return String.valueOf(o.opt(k));
    }

    private static String str(String body, String key) {
        JSONObject o = safeJson(body);
        return o == null ? null : NioApi.str(NioApi.find(o, key));
    }

    private String reason(String body) {
        if (body == null || body.isEmpty()) return "无响应";
        String rc = str(body, "result_code");
        String msg = str(body, "result_message");
        if (msg == null) msg = str(body, "message");
        StringBuilder sb = new StringBuilder();
        if (rc != null) sb.append(rc);
        if (msg != null) sb.append(sb.length() > 0 ? " · " : "").append(msg);
        return sb.length() > 0 ? sb.toString() : body.substring(0, Math.min(160, body.length()));
    }
}
