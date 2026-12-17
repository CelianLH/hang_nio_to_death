package com.shuto.happyvalley.niopowerswapassist.core.network

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Security
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import org.bouncycastle.jce.provider.BouncyCastleProvider

/**
 * NIO remote-control PIN format, matching the official app's Encryption class
 * and the Rust backend's encrypt_pin implementation:
 *
 *   RSAES-OAEP(digest=SHA3-256, MGF1=SHA256)
 *   plaintext = lowercase hex(SHA3-256(pin + PIN_SALTS[firstDigit % 10]))
 *   output    = URL-safe Base64
 *
 * The public key is fetched from /acc/2/get_encryption and changes with key_id.
 */
object NioPinCrypto {
    private val salts = arrayOf(
        "2976ae25f6b04f719f351e2fd890fa50",
        "ed8abe8d1fc3456a8a1e366151c2a6b7",
        "6b10b3f89d1c4bfa8199ff3f74aa2887",
        "a76d51834a4f4609a38d1a0f5e3d6465",
        "e6be849e07c64511a17b777743021af3",
        "3edb5e23e8b34f848af4888feb169e9b",
        "c527b8e5816346c6a586e7ea9db27fa5",
        "bb719cd4f60d4567a19103187e855b30",
        "85c9ff17d6cf46bbbea8e8671d25a944",
        "9341dc8b84bb422598a890273a28fe09",
    )

    private val provider = BouncyCastleProvider().also {
        // Use the official app's crypto implementation and avoid relying on
        // the Android platform provider's optional SHA3/OAEP support.
        runCatching {
            Security.removeProvider(it.name)
            Security.addProvider(it)
        }
    }

    fun encrypt(pin: String, publicKeyText: String): String {
        val normalized = pin.trim()
        require(normalized.isNotEmpty()) { "车控 PIN 不能为空" }
        val salt = salts[normalized[0].code % salts.size]
        val digest = MessageDigest.getInstance("SHA3-256", provider)
            .digest((normalized + salt).toByteArray(Charsets.UTF_8))
        val message = digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val der = decodePublicKey(publicKeyText)
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
        val cipher = Cipher.getInstance("RSA/ECB/OAEPPadding", provider)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            publicKey,
            OAEPParameterSpec("SHA3-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified(ByteArray(0)))
        )
        return Base64.getUrlEncoder().encodeToString(cipher.doFinal(message.toByteArray(Charsets.UTF_8)))
    }

    private fun decodePublicKey(text: String): ByteArray {
        val trimmed = text.trim()
        return if (trimmed.contains("BEGIN")) {
            Base64.getMimeDecoder().decode(
                trimmed.lines().filterNot { it.trim().startsWith("-----") }.joinToString("")
            )
        } else {
            Base64.getUrlDecoder().decode(trimmed.filterNot { it.isWhitespace() })
        }
    }
}
