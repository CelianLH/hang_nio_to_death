package com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote;

import java.io.IOException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * FLV over RTMP 的 tag 级 AES-CBC 解密。
 *
 * <p>官方 {@code com.nio.lego.lib.player.extractors.flv} 的做法：
 * <ul>
 *   <li>AVC/AAC 的 sequence header（packetType=0）整体明文；</li>
 *   <li>NALU / AAC raw（packetType=1）的 tag body 前 50 字节保持明文
 *       （刚好放下 SPS/PPS 之类的小参数集，方便解码器快速起播），
 *       其余部分用 {@code AES/CBC/PKCS7Padding} 加密，key/iv 来自 E2EE 会话密钥。</li>
 * </ul>
 *
 * <p>实测（3.3MB / 597 个真实 tag）：视频 tag 的 size 恒满足 {@code size ≡ 7 (mod 16)}，
 * 密文起点固定在 body 偏移 55（5 字节 FLV video header + 50 字节明文），
 * 解密后 PKCS7 去掉填充，tag 会比原长度短 1..16 字节，因此必须重写
 * tag header 里的 dataSize 和尾部 PreviousTagSize。
 *
 * <p>本类做成"字节流过滤器"：从上游 RTMP DataSource 读原始 FLV，按 tag 重排、
 * 解密后吐给 Media3 自带的 FlvExtractor，避免 fork 整个 extractor。
 */
final class FlvAesDecryptor {

    interface Raw {
        int read(byte[] buf, int off, int len) throws IOException;
    }

    private static final int FILE_HEADER = 13;   // 9 字节 FLV header + 4 字节 PreviousTagSize0
    private static final int TAG_HEADER = 11;
    private static final int FLV_HEADER_SIZE = 5; // 明文前缀里属于 FLV tag body 头的部分
    private static final int PLAIN_HEADROOM = 50;
    private static final int AUDIO = 8;
    private static final int VIDEO = 9;
    private static final int MAX_TAG = 8 * 1024 * 1024;

    private final Raw raw;
    private final SecretKeySpec key;
    private final IvParameterSpec iv;

    private byte[] in = new byte[1 << 16];
    private int inLen, inPos;

    private byte[] out = new byte[1 << 16];
    private int outLen, outPos;

    private boolean headerDone;
    private boolean warned;

    /** 调试用：设为非 null 时把"未解密的原始 FLV 字节流"写到该文件。 */
    static java.io.File dumpFile;
    private java.io.FileOutputStream dump;
    private long dumped;

    int decryptedTags;
    int skippedTags;

    FlvAesDecryptor(Raw raw, byte[] aesKey, byte[] ivBytes) {
        this.raw = raw;
        this.key = new SecretKeySpec(aesKey, "AES");
        this.iv = new IvParameterSpec(ivBytes);
    }

    int read(byte[] dst, int off, int len) throws IOException {
        while (outPos >= outLen) {
            outPos = 0;
            outLen = 0;
            if (!pump()) return -1;
        }
        int n = Math.min(len, outLen - outPos);
        System.arraycopy(out, outPos, dst, off, n);
        outPos += n;
        return n;
    }

    // ---------------- 解析 ----------------

    private boolean pump() throws IOException {
        if (!headerDone) {
            if (!ensure(FILE_HEADER)) return false;
            emit(in, inPos, FILE_HEADER);
            inPos += FILE_HEADER;
            headerDone = true;
            return true;
        }
        if (!ensure(TAG_HEADER)) return false;

        int type = in[inPos] & 0xFF;
        int size = ((in[inPos + 1] & 0xFF) << 16)
                | ((in[inPos + 2] & 0xFF) << 8)
                | (in[inPos + 3] & 0xFF);
        if (size <= 0 || size > MAX_TAG) {
            emit(in, inPos, inLen - inPos);
            inPos = inLen;
            return outLen > outPos;
        }
        int total = TAG_HEADER + size + 4;
        if (!ensure(total)) return false;

        byte[] body = Arrays.copyOfRange(in, inPos + TAG_HEADER, inPos + TAG_HEADER + size);
        if (type == VIDEO || type == AUDIO) body = maybeDecrypt(type, body);

        if (body.length == size) {
            // 未解密（sequence header / 跳过）：原样透传，连 PreviousTagSize 一起
            emit(in, inPos, total);
        } else {
            // 解密后 PKCS7 去掉填充，tag 变短：必须重写 dataSize 与 PreviousTagSize，
            // 否则 FlvExtractor 会按旧长度多读，越界崩溃。
            byte[] hdr = Arrays.copyOfRange(in, inPos, inPos + TAG_HEADER);
            int ns = body.length;
            hdr[1] = (byte) ((ns >>> 16) & 0xFF);
            hdr[2] = (byte) ((ns >>> 8) & 0xFF);
            hdr[3] = (byte) (ns & 0xFF);
            emit(hdr, 0, TAG_HEADER);
            emit(body, 0, body.length);
            int prev = TAG_HEADER + ns;
            emit(new byte[]{
                    (byte) (prev >>> 24), (byte) (prev >>> 16),
                    (byte) (prev >>> 8), (byte) prev}, 0, 4);
        }
        inPos += total;
        return true;
    }

