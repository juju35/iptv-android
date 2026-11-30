package me.jstephan.iptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.jstephan.iptv.model.EpgEntry
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/** Downloaded guides on disk (binary, in the cache folder): the provider's whole guide and the fallback guide, by key. */
class GuideCache(cacheDir: File, folder: String) {
    private val directory = File(cacheDir, "$folder-v$FORMAT")

    data class Entry(val savedAtMillis: Long, val guide: Guide)

    suspend fun load(key: String): Entry? = withContext(Dispatchers.IO) {
        val file = file(key)
        if (!file.exists()) return@withContext null
        try {
            DataInputStream(BufferedInputStream(file.inputStream(), BUFFER)).use { input ->
                if (input.readInt() != MAGIC) return@use null
                val savedAt = input.readLong()
                val guide = HashMap<String, List<EpgEntry>>()
                repeat(input.readInt()) {
                    val channel = input.readUTF()
                    guide[channel] = List(input.readInt()) {
                        EpgEntry(
                            title = input.readUTF(),
                            startMillis = input.readLong(),
                            endMillis = input.readLong(),
                            description = if (input.readBoolean()) input.readUTF() else null,
                        )
                    }
                }
                Entry(savedAt, guide)
            }
        } catch (error: IOException) {
            file.delete()
            null
        }
    }

    suspend fun save(key: String, guide: Guide) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val target = file(key)
        val temporary = File(directory, "${target.name}.tmp")
        try {
            DataOutputStream(BufferedOutputStream(temporary.outputStream(), BUFFER)).use { output ->
                output.writeInt(MAGIC)
                output.writeLong(System.currentTimeMillis())
                output.writeInt(guide.size)
                for ((channel, entries) in guide) {
                    output.writeUTF(channel)
                    output.writeInt(entries.size)
                    for (entry in entries) {
                        output.writeUTF(entry.title.take(MAX_UTF))
                        output.writeLong(entry.startMillis)
                        output.writeLong(entry.endMillis)
                        output.writeBoolean(entry.description != null)
                        entry.description?.let { output.writeUTF(it.take(MAX_UTF)) }
                    }
                }
            }
            if (!temporary.renameTo(target)) temporary.delete()
        } catch (error: IOException) {
            temporary.delete()
        }
    }

    fun clear() {
        directory.deleteRecursively()
    }

    private fun file(key: String) = File(directory, "${key.replace(Regex("[^A-Za-z0-9_-]"), "_")}.bin")

    private companion object {
        const val FORMAT = 1
        const val MAGIC = 0x45504731
        const val BUFFER = 256 * 1024

        /** writeUTF's limit is 65,535 bytes: a guide's text never needs as much, cut well below it. */
        const val MAX_UTF = 8000
    }
}
