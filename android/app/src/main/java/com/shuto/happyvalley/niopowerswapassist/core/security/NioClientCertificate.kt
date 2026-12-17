package com.shuto.happyvalley.niopowerswapassist.core.security

import com.shuto.happyvalley.niopowerswapassist.BuildConfig

import android.content.Context
import java.security.KeyStore
import java.security.cert.X509Certificate

/** Reads the official mobile client certificate shipped with the app. */
object NioClientCertificate {
    data class Identity(val deviceId: String?, val appId: String?)

    fun read(context: Context): Identity {
        return runCatching {
            val store = KeyStore.getInstance("PKCS12")
            context.assets.open("client.p12").use { store.load(it, BuildConfig.NIO_CLIENT_CERT_PASSWORD.toCharArray()) }
            val aliases = store.aliases()
            while (aliases.hasMoreElements()) {
                val alias = aliases.nextElement()
                val cert = runCatching { store.getCertificate(alias) as? X509Certificate }.getOrNull()
                    ?: continue
                val dn = cert.subjectX500Principal.name
                val device = Regex("deviceId:([^,/+]+)").find(dn)?.groupValues?.getOrNull(1)
                val app = Regex("appId:([^,/+]+)").find(dn)?.groupValues?.getOrNull(1)
                if (device != null) return Identity(device.trim(), app?.trim())
            }
            Identity(null, null)
        }.getOrDefault(Identity(null, null))
    }
}
