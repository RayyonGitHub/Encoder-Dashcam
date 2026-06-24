package com.example.encoder

import java.security.MessageDigest

object FrameHasher {
    fun sha256Bytes(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data)

    fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    fun proofHashHex(index: Int, timestampUs: Long, contentHashBytes: ByteArray): String {
        val d = MessageDigest.getInstance("SHA-256")

        d.update(
            byteArrayOf(
                ((index ushr 24) and 0xFF).toByte(),
                ((index ushr 16) and 0xFF).toByte(),
                ((index ushr 8) and 0xFF).toByte(),
                (index and 0xFF).toByte()
            )
        )

        d.update(
            byteArrayOf(
                ((timestampUs ushr 56) and 0xFF).toByte(),
                ((timestampUs ushr 48) and 0xFF).toByte(),
                ((timestampUs ushr 40) and 0xFF).toByte(),
                ((timestampUs ushr 32) and 0xFF).toByte(),
                ((timestampUs ushr 24) and 0xFF).toByte(),
                ((timestampUs ushr 16) and 0xFF).toByte(),
                ((timestampUs ushr 8) and 0xFF).toByte(),
                (timestampUs and 0xFF).toByte()
            )
        )

        d.update(contentHashBytes)
        return bytesToHex(d.digest())
    }
}
