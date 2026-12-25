package my.ondi.domain.backup

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class WrongPasswordOrCorruptException : IOException("Wrong password, or the file is damaged")
class NotABackupException : IOException("Not a backup from this app")

/**
 * Password-encrypted stream: PBKDF2-HMAC-SHA256 key, AES-256-GCM in 64 KiB chunks.
 *
 * Chunked because Android's GCM buffers a whole message before releasing it. Each chunk's nonce is a random prefix + counter, and a
 * "last chunk" flag is authenticated, so chunks can't be reordered, dropped or cut off unnoticed.
 *
 * Layout: magic(8) | iterations(4) | salt(16) | noncePrefix(8) | { last(1) | length(4) | ciphertext }*
 */
object BackupCrypto {
    // From the app's first name. Changing it would make every earlier backup unreadable.
    private val MAGIC = "KIRADUI1".toByteArray(Charsets.US_ASCII)
    const val DEFAULT_ITERATIONS = 600_000
    private const val CHUNK = 64 * 1024
    private const val TAG_BYTES = 16

    /** Returns a stream; closing it writes the final chunk and closes [out]. */
    fun encrypt(out: OutputStream, password: CharArray, iterations: Int = DEFAULT_ITERATIONS): OutputStream {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val prefix = ByteArray(8).also(rnd::nextBytes)
        val header = ByteBuffer.allocate(36).put(MAGIC).putInt(iterations).put(salt).put(prefix).array()
        val key = deriveKey(password, salt, iterations)
        out.write(header)
        return object : OutputStream() {
            private val buf = ByteArray(CHUNK)
            private var n = 0
            private var counter = 0
            private var closed = false

            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

            override fun write(b: ByteArray, off: Int, len: Int) {
                var o = off
                var left = len
                while (left > 0) {
                    if (n == CHUNK) emit(last = false)
                    val c = minOf(left, CHUNK - n)
                    b.copyInto(buf, n, o, o + c)
                    n += c
                    o += c
                    left -= c
                }
            }

            private fun emit(last: Boolean) {
                val ct = cipher(Cipher.ENCRYPT_MODE, key, header, prefix, counter++, last).doFinal(buf, 0, n)
                out.write(if (last) 1 else 0)
                out.write(ByteBuffer.allocate(4).putInt(ct.size).array())
                out.write(ct)
                n = 0
            }

            override fun close() {
                if (closed) return
                closed = true
                emit(last = true)
                out.close()
            }
        }
    }

    /**
     * Decrypts everything to [out]. The output must be treated as untrusted until this returns normally,
     * so write to a temp file and only use it afterwards.
     */
    fun decrypt(input: InputStream, password: CharArray, out: OutputStream) {
        val data = DataInputStream(input)
        val header = ByteArray(36)
        try { data.readFully(header) } catch (_: EOFException) { throw NotABackupException() }
        val h = ByteBuffer.wrap(header)
        val magic = ByteArray(8).also { h.get(it) }
        if (!magic.contentEquals(MAGIC)) throw NotABackupException()
        val iterations = h.getInt()
        // Unauthenticated until the first chunk decrypts, so keep a crafted file from hanging the phone.
        if (iterations !in 1_000..5_000_000) throw NotABackupException()
        val salt = ByteArray(16).also { h.get(it) }
        val prefix = ByteArray(8).also { h.get(it) }
        val key = deriveKey(password, salt, iterations)
        try {
            var counter = 0
            while (true) {
                val last = data.readUnsignedByte() == 1
                val size = data.readInt()
                if (size !in TAG_BYTES..CHUNK + TAG_BYTES) throw WrongPasswordOrCorruptException()
                val ct = ByteArray(size).also { data.readFully(it) }
                out.write(cipher(Cipher.DECRYPT_MODE, key, header, prefix, counter++, last).doFinal(ct))
                if (last) break
            }
            if (data.read() != -1) throw WrongPasswordOrCorruptException()
        } catch (_: GeneralSecurityException) {
            throw WrongPasswordOrCorruptException()
        } catch (_: EOFException) {
            throw WrongPasswordOrCorruptException()
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, header: ByteArray, prefix: ByteArray, counter: Int, last: Boolean): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            val nonce = ByteBuffer.allocate(12).put(prefix).putInt(counter).array()
            init(mode, key, GCMParameterSpec(TAG_BYTES * 8, nonce))
            updateAAD(header)
            updateAAD(byteArrayOf(if (last) 1 else 0))
        }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
