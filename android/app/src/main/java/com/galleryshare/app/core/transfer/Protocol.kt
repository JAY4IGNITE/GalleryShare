package com.galleryshare.app.core.transfer

import org.json.JSONObject
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object Protocol {
    val MAGIC = "GSYNC1".toByteArray(Charsets.US_ASCII)
    const val VERSION: Byte = 1
    const val HEADER_SIZE = 12
    const val CHUNK_META_SIZE = 104 // 36 + 4 + 64
    const val MAX_FRAME_PAYLOAD = 16 * 1024 * 1024

    const val MSG_HELLO: Byte = 0x01
    const val MSG_HELLO_ACK: Byte = 0x02
    const val MSG_AUTH: Byte = 0x03
    const val MSG_AUTH_OK: Byte = 0x04
    const val MSG_TRANSFER_OFFER: Byte = 0x10
    const val MSG_TRANSFER_ACCEPT: Byte = 0x11
    const val MSG_MANIFEST_REQ: Byte = 0x12
    const val MSG_MANIFEST_RES: Byte = 0x13
    const val MSG_CHUNK_DATA: Byte = 0x20
    const val MSG_CHUNK_ACK: Byte = 0x21
    const val MSG_FINALIZE: Byte = 0x30
    const val MSG_FINALIZE_ACK: Byte = 0x31
    const val MSG_CANCEL: Byte = 0x40
    const val MSG_ERROR: Byte = 0x7F

    private val random = SecureRandom()

    data class Frame(val msgType: Byte, val payload: ByteArray)

    data class ChunkPayload(
        val transferId: String,
        val chunkIndex: Int,
        val chunkSha256: String,
        val data: ByteArray,
    )

    fun sha256Hex(data: ByteArray, length: Int = data.size): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(data, 0, length)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256HexStream(input: InputStream, bufferSize: Int = 1024 * 1024): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(bufferSize)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
            total += read
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return hex to total
    }

    fun encodeJsonFrame(msgType: Byte, json: JSONObject): ByteArray {
        val body = json.toString().toByteArray(Charsets.UTF_8)
        return ByteBuffer.allocate(HEADER_SIZE + body.size)
            .order(ByteOrder.BIG_ENDIAN)
            .put(MAGIC)
            .put(VERSION)
            .put(msgType)
            .putInt(body.size)
            .put(body)
            .array()
    }

    fun encodeChunkFrame(
        transferId: String,
        chunkIndex: Int,
        chunkSha256: String,
        data: ByteArray,
        length: Int = data.size,
    ): ByteArray {
        val tidBytes = ByteArray(36)
        val rawTid = transferId.toByteArray(Charsets.US_ASCII)
        rawTid.copyInto(tidBytes, 0, 0, minOf(rawTid.size, 36))

        val shaBytes = ByteArray(64) { '0'.code.toByte() }
        val rawSha = chunkSha256.lowercase().toByteArray(Charsets.US_ASCII)
        rawSha.copyInto(shaBytes, 0, 0, minOf(rawSha.size, 64))

        val totalLen = CHUNK_META_SIZE + length
        return ByteBuffer.allocate(HEADER_SIZE + totalLen)
            .order(ByteOrder.BIG_ENDIAN)
            .put(MAGIC)
            .put(VERSION)
            .put(MSG_CHUNK_DATA)
            .putInt(totalLen)
            .put(tidBytes)
            .putInt(chunkIndex)
            .put(shaBytes)
            .put(data, 0, length)
            .array()
    }

    fun decodeChunkPayload(payload: ByteArray): ChunkPayload {
        require(payload.size >= CHUNK_META_SIZE) { "Chunk payload shorter than header" }
        val buf = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
        val tidBytes = ByteArray(36)
        buf.get(tidBytes)
        val chunkIndex = buf.int
        val shaBytes = ByteArray(64)
        buf.get(shaBytes)
        val raw = ByteArray(payload.size - CHUNK_META_SIZE)
        buf.get(raw)
        val transferId = tidBytes.takeWhile { it != 0.toByte() }.toByteArray().toString(Charsets.US_ASCII)
        val shaHex = shaBytes.toString(Charsets.US_ASCII)
        return ChunkPayload(transferId, chunkIndex, shaHex, raw)
    }

    fun readFrame(input: DataInputStream): Frame {
        val header = ByteArray(HEADER_SIZE)
        input.readFully(header)
        return parseFrameHeaderAndReadBody(header, input)
    }

    fun parseRawFrame(raw: ByteArray): Frame {
        require(raw.size >= HEADER_SIZE) { "Frame shorter than 12 bytes" }
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(6)
        buf.get(magic)
        require(magic.contentEquals(MAGIC)) { "Bad GSYNC1 magic" }
        val version = buf.get()
        require(version == VERSION) { "Unsupported version $version" }
        val msgType = buf.get()
        val len = buf.int
        require(len in 0..MAX_FRAME_PAYLOAD && raw.size >= HEADER_SIZE + len) { "Invalid payload length $len" }
        val payload = ByteArray(len)
        buf.get(payload)
        return Frame(msgType, payload)
    }

    private fun parseFrameHeaderAndReadBody(header: ByteArray, input: DataInputStream): Frame {
        val buf = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(6)
        buf.get(magic)
        if (!magic.contentEquals(MAGIC)) throw IllegalStateException("Invalid GSYNC1 magic")
        val version = buf.get()
        if (version != VERSION) throw IllegalStateException("Unsupported protocol version $version")
        val msgType = buf.get()
        val len = buf.int
        if (len < 0 || len > MAX_FRAME_PAYLOAD) throw IllegalStateException("Frame too large: $len")
        val payload = ByteArray(len)
        if (len > 0) input.readFully(payload)
        return Frame(msgType, payload)
    }

    fun deriveSessionKey(sharedSecret: String, clientNonce: ByteArray, serverNonce: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(sharedSecret.toByteArray(Charsets.UTF_8))
        digest.update("|GSYNC1|".toByteArray(Charsets.US_ASCII))
        digest.update(clientNonce)
        digest.update(serverNonce)
        return digest.digest()
    }

    fun encryptAesGcm(key: ByteArray, plaintext: ByteArray): ByteArray {
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        val ct = cipher.doFinal(plaintext)
        return ByteBuffer.allocate(4 + 12 + ct.size)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(ct.size)
            .put(nonce)
            .put(ct)
            .array()
    }

    fun decryptAesGcm(key: ByteArray, input: DataInputStream): ByteArray {
        val ctLen = try {
            input.readInt()
        } catch (e: EOFException) {
            throw e
        }
        require(ctLen in 16..MAX_FRAME_PAYLOAD) { "Invalid encrypted frame length: $ctLen" }
        val nonce = ByteArray(12)
        input.readFully(nonce)
        val ct = ByteArray(ctLen)
        input.readFully(ct)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return cipher.doFinal(ct)
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Odd hex length" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun bytesToHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
