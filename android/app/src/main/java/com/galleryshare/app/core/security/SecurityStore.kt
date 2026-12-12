package com.galleryshare.app.core.security

import android.content.Context
import android.os.Build
import com.galleryshare.app.model.AppSettings
import com.galleryshare.app.model.ConnectionMode
import com.galleryshare.app.model.PairedDevice
import com.galleryshare.app.model.ThemePreference
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class SecurityStore(context: Context) {
    private val prefs = context.getSharedPreferences("galleryshare_prefs", Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        val deviceId = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().replace("-", "").also {
            prefs.edit().putString("device_id", it).apply()
        }
        val defaultName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android Phone" }
        val modeWire = prefs.getString("connection_mode", ConnectionMode.LOCAL_NETWORK.wireValue)
        val mode = ConnectionMode.entries.firstOrNull { it.wireValue == modeWire } ?: ConnectionMode.LOCAL_NETWORK
        val themeStr = prefs.getString("theme", ThemePreference.SYSTEM.name)
        val theme = ThemePreference.entries.firstOrNull { it.name == themeStr } ?: ThemePreference.SYSTEM

        return AppSettings(
            deviceId = deviceId,
            deviceName = prefs.getString("device_name", defaultName) ?: defaultName,
            serverUrl = prefs.getString("server_url", "") ?: "",
            tcpPort = prefs.getInt("tcp_port", 8766),
            pin = prefs.getString("pin", "") ?: "",
            connectionMode = mode,
            chunkSizeMb = prefs.getInt("chunk_size_mb", 2).coerceIn(1, 4),
            maxFileSizeMb = prefs.getInt("max_file_size_mb", 4096),
            downloadTreeUri = prefs.getString("download_tree_uri", "") ?: "",
            notificationsEnabled = prefs.getBoolean("notifications_enabled", true),
            autoAcceptTrusted = prefs.getBoolean("auto_accept_trusted", false),
            theme = theme,
        )
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit()
            .putString("device_name", settings.deviceName)
            .putString("server_url", settings.serverUrl)
            .putInt("tcp_port", settings.tcpPort)
            .putString("pin", settings.pin)
            .putString("connection_mode", settings.connectionMode.wireValue)
            .putInt("chunk_size_mb", settings.chunkSizeMb)
            .putInt("max_file_size_mb", settings.maxFileSizeMb)
            .putString("download_tree_uri", settings.downloadTreeUri)
            .putBoolean("notifications_enabled", settings.notificationsEnabled)
            .putBoolean("auto_accept_trusted", settings.autoAcceptTrusted)
            .putString("theme", settings.theme.name)
            .apply()
    }

    fun loadPairedDevices(): List<PairedDevice> {
        val raw = prefs.getString("paired_devices", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        PairedDevice(
                            deviceId = o.getString("deviceId"),
                            displayName = o.getString("displayName"),
                            platform = o.optString("platform", "windows"),
                            hostUrl = o.optString("hostUrl", ""),
                            tcpHost = o.optString("tcpHost", ""),
                            tcpPort = o.optInt("tcpPort", 8766),
                            token = o.optString("token", ""),
                            trusted = o.optBoolean("trusted", true),
                            autoAccept = o.optBoolean("autoAccept", false),
                            lastConnectedMs = o.optLong("lastConnectedMs", System.currentTimeMillis()),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun savePairedDevices(devices: List<PairedDevice>) {
        val arr = JSONArray()
        for (d in devices) {
            arr.put(
                JSONObject().apply {
                    put("deviceId", d.deviceId)
                    put("displayName", d.displayName)
                    put("platform", d.platform)
                    put("hostUrl", d.hostUrl)
                    put("tcpHost", d.tcpHost)
                    put("tcpPort", d.tcpPort)
                    put("token", d.token)
                    put("trusted", d.trusted)
                    put("autoAccept", d.autoAccept)
                    put("lastConnectedMs", d.lastConnectedMs)
                }
            )
        }
        prefs.edit().putString("paired_devices", arr.toString()).apply()
    }
}
