package com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 蔚来 icar 网关客户端。
 *
 * 签名口径（已实测）：
 *   canonical = METHOD + path + "?" + join(sort([query k=v] + [form k=v]), "&") + appSecret + "Bearer " + token
 *   sign      = md5(canonical)
 * 注意：POST 的 x-www-form-urlencoded 字段要和 query 一起参与排序签名。
 * 车控命令走 4430 端口 mTLS 网关；X-Requested-Type: RemoveDeviceId 时 query 去掉 device_id。
 */
public class NioApi {

    public static final String BASE = "https://icar.nio.com";
    public static final String CMD_BASE = "https://icar.nio.com:4430";
    public static final String PREFIX = "/api/1/vehicle/";

    public static final String[] STATUS_FIELDS = {
            "hvac", "door", "connection", "soc", "light", "window", "position",
            "exterior", "special", "fota", "maintain", "heating",
            "offcar_mode_status", "mix_auth", "tyre", "remote_operate_status",
            "frdg", "nearby_car_ctrl", "key", "trip_share_status",
            "offcar_power_swap_status", "charge_status_order",
            "power_swap_order", "lv_batt", "box", "device_status", "mode"
    };

    public interface Cb {
        void onResult(boolean ok, String body, String detail);
    }

    private final Prefs prefs;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());

    public NioApi(Prefs p) { this.prefs = p; }

    // ---------------- 状态 ----------------

    public void fetchStatus(Cb cb) {
        List<Signer.Param> biz = new ArrayList<>();
        for (String f : STATUS_FIELDS) biz.add(new Signer.Param("field", f));
        run("GET", PREFIX.replace("/api/1", "/api/2/rvs") + prefs.vehicleId() + "/status",
                biz, null, null, false, BASE, cb);
    }

    public void commandStatus(String cmdId, Cb cb) {
        run("GET", "/api/1/vehicle/command/" + cmdId + "/ms",
                new ArrayList<>(), null, null, false, BASE, cb);
    }

    /** 月度行程列表（含每段行程的起止 SOC 索引与里程） */
    public void journeys(String month, Cb cb) {
        List<Signer.Param> biz = new ArrayList<>();
        biz.add(new Signer.Param("vehicle_id", prefs.vehicleId()));
        biz.add(new Signer.Param("month", month));
        run("GET", PREFIX + prefs.vehicleId() + "/journey_merge/month_journeys",
                biz, null, null, false, BASE, cb);
    }

    /** 单段行程详情：含 start_soc / end_soc 与 start_dump_energy / end_dump_energy(kWh) */
    public void journeyDetail(String id, Cb cb) {
        List<Signer.Param> biz = new ArrayList<>();
        biz.add(new Signer.Param("vehicle_id", prefs.vehicleId()));
        run("GET", PREFIX + prefs.vehicleId() + "/journey_merge/" + id,
                biz, null, null, false, BASE, cb);
    }

    // ---------------- 车控命令 ----------------

    /**
     * 下发一条车控命令。
     * @param action  命令名，如 lock_doors
     * @param query   额外 query（参与签名），如 mode=close
     * @param form    form 字段（参与签名），如 operation_confirmed=true
     * @param headers 额外请求头
     */
    public void cmd(String action, Map<String, String> query,
                    Map<String, String> form, Map<String, String> headers, Cb cb) {
        String path = PREFIX + prefs.vehicleId() + "/command/" + action;
        run("POST", path, toParams(query), form, headers, true, CMD_BASE, cb);
    }

    private static List<Signer.Param> toParams(Map<String, String> m) {
        List<Signer.Param> l = new ArrayList<>();
        if (m != null) for (Map.Entry<String, String> e : m.entrySet())
            l.add(new Signer.Param(e.getKey(), e.getValue()));
        return l;
    }

    public static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    /** 门锁 */
    public void lockDoors(boolean closeAndLock, Cb cb) {
        cmd(closeAndLock ? "close_and_lock_door" : "lock_doors", null,
                map("operation_confirmed", "true"), null, cb);
    }

    public void unlockDoors(Cb cb) {
        cmd("unlock_all_doors", null, map("operation_confirmed", "true"), null, cb);
    }

    /** 尾门 */
    public void tailgate(boolean open, Cb cb) {
        Map<String, String> h = new LinkedHashMap<>();
        if (open) h.put("X-Scene-Type", "TestDrive");
        cmd(open ? "open_tailgate" : "close_tailgate", null,
                map("operation_confirmed", "true"), h, cb);
    }

    /** 前备箱 */
    public void frunk(boolean open, Cb cb) {
        cmd(open ? "open_frunk" : "close_frunk", null,
                map("device_id", prefs.deviceId()), null, cb);
    }

    /** 车窗：close / open / vent */
    public void windows(String mode, Cb cb) {
        cmd("set_win_mode", map("mode", mode), map("operation_confirmed", "true"), null, cb);
    }

    /** 鸣笛找车 */
    public void findme(boolean on, Cb cb) {
        cmd(on ? "findme" : "stop_findme", null, map("device_id", prefs.deviceId()), null, cb);
    }

    /** 车辆守卫 */
    public void defender(boolean on, Cb cb) {
        if (on) cmd("turn_on_defender_mode", map("operation_confirmed", "true"),
                map("vid", prefs.vehicleId()), null, cb);
        else cmd("turn_off_defender_mode", null, map("vid", prefs.vehicleId()), null, cb);
    }

    /**
     * 车外实况开关。
     *
     * identity_digest 走 query（反编译 ControlApi 里是 Retrofit @Query），
     * 且必须与 query 一起参与签名；放 form 会直接 sign_failed。
     */
    public void remoteVideo(boolean on, String identityDigest, Cb cb) {
        Map<String, String> h = map("X-Requested-Type", "RemoveDeviceId");
        if (on) cmd("turn_on_remote_video",
                map("identity_digest", identityDigest == null ? "" : identityDigest), null, h, cb);
        else cmd("turn_off_remote_video", null, null, h, cb);
    }

    /** 切换摄像头：0 前 / 1 后 / 2 左 / 3 右（Scene 枚举）。 */
    public void remoteVideoScene(int scene, Cb cb) {
        cmd("remote_video_switch_scene", map("scene", String.valueOf(scene)), null,
                map("X-Requested-Type", "RemoveDeviceId"), cb);
    }

    /** 切换清晰度。 */
    public void remoteVideoResolution(int resolution, Cb cb) {
        cmd("remote_video_switch_resolution", map("resolution", String.valueOf(resolution)), null,
                map("X-Requested-Type", "RemoveDeviceId"), cb);
    }

    /** 空调 */
    public void acOn(float temperature, Cb cb) {
        cmd("turn_on_air_conditioner", null,
                map("operation_confirmed", "true", "temperature", String.valueOf(temperature)), null, cb);
    }

    public void acOff(Cb cb) {
        cmd("turn_off_air_conditioner", null, null, map("cbn-ovr-ht-confirm", "true"), cb);
    }

    public void setTemperature(float t, Cb cb) {
        cmd("set_tgt_temp", null, map("temperature", String.valueOf(t)), null, cb);
    }

    /** 座椅加热：pos 取值 front_left / front_right / rear_left / rear_right，level 1..3 */
    public void seatHeat(String pos, int level, Cb cb) {
        cmd("turn_on_seats_heating", null,
                map("operation_confirmed", "true", "posn_map", "{" + pos + "=" + level + "}"), null, cb);
    }

    public void seatHeatOff(Cb cb) {
        cmd("turn_off_seats_heating", null, null, null, cb);
    }

    public void steerWheelHeat(boolean on, int level, Cb cb) {
        if (on) cmd("turn_on_steering_wheel_heating", null,
                map("operation_confirmed", "true", "level", String.valueOf(level)), null, cb);
        else cmd("turn_off_steering_wheel_heating", null, null, null, cb);
    }

    /** 后视镜折叠 / 展开（不需要 form，验证过） */
    public void mirror(boolean fold, Cb cb) {
        cmd(fold ? "shrink_rearview_mirror" : "stretch_rearview_mirror", null, null, null, cb);
    }

    /** 充电 */
    public void charge(boolean start, Cb cb) {
        cmd(start ? "start_charge" : "end_charge", null, null, null, cb);
    }

    /** 电池预热 */
    public void btryWarm(boolean on, Cb cb) {
        cmd(on ? "turn_on_btry_warm" : "turn_off_btry_warm", null,
                map("operation_confirmed", "true"), null, cb);
    }

    /** 一键除霜 */
    public void defrost(Cb cb) {
        cmd("turn_on_defrost", null, map("operation_confirmed", "true"), null, cb);
    }

    /** 超强干燥（空调风道烘干） */
    public void ventilationDry(boolean on, Cb cb) {
        cmd(on ? "turn_on_ventilation_dry" : "turn_off_ventilation_dry", null,
                map("operation_confirmed", "true"), null, cb);
    }

    /** 极速降温 / 升温 */
    public void maxTemp(boolean cool, Cb cb) {
        cmd(cool ? "max_cooling" : "max_heating", null,
                map("operation_confirmed", "true"), null, cb);
    }

    /** 逆地理：返回 POI 名（app.nio.com，签名口径同状态接口） */
    public void rgeo(double lat, double lon, Cb cb) {
        List<Signer.Param> biz = new ArrayList<>();
        biz.add(new Signer.Param("latitude", String.valueOf(lat)));
        biz.add(new Signer.Param("longitude", String.valueOf(lon)));
        run("GET", "/oec/gis/v2/map/rgeo", biz, null, null, false,
                "https://app.nio.com", cb);
    }

    /** 我的资产：积分 / 卡包 / 蔚来值 / 加电补贴 */
    public void assets(Cb cb) {
        List<Signer.Param> biz = new ArrayList<>();
        biz.add(new Signer.Param("codes",
                "my_credit,my_coupon,my_rights,my_orders,nio_value,my_bill,my_activity,"
                        + "my_wallet,my_publish,content_interaction,charging_subsidy"));
        run("GET", "/n/c/lifestyle/my-assets-rights", biz, null, null, false,
                "https://app.nio.com", cb);
    }

    /** 签到状态（widget/info 的 checked_in） */
    public void widget(Cb cb) {
        List<Signer.Param> biz = new ArrayList<>();
        biz.add(new Signer.Param("vehicle_id", prefs.vehicleId()));
        run("GET", "/app/api/icar/v2/widget/info", biz, null, null, false,
                "https://app.nio.com", cb);
    }

    /** 空气净化 */
    public void airPurifier(boolean on, Cb cb) {
        cmd(on ? "turn_on_air_purifier" : "turn_off_air_purifier", null,
                map("operation_confirmed", "true"), null, cb);
    }

    /** 冰箱 */
    public void fridge(boolean on, Cb cb) {
        cmd(on ? "turn_on_fridge" : "turn_off_fridge", null,
                map("operation_confirmed", "true"), null, cb);
    }

    /** 智能除味 */
    public void odorRemoval(boolean on, Cb cb) {
        cmd(on ? "turn_on_intelligent_odor_removal" : "turn_off_intelligent_odor_removal", null,
                map("operation_confirmed", "true"), null, cb);
    }

    /** 快速杀菌 */
    public void sterilization(boolean on, Cb cb) {
        cmd(on ? "turn_on_quick_sterilization" : "turn_off_quick_sterilization", null,
                map("operation_confirmed", "true"), null, cb);
    }

    /** 关闭遮阳帘 */
    public void shadeClose(Cb cb) {
        cmd("close_all_shade", null, map("operation_confirmed", "true"), null, cb);
    }

    /** 天幕显示 */
    public void panoDisplay(boolean open, Cb cb) {
        cmd(open ? "open_pano_display" : "close_pano_display", null,
                map("operation_confirmed", "true"), null, cb);
    }

    /** 外放电：always_on / once_on / off */
    public void powerOutlet(String action, Cb cb) {
        cmd("power_outlet_" + action, null, null, null, cb);
    }

    /** 双闪关闭 */
    public void hazardOff(Cb cb) {
        cmd("hazard_light_off", null, null, null, cb);
    }

    /** 驻车灯 */
    public void parkingLight(boolean on, Cb cb) {
        cmd(on ? "parking_light_on" : "parking_light_off", null, null, null, cb);
    }

    /** 遥控泊出唤醒（高风险，调用方需二次确认） */
    public void rpaOutWakeup(Cb cb) {
        cmd("rpa_out_wakeup", null, map("operation_confirmed", "true"), null, cb);
    }

    // ---------------- 内部 ----------------

    private void run(final String method, final String path, final List<Signer.Param> biz,
                     final Map<String, String> form, final Map<String, String> headers,
                     final boolean noDeviceId, final String base, final Cb cb) {
        pool.execute(() -> {
            List<Signer.Param> all = new ArrayList<>(biz);
            all.add(new Signer.Param("lang", "zh-cn"));
            all.add(new Signer.Param("app_channel", "samsung"));
            all.add(new Signer.Param("app_id", "10001"));
            all.add(new Signer.Param("region", "cn"));
            all.add(new Signer.Param("language", "zh-CN"));
            all.add(new Signer.Param("app_ver", prefs.appVer()));
            if (!noDeviceId) all.add(new Signer.Param("device_id", prefs.deviceId()));
            all.add(new Signer.Param("timestamp", String.valueOf(System.currentTimeMillis() / 1000)));

            Signer.Built b = Signer.build(base, method, path, all, null, form, prefs);
            StringBuilder detail = new StringBuilder();
            detail.append(method).append(' ').append(path);
            if (form != null && !form.isEmpty()) detail.append(" form=").append(form);
            detail.append("\nsign=").append(b.sign);
            String body = null;
            if (form != null && !form.isEmpty()) body = encode(form);
            doRequest(method, b.fullUrl, body, headers, cmd -> b.canonical,
                    cb, detail.toString());
        });
    }

    private static String encode(Map<String, String> form) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(Signer.enc(e.getKey())).append('=').append(Signer.enc(e.getValue()));
        }
        return sb.toString();
    }

    private interface Detail { String get(String body); }

    private void doRequest(String method, String urlStr, String body,
                           Map<String, String> headers, Detail detail, Cb cb, String log) {
        HttpURLConnection c = null;
        try {
            URL u = new URL(urlStr);
            c = (HttpURLConnection) u.openConnection();
            if (c instanceof javax.net.ssl.HttpsURLConnection) {
                javax.net.ssl.HttpsURLConnection h = (javax.net.ssl.HttpsURLConnection) c;
                javax.net.ssl.SSLSocketFactory f = Tls.factory();
                if (f != null) h.setSSLSocketFactory(f);
                // 车控网关证书 CN=icar.nio.com 且无 SAN，放开主机名校验
                h.setHostnameVerifier((host, session) -> true);
            }
            c.setRequestMethod(method);
            c.setConnectTimeout(15000);
            c.setReadTimeout(25000);
            c.setRequestProperty("Authorization", "Bearer " + prefs.token());
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "NIO/" + prefs.appVer() + " (Android)");
            // 注意：GET 不能带 Content-Type，行程类接口会直接回 415 Unsupported Media Type
            if ("POST".equals(method) || "PUT".equals(method))
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet())
                    c.setRequestProperty(e.getKey(), e.getValue());
            }
            if (body != null) {
                byte[] raw = body.getBytes("UTF-8");
                c.setFixedLengthStreamingMode(raw.length);
                c.setDoOutput(true);
                OutputStream os = c.getOutputStream();
                os.write(raw);
                os.flush();
                os.close();
            } else if ("POST".equals(method) || "PUT".equals(method)) {
                c.setFixedLengthStreamingMode(0);
                c.setDoOutput(true);
                c.getOutputStream().close();
            }
            int code = c.getResponseCode();
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
            }
            String payload = sb.toString();
            android.util.Log.d("NioKey", method + " " + urlStr + "\n  -> " + code + " " + payload);
            boolean ok = code == 200 && payload.contains("\"result_code\":\"success\"");
            String out = "HTTP " + code + "\n" + log + "\n" + payload;
            main.post(() -> cb.onResult(ok, payload, out));
        } catch (Exception e) {
            main.post(() -> cb.onResult(false, "", "异常: " + e));
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---------------- JSON 小工具 ----------------

    public static Object find(Object node, String... keys) {
        if (node == null) return null;
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            for (String k : keys) if (o.has(k) && !o.isNull(k)) return o.opt(k);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                Object r = find(o.opt(it.next()), keys);
                if (r != null) return r;
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                Object r = find(a.opt(i), keys);
                if (r != null) return r;
            }
        }
        return null;
    }

    public static String str(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o);
        return "null".equals(s) ? null : s;
    }
}