    private byte[] maybeDecrypt(int type, byte[] body) {
        if (body.length < 2) return body;
        if (!isRawPayload(type, body)) return body;

        int off = FLV_HEADER_SIZE + PLAIN_HEADROOM;
        if (type == AUDIO) off = 1 + PLAIN_HEADROOM;   // 音频只读了 1 字节（AACPacketType）
        int ctLen = body.length - off;
        if (ctLen <= 0 || ctLen % 16 != 0) {
            skippedTags++;
            return body;
        }
        byte[] pt = cbc(Arrays.copyOfRange(body, off, body.length));
        if (pt == null) {
            skippedTags++;
            if (!warned) {
                warned = true;
                android.util.Log.w("NioKey/RV", "tag 解密失败（填充非法），跳过解密 类型="
                        + type + " 长度=" + body.length);
            }
            return body;
        }
        byte[] merged = new byte[off + pt.length];
        System.arraycopy(body, 0, merged, 0, off);
        System.arraycopy(pt, 0, merged, off, pt.length);
        decryptedTags++;
        return merged;
    }

    /** 只有 AVC NALU / AAC raw 这两种 packetType=1 的 body 才加密。 */
    private static boolean isRawPayload(int type, byte[] body) {
        int b0 = body[0] & 0xFF;
        int b1 = body[1] & 0xFF;
        if (type == VIDEO) return (b0 & 0x0F) == 7 && b1 == 1;
        return (b0 & 0xF0) == 0xA0 && b1 == 1;
    }

    private byte[] cbc(byte[] ct) {
        try {
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.DECRYPT_MODE, key, iv);
            return c.doFinal(ct);
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- 缓冲 ----------------

    private int avail() {
        return inLen - inPos;
    }

    private boolean ensure(int n) throws IOException {
        if (avail() >= n) return true;
        if (inPos > 0) {
            System.arraycopy(in, inPos, in, 0, inLen - inPos);
            inLen -= inPos;
            inPos = 0;
        }
        if (n > in.length) in = Arrays.copyOf(in, n);
        int idle = 0;
        while (inLen < n) {
            int r = raw.read(in, inLen, in.length - inLen);
            if (r < 0) return false;
            if (r == 0) {
                if (++idle > 200) return false;
                continue;
            }
            idle = 0;
            inLen += r;
            if (dumpFile != null && dumped < 8L * 1024 * 1024) {
                try {
                    if (dump == null) dump = new java.io.FileOutputStream(dumpFile);
                    dump.write(in, inLen - r, r);
                    dump.flush();
                    dumped += r;
                } catch (Exception ignored) {
                }
            }
            if (inLen == in.length && inLen < n) in = Arrays.copyOf(in, in.length * 2);
        }
        return true;
    }

    private void emit(byte[] src, int off, int len) {
        if (len <= 0) return;
        if (outLen + len > out.length) {
            out = Arrays.copyOf(out, Math.max(out.length * 2, outLen + len));
        }
        System.arraycopy(src, off, out, outLen, len);
        outLen += len;
    }

    void closeDump() {
        if (dump != null) {
            try {
                dump.close();
            } catch (Exception ignored) {
            }
            dump = null;
        }
    }
}
