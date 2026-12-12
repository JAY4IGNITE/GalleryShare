package com.galleryshare.app.core.transfer

import android.content.ContentResolver
import android.net.Uri
import com.galleryshare.app.core.network.HttpSyncClient
import com.galleryshare.app.model.TransferRecord
import com.galleryshare.app.model.TransferState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import kotlin.math.ceil

/**
 * Lossless streaming transfer engine supporting both direct GSYNC1 TCP (with AES-256-GCM)
 * and resumable chunked HTTP (/api/transfers endpoints). Never compresses, resizes, or transcodes.
 */
class ChunkTransferEngine(
    private val contentResolver: ContentResolver,
    private val httpClient: HttpSyncClient,
) {
    private val random = SecureRandom()

    suspend fun computeUriSha256(uri: Uri): Pair<String, Long> = withContext(Dispatchers.IO) {
        val stream = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open file stream for URI: $uri")
        stream.use { Protocol.sha256HexStream(it) }
    }

    suspend fun uploadChunkedOverHttp(
        baseUrl: String,
        token: String,
        pin: String,
        deviceId: String,
        deviceName: String,
        record: TransferRecord,
        isPausedOrCancelled: () -> TransferState?,
        onProgress: (TransferRecord) -> Unit,
    ): TransferRecord = withContext(Dispatchers.IO) {
        val uri = record.sourceUri ?: throw IllegalStateException("Missing source URI")
        val (fullSha, exactSize) = computeUriSha256(uri)
        val chunkSize = record.chunkSizeBytes
        val totalChunks = if (exactSize == 0L) 0 else ceil(exactSize.toDouble() / chunkSize).toInt()

        var current = record.copy(
            sizeBytes = exactSize,
            expectedSha256 = fullSha,
            totalChunks = totalChunks,
            state = TransferState.ACTIVE,
            transportUsed = "HTTP",
        )
        onProgress(current)

        val initJson = httpClient.initTransfer(
            baseUrl = baseUrl,
            token = token,
            pin = pin,
            filename = current.filename,
            originalSize = exactSize,
            expectedSha256 = fullSha,
            chunkSize = chunkSize,
            mimeType = current.mimeType,
            relativeSubdir = current.relativeSubdir,
            transferId = current.remoteTransferId.ifBlank { null },
            sourceDeviceId = deviceId,
            sourceDeviceName = deviceName,
        )

        val remoteId = initJson.getString("transfer_id")
        val serverStatus = initJson.optString("status", "active")
        current = current.copy(remoteTransferId = remoteId)

        if (initJson.optBoolean("duplicate", false) || serverStatus == "completed") {
            return@withContext current.copy(
                completedChunks = totalChunks,
                bytesTransferred = exactSize,
                verifiedSha256 = initJson.optString("verified_sha256", fullSha),
                state = TransferState.COMPLETED,
                transportUsed = if (initJson.optBoolean("duplicate", false)) "Duplicate skipped" else current.transportUsed,
                speedBps = 0.0,
                etaSeconds = 0.0,
            )
        }

        var effectiveInitJson = initJson
        if (serverStatus == "pending_approval") {
            current = current.copy(state = TransferState.PENDING_APPROVAL)
            onProgress(current)
            effectiveInitJson = awaitApprovalOverHttp(
                baseUrl = baseUrl,
                transferId = remoteId,
                token = token,
                pin = pin,
                isPausedOrCancelled = isPausedOrCancelled,
            )
            val resolvedStatus = effectiveInitJson.optString("status", "")
            if (resolvedStatus == "completed") {
                return@withContext current.copy(
                    completedChunks = totalChunks,
                    bytesTransferred = exactSize,
                    verifiedSha256 = effectiveInitJson.optString("verified_sha256", fullSha),
                    state = TransferState.COMPLETED,
                    speedBps = 0.0,
                    etaSeconds = 0.0,
                )
            }
            current = current.copy(state = TransferState.ACTIVE)
            onProgress(current)
        }

        val missingArr = effectiveInitJson.optJSONArray("missing_chunks")
        val missingSet = mutableSetOf<Int>()
        if (missingArr != null) {
            for (i in 0 until missingArr.length()) missingSet.add(missingArr.getInt(i))
        } else {
            for (i in 0 until totalChunks) missingSet.add(i)
        }

        val stream = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to re-open source stream")

        val startMs = System.currentTimeMillis()
        var sessionBytes = 0L

        stream.use { rawIn ->
            val bufIn = BufferedInputStream(rawIn, 256 * 1024)
            val chunkBuffer = ByteArray(chunkSize)

            for (idx in 0 until totalChunks) {
                when (isPausedOrCancelled()) {
                    TransferState.PAUSED -> {
                        httpClient.postTransferAction(baseUrl, remoteId, "pause", token, pin)
                        return@withContext current.copy(state = TransferState.PAUSED)
                    }
                    TransferState.CANCELLED -> {
                        httpClient.postTransferAction(baseUrl, remoteId, "cancel", token, pin)
                        return@withContext current.copy(state = TransferState.CANCELLED)
                    }
                    else -> {}
                }

                val expectedLen = if (idx < totalChunks - 1) chunkSize else (exactSize - idx.toLong() * chunkSize).toInt()
                val readLen = readExact(bufIn, chunkBuffer, expectedLen)
                if (readLen != expectedLen) {
                    throw IllegalStateException("Unexpected EOF on chunk $idx")
                }

                if (idx !in missingSet) {
                    continue
                }

                val chunkBytes = if (readLen == chunkBuffer.size) chunkBuffer else chunkBuffer.copyOf(readLen)
                val chunkSha = Protocol.sha256Hex(chunkBytes, readLen)

                var attempts = 0
                while (true) {
                    try {
                        val ack = httpClient.uploadChunk(
                            baseUrl = baseUrl,
                            transferId = remoteId,
                            chunkIndex = idx,
                            chunkSha256 = chunkSha,
                            data = chunkBytes,
                            token = token,
                            pin = pin,
                        )
                        sessionBytes += readLen
                        val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000.0).coerceAtLeast(0.1)
                        val speed = sessionBytes / elapsedSec
                        val received = ack.optLong("bytes_received", current.bytesTransferred + readLen)
                        val eta = if (speed > 0) (exactSize - received).coerceAtLeast(0L) / speed else null
                        current = current.copy(
                            completedChunks = ack.optInt("completed_count", idx + 1),
                            bytesTransferred = received,
                            speedBps = speed,
                            etaSeconds = eta,
                        )
                        onProgress(current)
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        attempts += 1
                        if (attempts >= 3) throw e
                    }
                }
            }
        }

        current = current.copy(state = TransferState.VERIFYING, speedBps = 0.0, etaSeconds = null)
        onProgress(current)

        val fin = httpClient.finalizeTransfer(baseUrl, remoteId, token, pin)
        val verifiedSha = fin.optString("verified_sha256", "")
        if (!verifiedSha.equals(fullSha, ignoreCase = true)) {
            throw IllegalStateException("Final SHA-256 verification mismatch")
        }
        return@withContext current.copy(
            verifiedSha256 = verifiedSha,
            bytesTransferred = exactSize,
            completedChunks = totalChunks,
            state = TransferState.COMPLETED,
            speedBps = 0.0,
            etaSeconds = 0.0,
        )
    }

    suspend fun uploadOverTcp(
        host: String,
        port: Int,
        httpBaseUrl: String,
        token: String,
        pin: String,
        deviceId: String,
        deviceName: String,
        record: TransferRecord,
        encrypt: Boolean = true,
        isPausedOrCancelled: () -> TransferState?,
        onProgress: (TransferRecord) -> Unit,
    ): TransferRecord = withContext(Dispatchers.IO) {
        val uri = record.sourceUri ?: throw IllegalStateException("Missing source URI")
        val (fullSha, exactSize) = computeUriSha256(uri)
        val chunkSize = record.chunkSizeBytes
        val totalChunks = if (exactSize == 0L) 0 else ceil(exactSize.toDouble() / chunkSize).toInt()

        var current = record.copy(
            sizeBytes = exactSize,
            expectedSha256 = fullSha,
            totalChunks = totalChunks,
            state = TransferState.ACTIVE,
            transportUsed = if (encrypt) "TCP+AES" else "TCP",
        )
        onProgress(current)

        val socket = Socket()
        socket.connect(InetSocketAddress(host, port), 5000)
        socket.soTimeout = 30000

        socket.use { sock ->
            val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
            val output = DataOutputStream(sock.getOutputStream())

            val clientNonce = ByteArray(16).also { random.nextBytes(it) }
            output.write(
                Protocol.encodeJsonFrame(
                    Protocol.MSG_HELLO,
                    JSONObject().apply {
                        put("device_id", deviceId)
                        put("device_name", deviceName)
                        put("protocol_version", 1)
                        put("nonce", Protocol.bytesToHex(clientNonce))
                        put("encrypt", encrypt)
                    },
                )
            )
            output.flush()

            val helloAckFrame = Protocol.readFrame(input)
            if (helloAckFrame.msgType != Protocol.MSG_HELLO_ACK) {
                throw IllegalStateException("Expected HELLO_ACK")
            }
            val helloAck = JSONObject(helloAckFrame.payload.toString(Charsets.UTF_8))
            val serverNonce = Protocol.hexToBytes(helloAck.getString("nonce"))

            output.write(
                Protocol.encodeJsonFrame(
                    Protocol.MSG_AUTH,
                    JSONObject().apply {
                        put("token", token)
                        put("pin", pin)
                    },
                )
            )
            output.flush()

            val authResp = Protocol.readFrame(input)
            if (authResp.msgType == Protocol.MSG_ERROR) {
                val err = JSONObject(authResp.payload.toString(Charsets.UTF_8))
                throw IllegalStateException(err.optString("message", "Authentication failed"))
            }
            if (authResp.msgType != Protocol.MSG_AUTH_OK) {
                throw IllegalStateException("Expected AUTH_OK")
            }

            val secret = token.ifBlank { pin }
            val sessionKey = if (encrypt && helloAck.optBoolean("encrypt", false) && secret.isNotBlank()) {
                Protocol.deriveSessionKey(secret, clientNonce, serverNonce)
            } else {
                null
            }

            fun sendFrame(rawFrame: ByteArray) {
                if (sessionKey != null) {
                    output.write(Protocol.encryptAesGcm(sessionKey, rawFrame))
                } else {
                    output.write(rawFrame)
                }
                output.flush()
            }

            fun readJsonReply(): JSONObject {
                val frame = if (sessionKey != null) {
                    Protocol.parseRawFrame(Protocol.decryptAesGcm(sessionKey, input))
                } else {
                    Protocol.readFrame(input)
                }
                val json = JSONObject(frame.payload.toString(Charsets.UTF_8))
                if (frame.msgType == Protocol.MSG_ERROR) {
                    throw IllegalStateException(json.optString("message", "TCP transfer error"))
                }
                return json
            }

            sendFrame(
                Protocol.encodeJsonFrame(
                    Protocol.MSG_TRANSFER_OFFER,
                    JSONObject().apply {
                        put("filename", current.filename)
                        put("original_size", exactSize)
                        put("expected_sha256", fullSha)
                        put("chunk_size", chunkSize)
                        put("mime_type", current.mimeType)
                        put("relative_subdir", current.relativeSubdir)
                        if (current.remoteTransferId.isNotBlank()) put("transfer_id", current.remoteTransferId)
                    },
                )
            )

            val offerReply = readJsonReply()
            val remoteId = offerReply.getString("transfer_id")
            val offerStatus = offerReply.optString("status", "active")
            current = current.copy(remoteTransferId = remoteId)

            if (offerReply.optBoolean("duplicate", false) || offerStatus == "completed") {
                return@withContext current.copy(
                    completedChunks = totalChunks,
                    bytesTransferred = exactSize,
                    verifiedSha256 = offerReply.optString("verified_sha256", fullSha),
                    state = TransferState.COMPLETED,
                )
            }
            if (offerStatus == "pending_approval") {
                current = current.copy(state = TransferState.PENDING_APPROVAL)
                onProgress(current)
                awaitApprovalOverHttp(
                    baseUrl = httpBaseUrl,
                    transferId = remoteId,
                    token = token,
                    pin = pin,
                    isPausedOrCancelled = isPausedOrCancelled,
                )
                current = current.copy(state = TransferState.ACTIVE)
                onProgress(current)
            }

            val missingArr = offerReply.optJSONArray("missing_chunks")
            val missingSet = mutableSetOf<Int>()
            if (missingArr != null) {
                for (i in 0 until missingArr.length()) missingSet.add(missingArr.getInt(i))
            } else {
                for (i in 0 until totalChunks) missingSet.add(i)
            }

            val stream = contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Cannot open source stream")
            val startMs = System.currentTimeMillis()
            var sessionBytes = 0L

            stream.use { rawIn ->
                val bufIn = BufferedInputStream(rawIn, 256 * 1024)
                val chunkBuf = ByteArray(chunkSize)
                for (idx in 0 until totalChunks) {
                    when (isPausedOrCancelled()) {
                        TransferState.PAUSED -> return@withContext current.copy(state = TransferState.PAUSED)
                        TransferState.CANCELLED -> {
                            sendFrame(
                                Protocol.encodeJsonFrame(
                                    Protocol.MSG_CANCEL,
                                    JSONObject().put("transfer_id", remoteId),
                                )
                            )
                            return@withContext current.copy(state = TransferState.CANCELLED)
                        }
                        else -> {}
                    }
                    val expectedLen = if (idx < totalChunks - 1) chunkSize else (exactSize - idx.toLong() * chunkSize).toInt()
                    val readLen = readExact(bufIn, chunkBuf, expectedLen)
                    if (readLen != expectedLen) throw IllegalStateException("Unexpected EOF on chunk $idx")
                    if (idx !in missingSet) continue

                    val chunkSha = Protocol.sha256Hex(chunkBuf, readLen)
                    sendFrame(Protocol.encodeChunkFrame(remoteId, idx, chunkSha, chunkBuf, readLen))
                    val ack = readJsonReply()
                    sessionBytes += readLen
                    val elapsed = ((System.currentTimeMillis() - startMs) / 1000.0).coerceAtLeast(0.1)
                    val speed = sessionBytes / elapsed
                    val received = ack.optLong("bytes_received", current.bytesTransferred + readLen)
                    val eta = if (speed > 0) (exactSize - received).coerceAtLeast(0L) / speed else null
                    current = current.copy(
                        completedChunks = ack.optInt("completed_count", idx + 1),
                        bytesTransferred = received,
                        speedBps = speed,
                        etaSeconds = eta,
                    )
                    onProgress(current)
                }
            }

            current = current.copy(state = TransferState.VERIFYING, speedBps = 0.0, etaSeconds = null)
            onProgress(current)
            sendFrame(Protocol.encodeJsonFrame(Protocol.MSG_FINALIZE, JSONObject().put("transfer_id", remoteId)))
            val fin = readJsonReply()
            val verified = fin.optString("verified_sha256", "")
            if (!verified.equals(fullSha, ignoreCase = true)) {
                throw IllegalStateException("TCP final SHA-256 verification mismatch")
            }
            return@withContext current.copy(
                verifiedSha256 = verified,
                bytesTransferred = exactSize,
                completedChunks = totalChunks,
                state = TransferState.COMPLETED,
                speedBps = 0.0,
                etaSeconds = 0.0,
            )
        }
    }

    private suspend fun awaitApprovalOverHttp(
        baseUrl: String,
        transferId: String,
        token: String,
        pin: String,
        isPausedOrCancelled: () -> TransferState?,
    ): JSONObject {
        repeat(240) {
            when (isPausedOrCancelled()) {
                TransferState.CANCELLED -> throw IllegalStateException("Transfer cancelled")
                TransferState.PAUSED -> throw IllegalStateException("Transfer paused while awaiting approval")
                else -> {}
            }
            val manifest = httpClient.getTransferStatus(baseUrl, transferId, token, pin)
            when (val status = manifest.optString("status", "")) {
                "active", "completed" -> return manifest
                "rejected", "cancelled", "expired" -> throw IllegalStateException("Transfer $status by receiver")
            }
            delay(1200)
        }
        throw IllegalStateException("Timed out waiting for receiver approval")
    }

    private fun readExact(input: BufferedInputStream, target: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val count = input.read(target, total, length - total)
            if (count < 0) break
            total += count
        }
        return total
    }
}
