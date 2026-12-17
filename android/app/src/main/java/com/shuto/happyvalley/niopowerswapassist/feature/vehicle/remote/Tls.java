package com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote;

import android.content.Context;
import com.shuto.happyvalley.niopowerswapassist.BuildConfig;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * 车控网关 icar.nio.com:4430 强制 mTLS 双向认证。
 * 客户端证书来自官方 App 内存（CN=Mobile_<userId><deviceId>10001，Ica_Mobile_prod 签发），
 * 私钥为软证书，已导出为 assets/client.p12。
 *
 * 服务端证书链为内部 CA（Ica_Web_prod）自签且不下发中间证书，
 * 这里只校验可达性，不做链验证（自用工具，专线固定 host）。
 */
public class Tls {

    private static SSLSocketFactory factory;

    public static synchronized void init(Context ctx) {
        if (factory != null) return;
        try {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            InputStream in = ctx.getAssets().open("client.p12");
            ks.load(in, BuildConfig.NIO_CLIENT_CERT_PASSWORD.toCharArray());
            in.close();

            KeyManagerFactory kmf = KeyManagerFactory.getInstance(
                    KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(ks, BuildConfig.NIO_CLIENT_CERT_PASSWORD.toCharArray());

            TrustManager[] trustAll = new TrustManager[]{new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] c, String a) { }
                @Override public void checkServerTrusted(X509Certificate[] c, String a) { }
                @Override public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};

            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(kmf.getKeyManagers(), trustAll, new SecureRandom());
            factory = sc.getSocketFactory();
        } catch (Exception e) {
            factory = null;
        }
    }

    public static SSLSocketFactory factory() {
        return factory;
    }
}
