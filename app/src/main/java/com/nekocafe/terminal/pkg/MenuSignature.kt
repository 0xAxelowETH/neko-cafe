package com.nekocafe.terminal.pkg

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Checks the signature of a menu: index.json.sig holds an ECDSA P-256 / SHA-256 signature
 * (DER, as made by `openssl dgst -sha256 -sign`) of the exact bytes of index.json.
 *
 * With the checksums in index.json, a valid signature means that the menu and every package
 * on it come from whoever holds the private key, wherever the files are hosted.
 */
object MenuSignature {

    /** [publicKey]: the base64 of an X.509 SubjectPublicKeyInfo (the body of a PUBLIC KEY PEM). */
    fun verify(publicKey: String, data: ByteArray, signature: ByteArray): Boolean = try {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decodeBase64(publicKey)))
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(data)
            verify(signature)
        }
    } catch (_: Exception) {
        false // a malformed key or signature is as good as a wrong one
    }

    /** Standard base64; whitespace is skipped. (java.util.Base64 needs Android 8.) */
    fun decodeBase64(text: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = java.io.ByteArrayOutputStream(text.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (c in text) {
            if (c == '=') break
            if (c.isWhitespace()) continue
            val v = alphabet.indexOf(c)
            require(v >= 0) { "not base64: '$c'" }
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xff)
            }
        }
        return out.toByteArray()
    }
}
