package com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.C;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;

import java.io.IOException;

/**
 * 在 Media3 的 RTMP DataSource 外面套一层 FLV tag 解密。
 *
 * <p>Media3 自带的 {@code FlvExtractor} 无法处理加密 payload，
 * 但它在 DataSource 之上工作，所以只要把解密放进 DataSource，
 * 上游吐出的就已经是标准明文 FLV 字节流。
 */
@UnstableApi
public final class AesFlvDataSource implements DataSource {

    private final DataSource upstream;
    private final byte[] aesKey;
    private final byte[] iv;

    private FlvAesDecryptor dec;
    private Uri uri;

    public AesFlvDataSource(DataSource upstream, byte[] aesKey, byte[] iv) {
        this.upstream = upstream;
        this.aesKey = aesKey;
        this.iv = iv;
    }

    /** 已解密的 tag 数量，供调试日志用。 */
    public int decryptedTags() {
        return dec == null ? 0 : dec.decryptedTags;
    }

    public String stats() {
        if (dec == null) return "";
        return "解密 tag=" + dec.decryptedTags + " 跳过=" + dec.skippedTags;
    }

    @Override
    public void addTransferListener(TransferListener transferListener) {
        upstream.addTransferListener(transferListener);
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        uri = dataSpec.uri;
        upstream.open(dataSpec);
        dec = new FlvAesDecryptor(upstream::read, aesKey, iv);
        // 解密后字节数会变（PKCS7 去填充），长度未知
        return C.LENGTH_UNSET;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) return 0;
        if (dec == null) return C.RESULT_END_OF_INPUT;
        return dec.read(buffer, offset, length);
    }

    @Nullable
    @Override
    public Uri getUri() {
        return uri;
    }

    @Override
    public void close() throws IOException {
        if (dec != null) dec.closeDump();
        dec = null;
        upstream.close();
    }
}
