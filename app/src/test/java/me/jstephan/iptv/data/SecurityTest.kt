package me.jstephan.iptv.data

import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.ProviderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class SecurityTest {
    private val provider = Provider(
        id = "a",
        name = "Home",
        kind = ProviderKind.XTREAM,
        serverUrl = "http://a",
        username = "julien",
        password = "s3cr3t",
    )

    @Test
    fun damagedAccountFileIsNeverReadAsEmpty() {
        // Taken as an empty snapshot, the merge would delete everything the other side has.
        assertEquals(Read.Unreadable, SyncSnapshot.read("<html>Sign in to the Wi-Fi</html>", null))
        assertEquals(Read.Unreadable, SyncSnapshot.read("{\"providers\": [", null))
        val sealed = SyncSnapshot.stored(SyncSnapshot(providers = listOf(provider)), "pass")
        assertEquals(Read.Open(SyncSnapshot(providers = listOf(provider))), SyncSnapshot.read(sealed, "pass"))
    }

    @Test
    fun sealedTextOpensOnlyWithItsPassphrase() {
        val sealed = SyncCipher.seal("hello", "correct horse")
        assertFalse("hello" in sealed)
        assertEquals("hello", SyncCipher.open(sealed, "correct horse"))
        assertNull(SyncCipher.open(sealed, "wrong"))
        assertNull(SyncCipher.open("not base64 !", "correct horse"))
    }

    @Test
    fun sealedSnapshotIsLockedWithoutThePassphrase() {
        val snapshot = SyncSnapshot(providers = listOf(provider))
        val stored = SyncSnapshot.stored(snapshot, "pass")
        assertFalse(provider.password in stored)
        assertEquals(Read.Locked, SyncSnapshot.read(stored, null))
        assertEquals(Read.Locked, SyncSnapshot.read(stored, "other"))
        assertEquals(Read.Open(snapshot), SyncSnapshot.read(stored, "pass"))
        // A plain file still reads, with or without a passphrase here (it is sealed at the next upload).
        assertEquals(Read.Open(snapshot), SyncSnapshot.read(SyncSnapshot.stored(snapshot, null), "pass"))
    }

    @Test
    fun errorsShownOnScreenHideTheAccount() {
        val error = "Failed to connect to http://a/live/julien/S3CR3T/1.ts"
        assertEquals("Failed to connect to http://a/live/•••/•••/1.ts", error.redacted(provider))
        assertEquals(error, error.redacted(null))
    }

    @Test
    fun guideReaderIgnoresDeclaredEntities() {
        val xml = """<?xml version="1.0"?>
            <!DOCTYPE tv [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <tv><programme start="20261029200000" stop="20261029210000" channel="c"><title>&xxe;</title></programme></tv>"""
        val titles = mutableListOf<String>()
        XmltvReader(StringReader(xml)).read(object : XmltvReader.Handler {
            override fun channel(id: String, names: List<String>) = Unit

            override fun wants(channel: String) = true

            override fun programme(channel: String, startMillis: Long, stopMillis: Long, title: String, description: String?) {
                titles += title
            }
        })
        assertTrue(titles.none { "root" in it })
    }
}
