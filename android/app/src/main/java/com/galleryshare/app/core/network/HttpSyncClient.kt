package com.galleryshare.app.core.network

import com.galleryshare.app.model.ClipboardSnippet
import com.galleryshare.app.model.InboxRemoteFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.InputStream
import java.util.concurrent.TimeUnit

class HttpSyncClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val binType = "application/octet-stream".toMediaType()

    private fun Request.Builder.withAuth(token: String, pin: String): Request.Builder {
        if (token.isNotBlank()) header("Authorization", "Bearer $token")
        if (pin.isNotBlank()) header("X-Auth-Pin", pin)
        return this
    }

    suspend fun fetchInfo(baseUrl: String, token: String = "", pin: String = ""): JSONObject =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/info")
                .withAuth(token, pin)
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code}: $body")
                JSONObject(body)
            }
        }

    suspend fun initTransfer(
        baseUrl: String,
        token: String,
        pin: String,
        filename: String,
        originalSize: Long,
        expectedSha256: String,
        chunkSize: Int,
        mimeType: String,
        relativeSubdir: String,
        transferId: String?,
        sourceDeviceId: String,
        sourceDeviceName: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("filename", filename)
            put("original_size", originalSize)
            put("expected_sha256", expectedSha256)
            put("chunk_size", chunkSize)
            put("mime_type", mimeType)
            put("relative_subdir", relativeSubdir)
            put("source_device_id", sourceDeviceId)
            put("source_device_name", sourceDeviceName)
            if (!transferId.isNullOrBlank()) put("transfer_id", transferId)
        }
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/transfers")
            .withAuth(token, pin)
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IllegalStateException(extractDetail(body, res.code))
            JSONObject(body)
        }
    }

    suspend fun uploadChunk(
        baseUrl: String,
        transferId: String,
        chunkIndex: Int,
        chunkSha256: String,
        data: ByteArray,
        token: String,
        pin: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/transfers/$transferId/chunks/$chunkIndex")
            .withAuth(token, pin)
            .header("X-Chunk-SHA256", chunkSha256)
            .put(data.toRequestBody(binType))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IllegalStateException(extractDetail(body, res.code))
            JSONObject(body)
        }
    }

    suspend fun finalizeTransfer(
        baseUrl: String,
        transferId: String,
        token: String,
        pin: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/transfers/$transferId/finalize")
            .withAuth(token, pin)
            .post(ByteArray(0).toRequestBody(null))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IllegalStateException(extractDetail(body, res.code))
            JSONObject(body)
        }
    }

    suspend fun postTransferAction(
        baseUrl: String,
        transferId: String,
        action: String,
        token: String,
        pin: String,
    ) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/transfers/$transferId/$action")
            .withAuth(token, pin)
            .post(ByteArray(0).toRequestBody(null))
            .build()
        runCatching { client.newCall(req).execute().close() }
    }

    suspend fun fetchOutbox(baseUrl: String, token: String, pin: String): List<InboxRemoteFile> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/outbox")
                .withAuth(token, pin)
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw IllegalStateException(extractDetail(body, res.code))
                val arr = JSONObject(body).optJSONArray("files") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(
                            InboxRemoteFile(
                                id = obj.getString("id"),
                                name = obj.getString("name"),
                                sizeBytes = obj.getLong("size"),
                                kind = obj.optString("kind", "FILE"),
                                sharedAt = obj.optString("shared_at", ""),
                                senderName = obj.optString("sender_name", "Laptop"),
                            )
                        )
                    }
                }
            }
        }

    suspend fun getTransferStatus(
        baseUrl: String,
        transferId: String,
        token: String,
        pin: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/transfers/$transferId")
            .withAuth(token, pin)
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IllegalStateException(extractDetail(body, res.code))
            JSONObject(body)
        }
    }

    suspend fun <T> streamDownloadOutbox(
        baseUrl: String,
        fileId: String,
        token: String,
        pin: String,
        consumer: (InputStream, Long) -> T,
    ): T = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/outbox/$fileId/download")
            .withAuth(token, pin)
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IllegalStateException(extractDetail(res.body?.string().orEmpty(), res.code))
            }
            val body = res.body ?: throw IllegalStateException("Empty download response")
            body.byteStream().use { stream ->
                consumer(stream, body.contentLength())
            }
        }
    }

    suspend fun claimPairing(
        baseUrl: String,
        pairId: String,
        pairSecret: String,
        deviceId: String,
        displayName: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("pair_id", pairId)
            put("pair_secret", pairSecret)
            put("device_id", deviceId)
            put("display_name", displayName)
            put("platform", "android")
            put("app_version", "2.0.0")
        }
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/devices/pair/claim")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IllegalStateException(extractDetail(body, res.code))
            JSONObject(body)
        }
    }

    suspend fun pollPairingStatus(baseUrl: String, pairId: String, pairSecret: String): JSONObject =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/devices/pair/$pairId/status?pair_secret=$pairSecret")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw IllegalStateException(extractDetail(body, res.code))
                JSONObject(body)
            }
        }

    suspend fun claimPairingByCode(
        baseUrl: String,
        confirmCode: String,
        deviceId: String,
        displayName: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("confirm_code", confirmCode)
            put("device_id", deviceId)
            put("display_name", displayName)
            put("platform", "android")
            put("app_version", "2.0.0")
        }
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/devices/pair/claim-by-code")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IllegalStateException(extractDetail(body, res.code))
            JSONObject(body)
        }
    }

    suspend fun requestDirectPairing(
        baseUrl: String,
        deviceId: String,
        displayName: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("device_id", deviceId)
            put("display_name", displayName)
            put("platform", "android")
            put("app_version", "2.0.0")
        }
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/devices/pair/request")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IllegalStateException(extractDetail(body, res.code))
            JSONObject(body)
        }
    }

    suspend fun fetchClipboard(baseUrl: String, token: String, pin: String): List<ClipboardSnippet> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/clipboard")
                .withAuth(token, pin)
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext emptyList()
                val arr = JSONObject(body).optJSONArray("entries") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(
                            ClipboardSnippet(
                                id = o.getString("id"),
                                text = o.getString("text"),
                                kind = o.optString("kind", "text"),
                                sourceDeviceName = o.optString("source_device_name", "Device"),
                            )
                        )
                    }
                }
            }
        }

    suspend fun sendClipboard(
        baseUrl: String,
        text: String,
        sourceDeviceName: String,
        token: String,
        pin: String,
    ) = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("text", text)
            put("source_device_name", sourceDeviceName)
        }
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/clipboard")
            .withAuth(token, pin)
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException(extractDetail(res.body?.string().orEmpty(), res.code))
        }
    }

    private fun extractDetail(raw: String, code: Int): String {
        return runCatching { JSONObject(raw).optString("detail").ifBlank { "HTTP $code" } }
            .getOrDefault("HTTP $code")
    }
}
