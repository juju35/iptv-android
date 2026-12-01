package me.jstephan.iptv.player

import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.model.PlaybackRequest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineChoiceTest {
    private fun film(url: String) = PlaybackRequest(url = url, title = "Film")

    @Test
    fun filmsOutsideHlsAndMp4GoToVlc() {
        // Stalker: the container in a query value.
        assertTrue(film("http://portal.example/play/movie.php?mac=00:1A:79:00:00:01&stream=123.mkv&play_token=abc").prefersVlc)
        assertTrue(film("http://host.example/movie/u/p/42.mkv").prefersVlc)
        assertTrue(film("http://host.example/movie/u/p/42.avi").prefersVlc)
        // No container at all: VLC, as on iptv for Apple.
        assertTrue(film("http://host.example/stream/42").prefersVlc)
    }

    @Test
    fun hlsAndMp4StayWithMedia3() {
        assertFalse(film("http://host.example/movie/u/p/42.mp4").prefersVlc)
        assertFalse(film("http://host.example/series/u/p/7.m3u8?token=x").prefersVlc)
        assertFalse(film("http://portal.example/play/movie.php?stream=123.MP4").prefersVlc)
    }

    @Test
    fun liveChannelsStayWithMedia3() {
        val channel = MediaItem(id = "p-live-1", kind = MediaKind.LIVE, name = "TF1", playbackRef = "1")
        assertFalse(PlaybackRequest(url = "http://host.example/live/u/p/1.ts", title = "TF1", channel = channel).prefersVlc)
    }
}
