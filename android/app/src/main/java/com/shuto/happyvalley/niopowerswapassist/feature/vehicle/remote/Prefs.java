package com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote;

import android.content.Context;
import android.content.SharedPreferences;
import com.shuto.happyvalley.niopowerswapassist.BuildConfig;
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig;

public class Prefs {

    private static final String NAME = "nio_remote";

    /** 已从官方 liblgchamber 解密链路上取得的全局签名密钥（服务端已认可）。 */
    public static final String DEFAULT_SECRET = BuildConfig.NIO_APP_SECRET;
    public static final String DEFAULT_APP_VER = "6.9.0";

    private final SharedPreferences sp;
    private final NioDirectConfig config;

    public Prefs(Context c) {
        sp = c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        config = null;
    }

    /** In-process configuration source: never copies the token into plain prefs. */
    public Prefs(NioDirectConfig config) {
        this.sp = null;
        this.config = config;
    }

    private String cfg(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    /**
     * 官方 token 是 base64 风格串，末尾 '=' 属于签名原文的一部分。
     * 少了 padding 服务端解不出 session，会统一返回 auth_failed —— 必须补齐。
     */
    public String token() {
        if (config != null) {
            String t = cfg(config.getToken(), "").trim();
            if (t.isEmpty()) return "";
            int pad = (4 - (t.length() % 4)) % 4;
            if (pad > 0 && !t.endsWith("=")) {
                StringBuilder sb = new StringBuilder(t);
                for (int i = 0; i < pad; i++) sb.append('=');
                return sb.toString();
            }
            return t;
        }
        String t = sp.getString("token", "");
        if (t == null) t = "";
        t = t.trim();
        if (t.isEmpty()) return "";
        int pad = (4 - (t.length() % 4)) % 4;
        if (pad > 0 && !t.endsWith("=")) {
            StringBuilder sb = new StringBuilder(t);
            for (int i = 0; i < pad; i++) sb.append('=');
            return sb.toString();
        }
        return t;
    }
    public String deviceId() { return config != null ? cfg(config.getDeviceId(), "") : sp.getString("device_id", ""); }
    public String vehicleId() { return config != null ? cfg(config.getVehicleId(), "") : sp.getString("vehicle_id", ""); }

    public String appSecret() {
        if (config != null) return cfg(config.getAppSecret(), DEFAULT_SECRET);
        String v = sp.getString("app_secret", "");
        return v == null || v.isEmpty() ? DEFAULT_SECRET : v;
    }

    public String appVer() {
        if (config != null) return cfg(config.getAppVer(), DEFAULT_APP_VER);
        String v = sp.getString("app_ver", "");
        return v == null || v.isEmpty() ? DEFAULT_APP_VER : v;
    }

    public String hashType() { return sp != null ? sp.getString("hash_type", "md5") : "md5"; }
    public String replayUrl() { return sp != null ? sp.getString("replay_url", "") : ""; }

    /** 车外实况所需的 identity_digest（E2EE 身份摘要，已从官方 App 进程内导出并固化） */
    public String identityDigest() {
        // Guard / exterior-live identity is generated from the built-in
        // official identity; the manual diagnostic field is intentionally ignored.
        if (config != null) return E2ee.IDENTITY_DIGEST;
        String v = sp.getString("identity_digest", "");
        return v == null || v.isEmpty() ? E2ee.IDENTITY_DIGEST : v;
    }

    /** E2EE 身份 id（车外实况会话密钥派生用） */
    public String identityId() {
        if (config != null) return E2ee.IDENTITY_ID;
        String v = sp.getString("identity_id", "");
        return v == null || v.isEmpty() ? E2ee.IDENTITY_ID : v;
    }

    /** 空调默认温度 */
    public float acTemp() {
        try {
            return Float.parseFloat(sp != null ? sp.getString("ac_temp", "24") : "24");
        } catch (Exception e) {
            return 24f;
        }
    }

    /** 主驾座椅加热档位 1~3 */
    public int seatLevel() {
        try {
            return Integer.parseInt(sp != null ? sp.getString("seat_level", "3") : "3");
        } catch (Exception e) {
            return 3;
        }
    }

    /** 电池包标称容量（kWh），75 / 100 */
    public float battKwh() {
        try {
            return Float.parseFloat(sp != null ? sp.getString("batt_kwh", "75") : "75");
        } catch (Exception e) {
            return 75f;
        }
    }

    public void set(String k, String v) {
        if (sp != null) sp.edit().putString(k, v).apply();
    }

    public boolean ready() {
        return !token().isEmpty() && !vehicleId().isEmpty();
    }
}
