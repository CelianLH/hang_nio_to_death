package com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote;

import com.shuto.happyvalley.niopowerswapassist.BuildConfig;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 车外实况（remote video）E2EE 会话密钥派生。
 *
 * <p>链路完全对齐官方 {@code com.nio.sec.e2ee}：
 * <pre>
 *   ikm  = HMAC-SHA256(identityKey,
 *                      sessionId.utf8 || BE64(ts) || identityId.utf8)
 *   okm  = HKDF-SHA256(ikm, salt = sessionId.utf8, info = BE64(ts), len = 64)
 *   aes  = okm[0..16)    // AES-128-CBC/PKCS7 解密 tag payload
 *   iv   = okm[16..32)
 *   mac  = okm[32..64)   // 本 App 用不到
 * </pre>
 *
 * <p><b>注意</b>：msg 里的 identityId 是 {@code String.getBytes()} 得到的 32 字节 ASCII，
 * 不是 16 字节的原始 id。这一点和 SDK 实测一致（曾因按 16 字节拼而派生失败）。
 *
 * <p>对应反编译来源：
 * <ul>
 *   <li>{@code BasicE2eeEnd.v()} → {@code E2eeUtils.e(..., mgr.g(id, msg))}</li>
 *   <li>{@code KmsE2eeEndIdentityManager.g()} = HMAC-SHA256(身份密钥, msg)</li>
 *   <li>{@code E2eeUtils.e()} = HKDF_HMAC_SHA256，CipherSuite AES_128_HMAC_SHA256_CBC_PKCS7</li>
 * </ul>
 *
 * <p>identityKey 是本机 E2EE KMS 里的长期身份密钥（HmacSHA256，32 字节），
 * 存在 EncryptedSharedPreferences 里；由官方 App 进程内一次性导出后固化。
 * 已用 SDK 自身 {@code MobileEndE2eeService.d(ts, id, sid)} 交叉验证一致。
 */
public final class E2ee {

    /** E2EE 身份 id：官方 App 的 nio.app.defence 身份。 */
    public static final String IDENTITY_ID = BuildConfig.NIO_E2EE_IDENTITY_ID;

    /** identityKey.b —— 服务端认可的 device identity digest（Base64 标准字母表）。 */
    public static final String IDENTITY_DIGEST = BuildConfig.NIO_E2EE_IDENTITY_DIGEST;

    /** identityKey.a.getEncoded()，32 字节 HMAC-SHA256 密钥。 */
    private static final String IDENTITY_KEY_HEX = BuildConfig.NIO_E2EE_IDENTITY_KEY;

    private E2ee() {
    }

    public static final class Keys {
        public final byte[] aesKey;
        public final byte[] iv;

        Keys(byte[] aesKey, byte[] iv) {
            this.aesKey = aesKey;
            this.iv = iv;
        }
    }

    /** 由会话 id 与服务器下发的时间戳派生本次会话的 AES 密钥与 IV。 */
    public static Keys derive(long ts, String sessionId) {
        byte[] idBytes = IDENTITY_ID.getBytes(StandardCharsets.UTF_8);
        byte[] sidBytes = sessionId.getBytes(StandardCharsets.UTF_8);
        byte[] tsBytes = be64(ts);

        // ikm = HMAC-SHA256(identityKey, sid || ts || id)
        byte[] msg = new byte[sidBytes.length + 8 + idBytes.length];
        System.arraycopy(sidBytes, 0, msg, 0, sidBytes.length);
        System.arraycopy(tsBytes, 0, msg, sidBytes.length, 8);
        System.arraycopy(idBytes, 0, msg, sidBytes.length + 8, idBytes.length);
        byte[] ikm = hmac(hex(IDENTITY_KEY_HEX), msg);

        // okm = HKDF-SHA256(ikm, salt=sid, info=ts, 64)
        byte[] okm = hkdf(ikm, sidBytes, tsBytes, 64);

        byte[] aes = new byte[16];
        byte[] iv = new byte[16];
        System.arraycopy(okm, 0, aes, 0, 16);
        System.arraycopy(okm, 16, iv, 0, 16);
        return new Keys(aes, iv);
    }

    // ---------------- 原语 ----------------

    static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            return m.doFinal(data);
        } catch (Exception e) {
            throw new RuntimeException("HmacSHA256 不可用", e);
        }
    }

    /** RFC 5869 HKDF（SHA-256），单块/多块通用。 */
    static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) {
        byte[] prk = hmac(salt == null || salt.length == 0 ? new byte[32] : salt, ikm);
        ByteArrayOutputStream okm = new ByteArrayOutputStream(length);
        byte[] t = new byte[0];
        int i = 1;
        while (okm.size() < length) {
            byte[] buf = new byte[t.length + info.length + 1];
            System.arraycopy(t, 0, buf, 0, t.length);
            System.arraycopy(info, 0, buf, t.length, info.length);
            buf[buf.length - 1] = (byte) i;
            t = hmac(prk, buf);
            okm.write(t, 0, t.length);
            i++;
        }
        byte[] all = okm.toByteArray();
        byte[] out = new byte[length];
        System.arraycopy(all, 0, out, 0, length);
        return out;
    }

    static byte[] be64(long v) {
        byte[] b = new byte[8];
        for (int i = 7; i >= 0; i--) {
            b[i] = (byte) (v & 0xFF);
            v >>>= 8;
        }
        return b;
    }

    static byte[] hex(String s) {
        int n = s.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
