package it.mtreconsulting.vessel.vm

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.util.Base64

/** Validates OpenSSH public keys and generates Ed25519 keypairs in OpenSSH format. */
object SshKey {
    private val TYPES = setOf("ssh-ed25519", "ssh-rsa", "ecdsa-sha2-nistp256", "ecdsa-sha2-nistp384", "ecdsa-sha2-nistp521", "sk-ssh-ed25519@openssh.com")

    fun normalize(raw: String): String = raw.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }.orEmpty()

    fun isValid(raw: String): Boolean {
        val parts = normalize(raw).split(Regex("\\s+"))
        return parts.size >= 2 && parts[0] in TYPES && runCatching { Base64.getDecoder().decode(parts[1]).size >= 16 }.getOrDefault(false)
    }

    fun summary(raw: String): String {
        val parts = normalize(raw).split(Regex("\\s+"))
        if (parts.size < 2) return ""
        return if (parts.size >= 3) "${parts[0]} · ${parts.drop(2).joinToString(" ")}" else "${parts[0]} · ${parts[1].take(16)}…"
    }

    /** Generates an Ed25519 keypair as (publicKey, privateKeyPem) in OpenSSH format. */
    fun generate(comment: String = "vessel"): Pair<String, String> {
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        // X.509 SubjectPublicKeyInfo for Ed25519 ends with the 32-byte raw public key.
        val pub = pair.public.encoded.takeLast(32).toByteArray()
        // PKCS#8 PrivateKeyInfo for Ed25519 ends with the 32-byte raw private seed.
        val seed = pair.private.encoded.takeLast(32).toByteArray()
        val pubBlob = bytes { str("ssh-ed25519"); buf(pub) }
        val publicKey = "ssh-ed25519 ${Base64.getEncoder().encodeToString(pubBlob)} $comment"

        val check = SecureRandom().nextInt()
        val privSection = bytes {
            int(check); int(check)
            str("ssh-ed25519"); buf(pub); buf(seed + pub); str(comment)
            var pad = 1; while (size() % 8 != 0) write(pad++)
        }
        val keyBlob = bytes {
            write("openssh-key-v1\u0000".toByteArray())
            str("none"); str("none"); str("")
            int(1); buf(pubBlob); buf(privSection)
        }
        val body = Base64.getEncoder().encodeToString(keyBlob).chunked(70).joinToString("\n")
        val privateKey = "-----BEGIN OPENSSH PRIVATE KEY-----\n$body\n-----END OPENSSH PRIVATE KEY-----\n"
        return publicKey to privateKey
    }

    private class Writer : ByteArrayOutputStream() {
        private val d = DataOutputStream(this)
        fun int(v: Int) = d.writeInt(v)
        fun buf(b: ByteArray) { d.writeInt(b.size); write(b) }
        fun str(s: String) = buf(s.toByteArray())
    }
    private fun bytes(block: Writer.() -> Unit) = Writer().apply(block).toByteArray()
}
