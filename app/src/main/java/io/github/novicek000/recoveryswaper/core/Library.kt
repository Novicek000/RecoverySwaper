package io.github.novicek000.recoveryswaper.core

import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

enum class Source { ORIGINAL, IMPORTED, SAVED }

data class Entry(
    val id: String,
    /** Empty for images the app saved itself; the UI then shows a translated name. */
    val name: String,
    val note: String,
    val size: Long,
    val sha256: String,
    val source: Source,
    /** Set when the two slots held different originals. */
    val slot: String?,
    val addedAt: Long,
)

/** The recoveries kept inside the app: one image file each, plus an index. */
class Library(private val dir: File) {
    private val index = File(dir, "index.json")

    var entries: List<Entry> = emptyList()
        private set

    init {
        dir.mkdirs()
        entries = load()
        val known = entries.map { file(it).name }.toSet()
        // Leftovers of an import or a backup that was cut short.
        dir.listFiles()?.filter { it.name != index.name && it.name !in known }?.forEach { it.delete() }
    }

    fun file(entry: Entry) = File(dir, "${entry.id}.img")

    fun newFile() = File(dir, "${UUID.randomUUID()}.tmp")

    fun findByHash(sha256: String) = entries.find { it.sha256 == sha256 }

    fun add(image: File, sha256: String, source: Source, name: String = "", note: String = ""): Entry {
        val entry = Entry(
            UUID.randomUUID().toString(), name, note, image.length(), sha256, source, null, System.currentTimeMillis(),
        )
        check(image.renameTo(file(entry))) { "cannot store image" }
        save(entries + entry)
        return entry
    }

    fun rename(id: String, name: String, note: String) =
        save(entries.map { if (it.id == id) it.copy(name = name, note = note) else it })

    fun setSlot(id: String, slot: String?) =
        save(entries.map { if (it.id == id) it.copy(slot = slot) else it })

    fun remove(id: String) {
        val entry = entries.find { it.id == id } ?: return
        save(entries - entry)
        file(entry).delete()
    }

    private fun save(updated: List<Entry>) {
        val json = JSONArray(
            updated.map {
                JSONObject()
                    .put("id", it.id).put("name", it.name).put("note", it.note)
                    .put("size", it.size).put("sha256", it.sha256).put("source", it.source.name)
                    .put("slot", it.slot).put("addedAt", it.addedAt)
            },
        )
        val next = File(dir, "index.json.new")
        next.outputStream().use {
            it.write(json.toString().toByteArray())
            it.fd.sync()
        }
        check(next.renameTo(index)) { "cannot save index" }
        entries = updated
    }

    private fun load(): List<Entry> {
        if (!index.exists()) return emptyList()
        val json = JSONArray(index.readText())
        return (0 until json.length()).map { json.getJSONObject(it) }.map {
            Entry(
                id = it.getString("id"),
                name = it.getString("name"),
                note = it.getString("note"),
                size = it.getLong("size"),
                sha256 = it.getString("sha256"),
                source = Source.valueOf(it.getString("source")),
                slot = it.optString("slot").ifEmpty { null },
                addedAt = it.getLong("addedAt"),
            )
        }.filter { file(it).exists() }
    }
}
