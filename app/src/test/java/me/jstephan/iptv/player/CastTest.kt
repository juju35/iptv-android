package me.jstephan.iptv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class CastTest {
    @Test
    fun guessesContentTypes() {
        assertEquals("application/x-mpegURL", CastController.contentType("http://h/live/u/p/1.m3u8", isLive = true))
        assertEquals("video/mp2t", CastController.contentType("http://h/live/u/p/1.ts?token=x", isLive = true))
        assertEquals("video/mp2t", CastController.contentType("http://h/ch/1", isLive = true))
        assertEquals("video/x-matroska", CastController.contentType("http://h/movie/u/p/2.MKV", isLive = false))
        assertEquals("video/mp4", CastController.contentType("http://h/play/movie.php?id=3", isLive = false))
        // Stalker: the container in a query value, as for the player's engine.
        assertEquals("video/x-matroska", CastController.contentType("http://h/play/movie.php?stream=12.mkv&token=a", isLive = false))
    }
}
