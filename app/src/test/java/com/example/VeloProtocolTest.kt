package com.example

import com.example.protocol.IncomingMessage
import com.example.protocol.VeloProtocol
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VeloProtocolTest {

    @Test
    fun `photo packet encodes and decodes with exact schema`() {
        val line = VeloProtocol.encodePhoto(
            id = "img_001",
            b64 = "/9j/4AAQSkZJRgABAQAAAQABAAD/",
            clr = true,
            last = false
        )
        assertTrue("Expected trailing newline", line.endsWith("\n"))
        assertFalse("Base64 must not contain embedded newlines", line.trimEnd('\n').contains("\n"))

        val json = JSONObject(line.trim())
        assertEquals("photo", json.getString("t"))
        assertEquals("img_001", json.getString("id"))
        assertEquals("/9j/4AAQSkZJRgABAQAAAQABAAD/", json.getString("b64"))
        assertTrue(json.getBoolean("clr"))
        assertFalse(json.getBoolean("last"))

        val decoded = VeloProtocol.parseLine(line)
        assertTrue(decoded is IncomingMessage.Photo)
        val photo = decoded as IncomingMessage.Photo
        assertEquals("img_001", photo.id)
        assertEquals("/9j/4AAQSkZJRgABAQAAAQABAAD/", photo.b64)
        assertTrue(photo.clr)
        assertFalse(photo.last)
    }

    @Test
    fun `photo batch last item encodes clr false and last true`() {
        val line = VeloProtocol.encodePhoto(
            id = "img_002",
            b64 = "AAAA",
            clr = false,
            last = true
        )
        val decoded = VeloProtocol.parseLine(line) as IncomingMessage.Photo
        assertEquals("img_002", decoded.id)
        assertEquals("AAAA", decoded.b64)
        assertFalse(decoded.clr)
        assertTrue(decoded.last)
    }

    @Test
    fun `clear_photos command encodes and decodes correctly`() {
        val line = VeloProtocol.encodeClearPhotos()
        assertTrue(line.endsWith("\n"))

        val json = JSONObject(line.trim())
        assertEquals("cmd", json.getString("t"))
        assertEquals("clear_photos", json.getString("act"))
        assertEquals(0L, json.getLong("val"))

        val decoded = VeloProtocol.parseLine(line)
        assertTrue(decoded is IncomingMessage.Command)
        val cmd = decoded as IncomingMessage.Command
        assertEquals("clear_photos", cmd.act)
        assertEquals(0L, cmd.value)
    }

    @Test
    fun `media packet includes art field when provided`() {
        val line = VeloProtocol.encodeMedia(
            title = "Track",
            artist = "Artist",
            album = "Album",
            positionMs = 12000L,
            durationMs = 180000L,
            isPlaying = true,
            speed = 1.0f,
            source = "com.spotify.music",
            artBase64 = "Q292ZXI="
        )
        val json = JSONObject(line.trim())
        assertEquals("media", json.getString("t"))
        assertEquals("Q292ZXI=", json.getString("art"))
    }
}
