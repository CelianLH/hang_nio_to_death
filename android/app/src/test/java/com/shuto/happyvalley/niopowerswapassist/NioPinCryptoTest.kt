package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.network.NioPinCrypto
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Security
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class NioPinCryptoTest {
    @Test
    fun encryptedPinUsesOfficialSaltedSha3AndOaep() {
        val provider = BouncyCastleProvider().also {
            Security.removeProvider(it.name)
            Security.addProvider(it)
        }
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val publicText = Base64.getUrlEncoder().encodeToString(keys.public.encoded)
        val encrypted = NioPinCrypto.encrypt("123456", publicText)
        val ciphertext = Base64.getUrlDecoder().decode(encrypted)
        assertEquals(256, ciphertext.size)

        val cipher = Cipher.getInstance("RSA/ECB/OAEPPadding", provider)
        cipher.init(
            Cipher.DECRYPT_MODE,
            keys.private,
            OAEPParameterSpec("SHA3-256", "MGF1", java.security.spec.MGF1ParameterSpec.SHA256, PSource.PSpecified(ByteArray(0)))
        )
        val plaintext = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        val salt = "9341dc8b84bb422598a890273a28fe09" // '1'.code % 10 == 9
        val expected = MessageDigest.getInstance("SHA3-256", provider)
            .digest(("123456$salt").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        assertEquals(expected, plaintext)
    }
}
