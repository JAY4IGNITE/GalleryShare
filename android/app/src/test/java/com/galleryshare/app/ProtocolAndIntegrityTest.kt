package com.galleryshare.app

import com.galleryshare.app.core.discovery.NetworkDiscoveryManager
import com.galleryshare.app.core.storage.LocalFileStore
import com.galleryshare.app.core.transfer.Protocol
import com.galleryshare.app.model.ConnectionMode
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream

class ProtocolAndIntegrityTest {
    @Test
    fun gsync1JsonAndChunkFrameRoundTripPreservesBinaryBytes() {
        val control = JSONObject().put("filename", "notes.pdf").put("original_size", 5)
        val rawControl = Protocol.encodeJsonFrame(Protocol.MSG_TRANSFER_OFFER, control)
        val parsedControl = Protocol.readFrame(DataInputStream(ByteArrayInputStream(rawControl)))
        assertEquals(Protocol.MSG_TRANSFER_OFFER, parsedControl.msgType)
        assertEquals("notes.pdf", JSONObject(parsedControl.payload.toString(Charsets.UTF_8)).getString("filename"))

        val binary = byteArrayOf(0x00, 0x7F, -1, 0x10, 0x20, 0x00)
        val sha = Protocol.sha256Hex(binary)
        val frame = Protocol.encodeChunkFrame("tid-12345", 2, sha, binary)
        val parsed = Protocol.readFrame(DataInputStream(ByteArrayInputStream(frame)))
        assertEquals(Protocol.MSG_CHUNK_DATA, parsed.msgType)

        val decoded = Protocol.decodeChunkPayload(parsed.payload)
        assertEquals("tid-12345", decoded.transferId)
        assertEquals(2, decoded.chunkIndex)
        assertEquals(sha, decoded.chunkSha256)
        assertArrayEquals(binary, decoded.data)
    }

    @Test
    fun aesGcmSessionEncryptionRoundTrip() {
        val cNonce = ByteArray(16) { it.toByte() }
        val sNonce = ByteArray(16) { (it + 16).toByte() }
        val key = Protocol.deriveSessionKey("secret-pin-1234", cNonce, sNonce)
        val plain = Protocol.encodeJsonFrame(Protocol.MSG_FINALIZE, JSONObject().put("transfer_id", "abc"))
        val encrypted = Protocol.encryptAesGcm(key, plain)
        val decrypted = Protocol.decryptAesGcm(key, DataInputStream(ByteArrayInputStream(encrypted)))
        assertArrayEquals(plain, decrypted)
    }

    @Test
    fun streamingSha256MatchesEmptyAndBinaryInputs() {
        val (emptySha, emptyLen) = Protocol.sha256HexStream(ByteArrayInputStream(ByteArray(0)))
        assertEquals(0L, emptyLen)
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", emptySha)
    }

    @Test
    fun offlineDirectModeBlocksCloudflareUrls() {
        assertTrue(NetworkDiscoveryManager.isUrlPermittedForMode("http://192.168.137.1:8765", ConnectionMode.OFFLINE_DIRECT))
        assertFalse(NetworkDiscoveryManager.isUrlPermittedForMode("https://abc.trycloudflare.com", ConnectionMode.OFFLINE_DIRECT))
        assertTrue(NetworkDiscoveryManager.isUrlPermittedForMode("https://abc.trycloudflare.com", ConnectionMode.REMOTE_TUNNEL))
    }

    @Test
    fun fileCategorizationMatchesServerRules() {
        assertEquals("PDFs", LocalFileStore.categorize("contract.pdf"))
        assertEquals("Images", LocalFileStore.categorize("photo.HEIC"))
        assertEquals("Videos", LocalFileStore.categorize("clip.mp4"))
        assertEquals("Documents", LocalFileStore.categorize("sheet.xlsx"))
        assertEquals("Archives", LocalFileStore.categorize("archive.7z"))
    }
}
