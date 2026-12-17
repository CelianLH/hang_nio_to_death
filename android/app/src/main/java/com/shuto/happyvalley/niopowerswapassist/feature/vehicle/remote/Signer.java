package com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 与官方一致的签名实现。
 *
 * 反编译自 com.nio.lego.lib.core.http.HttpUtils#d 与
 * cn.com.weilaihui3.data.api.SignatureInterceptor：
 *
 *   target = METHOD + path + "?" + join(sort(["k=v", ...]), "&") + appSecret + Authorization
 *   sign   = hex(md5(target))            // 带 hash_type=sha256 时用 sha256
 *
 * 参数列表来自 URL 上的全部 query（排除 sign= / sig=），按整串字典序排序；
 * POST 且为 JSON 时额外追加一项 "jsonBody=<原始 body>"。
 */
public class Signer {

    public static final String[] HASH_TYPES = {"md5", "sha256"};

    public static class Param {
        public final String k, v;
        public Param(String k, String v) { this.k = k; this.v = v; }
    }

    public static class Built {
        public String canonical;
        public String sign;
        public String query;
        public String fullUrl;
    }

    public static Built build(String base, String method, String path,
                              List<Param> params, String jsonBody, Prefs prefs) {
        return build(base, method, path, params, jsonBody, null, prefs);
    }

    /**
     * @param form application/x-www-form-urlencoded 的表单字段，官方签名把它当成
     *             独立的 k=v 与 query 一起参与排序（实测：findme 不加就 sign_failed）
     */
    public static Built build(String base, String method, String path,
                              List<Param> params, String jsonBody,
                              java.util.Map<String, String> form, Prefs prefs) {
        // 参与签名的完整集合：query + form + jsonBody
        List<String> items = new ArrayList<>();
        // 只用于拼 URL 的 query（form 不能重复出现在 URL 里，否则服务端算两遍 -> invalid sign）
        // 注意：签名用原始值，URL 里必须百分号编码（identity_digest 是 base64，含 + / =）
        List<Param> urlParams = new ArrayList<>();
        for (Param p : params) {
            if (p.v != null && !p.v.isEmpty()) {
                items.add(p.k + "=" + p.v);
                urlParams.add(p);
            }
        }
        if (form != null) {
            for (java.util.Map.Entry<String, String> e : form.entrySet()) {
                items.add(e.getKey() + "=" + e.getValue());
            }
        }
        if (jsonBody != null && !jsonBody.isEmpty()
                && ("POST".equals(method) || "PUT".equals(method))) {
            items.add("jsonBody=" + jsonBody);
        }
        Collections.sort(items);
        java.util.Collections.sort(urlParams, (x, y) -> x.k.compareTo(y.k));

        List<String> kept = new ArrayList<>();
        for (String s : items) {
            if (!s.startsWith("sign=") && !s.startsWith("sig=")) kept.add(s);
        }

        StringBuilder q = new StringBuilder();
        for (int i = 0; i < kept.size(); i++) {
            if (i > 0) q.append('&');
            q.append(kept.get(i));
        }

        StringBuilder uq = new StringBuilder();
        for (int i = 0; i < urlParams.size(); i++) {
            if (i > 0) uq.append('&');
            Param p = urlParams.get(i);
            uq.append(enc(p.k)).append('=').append(enc(p.v));
        }

        String auth = "Bearer " + prefs.token();
        StringBuilder t = new StringBuilder();
        t.append(method);
        if (!path.startsWith("/")) t.append('/');
        t.append(path);
        if (q.length() > 0) t.append('?').append(q);
        t.append(prefs.appSecret());
        t.append(auth);

        String canonical = t.toString();
        String sign = "sha256".equals(prefs.hashType())
                ? sha256(canonical) : md5(canonical);

        Built b = new Built();
        b.canonical = canonical;
        b.sign = sign;
        b.query = (uq.length() > 0 ? uq + "&" : "") + "sign=" + sign;
        b.fullUrl = base + path + "?" + b.query;
        return b;
    }

    public static String md5(String s) {
        return hex("MD5", s);
    }

    public static String sha256(String s) {
        return hex("SHA-256", s);
    }

    private static String hex(String alg, String s) {
        try {
            MessageDigest md = MessageDigest.getInstance(alg);
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String hmac(String msg, String key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes("UTF-8"), "HmacSHA256"));
            byte[] d = mac.doFinal(msg.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }
}
