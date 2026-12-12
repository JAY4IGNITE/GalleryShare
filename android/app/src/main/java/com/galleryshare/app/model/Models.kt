package com.galleryshare.app.model

import android.net.Uri

enum class ConnectionMode(val wireValue: String, val label: String) {
    OFFLINE_DIRECT("offline_direct", "Offline Direct"),
    LOCAL_NETWORK("local_network", "Local Wi-Fi"),
    REMOTE_TUNNEL("remote_tunnel", "Remote Tunnel"),
}

enum class TransferState {
    QUEUED,
    PENDING_APPROVAL,
    ACTIVE,
    PAUSED,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELLED,
    REJECTED,
}

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK,
}

data class PeerDevice(
    val deviceId: String,
    val displayName: String,
    val platform: String,
    val host: String,
    val httpPort: Int,
    val tcpPort: Int,
    val connectionMethod: String,
    val trusted: Boolean = false,
    val online: Boolean = true,
    val lastSeenMs: Long = System.currentTimeMillis(),
) {
    val httpBaseUrl: String get() = "http://$host:$httpPort"
}

data class PairedDevice(
    val deviceId: String,
    val displayName: String,
    val platform: String,
    val hostUrl: String,
    val tcpHost: String,
    val tcpPort: Int,
    val token: String,
    val trusted: Boolean = true,
    val autoAccept: Boolean = false,
    val lastConnectedMs: Long = System.currentTimeMillis(),
)

data class PendingUriItem(
    val uri: Uri,
    val filename: String,
    val sizeBytes: Long,
    val mimeType: String,
    val relativeSubdir: String = "",
    val lastModifiedMs: Long? = null,
)

data class TransferRecord(
    val localId: String,
    val remoteTransferId: String = "",
    val filename: String,
    val sizeBytes: Long,
    val mimeType: String,
    val direction: String, // "outgoing" | "incoming"
    val targetName: String,
    val expectedSha256: String = "",
    val verifiedSha256: String = "",
    val chunkSizeBytes: Int = 2 * 1024 * 1024,
    val totalChunks: Int = 0,
    val completedChunks: Int = 0,
    val bytesTransferred: Long = 0L,
    val speedBps: Double = 0.0,
    val etaSeconds: Double? = null,
    val state: TransferState = TransferState.QUEUED,
    val errorMessage: String = "",
    val sourceUri: Uri? = null,
    val relativeSubdir: String = "",
    val transportUsed: String = "HTTP",
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val progressFraction: Float
        get() {
            if (state == TransferState.COMPLETED) return 1f
            if (sizeBytes <= 0L) return 0f
            return (bytesTransferred.toDouble() / sizeBytes.toDouble()).toFloat().coerceIn(0f, 0.999f)
        }
}

data class InboxRemoteFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val kind: String,
    val sharedAt: String,
    val transferId: String? = null,
    val isPendingApproval: Boolean = false,
    val senderName: String = "Laptop",
)

data class LocalStoredFile(
    val name: String,
    val category: String,
    val sizeBytes: Long,
    val uri: Uri,
    val mimeType: String,
    val modifiedMs: Long,
    val sha256: String = "",
)

data class ClipboardSnippet(
    val id: String,
    val text: String,
    val kind: String,
    val sourceDeviceName: String,
)

data class AppSettings(
    val deviceId: String,
    val deviceName: String,
    val serverUrl: String,
    val tcpPort: Int = 8766,
    val pin: String = "",
    val connectionMode: ConnectionMode = ConnectionMode.LOCAL_NETWORK,
    val chunkSizeMb: Int = 2,
    val maxFileSizeMb: Int = 4096,
    val downloadTreeUri: String = "",
    val notificationsEnabled: Boolean = true,
    val autoAcceptTrusted: Boolean = false,
    val theme: ThemePreference = ThemePreference.SYSTEM,
)
