package com.bridge.callcontrol.security

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object CryptoKeyManager {
    private val secureRandom = SecureRandom()
    private const val ALPHANUM = "abcdefghijklmnopqrstuvwxyz0123456789"

    fun generateApiKey(): String {
        val sb = StringBuilder("brg_live_")
        repeat(20) {
            sb.append(ALPHANUM[secureRandom.nextInt(ALPHANUM.length)])
        }
        return sb.toString()
    }

    fun generateApiSecret(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        return "sec_$hex"
    }

    fun signRequest(
        secret: String,
        timestamp: String,
        method: String,
        path: String,
        body: String = ""
    ): String {
        val payload = "$timestamp:${method.uppercase()}:$path:$body"
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        val rawHmac = mac.doFinal(payload.toByteArray(Charsets.UTF_8))
        return rawHmac.joinToString("") { "%02x".format(it) }
    }
}
