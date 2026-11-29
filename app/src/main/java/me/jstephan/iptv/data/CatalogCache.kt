package me.jstephan.iptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.jstephan.iptv.model.Catalog
import me.jstephan.iptv.model.Category
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException

/**
 * On-disk copy of each provider's catalog, so the app shows its lists right away instead of waiting for the portal. A compact
 * binary file, not JSON: 100,000 entries load in a fraction of the time. The system may purge it (it lives in the cache folder).
 */
class CatalogCache(cacheDir: File) {
    private val directory = File(cacheDir, "catalogs-v$FORMAT")

    data class Entry(val savedAtMillis: Long, val catalog: Catalog)

    suspend fun load(providerId: String): Entry? = withContext(Dispatchers.IO) {
        val file = file(providerId)
        if (!file.exists()) return@withContext null
        try {
            DataInputStream(BufferedInputStream(file.inputStream(), BUFFER)).use { input -> read(input) }
        } catch (error: IOException) {
            file.delete()
            null
        }
    }

    suspend fun save(providerId: String, catalog: Catalog) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val target = file(providerId)
        val temporary = File(directory, "${target.name}.tmp")
        try {
            DataOutputStream(BufferedOutputStream(temporary.outputStream(), BUFFER)).use { output -> write(output, catalog) }
            if (!temporary.renameTo(target)) temporary.delete()
        } catch (error: IOException) {
            temporary.delete()
        }
    }

    fun remove(providerId: String) {
        file(providerId).delete()
    }

    private fun file(providerId: String) = File(directory, "${providerId.replace(Regex("[^A-Za-z0-9_-]"), "_")}.bin")

    private fun write(output: DataOutputStream, catalog: Catalog) {
        output.writeInt(MAGIC)
        output.writeLong(System.currentTimeMillis())
        for (kind in MediaKind.entries) {
            val categories = catalog.categories(kind)
            output.writeInt(categories.size)
            categories.forEach {
                output.writeText(it.id)
                output.writeText(it.name)
            }
            val items = catalog.items(kind)
            output.writeInt(items.size)
            items.forEach { output.writeItem(it) }
        }
    }

    private fun read(input: DataInputStream): Entry {
        if (input.readInt() != MAGIC) throw IOException("Not a catalog")
        val savedAt = input.readLong()
        val categories = HashMap<MediaKind, List<Category>>()
        val items = HashMap<MediaKind, List<MediaItem>>()
        for (kind in MediaKind.entries) {
            categories[kind] = List(input.readInt()) { Category(input.readText().orEmpty(), input.readText().orEmpty()) }
            items[kind] = List(input.readInt()) { input.readItem(kind) }
        }
        return Entry(savedAt, Catalog(categories, items))
    }

    private fun DataOutputStream.writeItem(item: MediaItem) {
        writeText(item.id)
        writeText(item.name)
        writeText(item.posterUrl)
        writeInt(item.categoryIds.size)
        item.categoryIds.forEach { writeText(it) }
        writeText(item.playbackRef)
        writeText(item.containerExtension)
        writeDouble(item.rating ?: Double.NaN)
        writeText(item.plot)
        writeText(item.year)
        writeText(item.epgChannelId)
    }

    private fun DataInputStream.readItem(kind: MediaKind): MediaItem {
        val id = readText().orEmpty()
        val name = readText().orEmpty()
        val poster = readText()
        val categories = List(readInt()) { readText().orEmpty() }
        return MediaItem(
            id = id,
            kind = kind,
            name = name,
            posterUrl = poster,
            categoryIds = categories,
            playbackRef = readText().orEmpty(),
            containerExtension = readText(),
            rating = readDouble().takeUnless { it.isNaN() },
            plot = readText(),
            year = readText(),
            epgChannelId = readText(),
        )
    }

    /** Length-prefixed UTF-8 (writeUTF stops at 64 KB, which a long summary can pass); -1 for null. */
    private fun DataOutputStream.writeText(text: String?) {
        if (text == null) {
            writeInt(-1)
            return
        }
        val bytes = text.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.readText(): String? {
        val length = readInt()
        if (length < 0) return null
        if (length > MAX_TEXT) throw EOFException("Corrupt catalog")
        val bytes = ByteArray(length)
        readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private companion object {
        /** Bumped when the format changes: older files are simply not read again. */
        const val FORMAT = 1
        const val MAGIC = 0x49505456
        const val BUFFER = 256 * 1024
        const val MAX_TEXT = 1 shl 20
    }
}
