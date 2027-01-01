package com.cleanslate.app

import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

enum class Pile { DELETE, KEEP, MAYBE }

data class Photo(val id: Long, val uri: Uri, val size: Long = 0L, val dateAdded: Long = 0L)

/** A set of photos whose file bytes are identical (same SHA-256). Oldest first. */
data class DupGroup(val hash: String, val photos: List<Photo>)

private data class HistoryEntry(val id: Long, val previous: Pile?, val wasSkip: Boolean)

class PhotoViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("decisions", Context.MODE_PRIVATE)

    var allPhotos by mutableStateOf<List<Photo>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    var sortingMaybes by mutableStateOf(false)
        private set
    var canUndo by mutableStateOf(false)
        private set

    val decisions = mutableStateMapOf<Long, Pile>()
    private val skippedMaybes = mutableStateListOf<Long>()
    private val history = ArrayDeque<HistoryEntry>()

    var dupScanning by mutableStateOf(false)
        private set
    var dupScanned by mutableStateOf(false)
        private set
    var dupProgress by mutableIntStateOf(0)
        private set
    var dupTotal by mutableIntStateOf(0)
        private set
    var dupGroups by mutableStateOf<List<DupGroup>>(emptyList())
        private set
    private val hashCache = HashMap<Long, String>()

    init {
        prefs.all.forEach { (key, value) ->
            val id = key.toLongOrNull()
            val pile = (value as? String)?.let { runCatching { Pile.valueOf(it) }.getOrNull() }
            if (id != null && pile != null) decisions[id] = pile
        }
    }

    fun load() {
        viewModelScope.launch {
            val photos = withContext(Dispatchers.IO) { queryPhotos() }
            allPhotos = photos
            val ids = photos.map { it.id }.toHashSet()
            decisions.keys.filter { it !in ids }.forEach { setPile(it, null) }
            loaded = true
        }
    }

    /** Photos still waiting to be swiped in the current mode. */
    fun queue(): List<Photo> =
        if (sortingMaybes) {
            allPhotos.filter { decisions[it.id] == Pile.MAYBE && it.id !in skippedMaybes }
        } else {
            allPhotos.filter { it.id !in decisions }
        }

    fun pile(p: Pile): List<Photo> = allPhotos.filter { decisions[it.id] == p }

    fun count(p: Pile): Int = decisions.values.count { it == p }

    fun decide(photo: Photo, pile: Pile) {
        val previous = decisions[photo.id]
        if (sortingMaybes && pile == Pile.MAYBE) {
            skippedMaybes.add(photo.id)
            history.addLast(HistoryEntry(photo.id, previous, wasSkip = true))
        } else {
            setPile(photo.id, pile)
            history.addLast(HistoryEntry(photo.id, previous, wasSkip = false))
        }
        if (history.size > 200) history.removeFirst()
        canUndo = true
    }

    fun undo() {
        val last = history.removeLastOrNull() ?: return
        if (last.wasSkip) skippedMaybes.remove(last.id) else setPile(last.id, last.previous)
        canUndo = history.isNotEmpty()
    }

    fun move(photo: Photo, pile: Pile?) = setPile(photo.id, pile)

    fun startSortingMaybes() {
        skippedMaybes.clear()
        history.clear()
        canUndo = false
        sortingMaybes = true
    }

    fun stopSortingMaybes() {
        history.clear()
        canUndo = false
        sortingMaybes = false
    }

    fun onTrashed(ids: Collection<Long>) {
        val set = ids.toHashSet()
        set.forEach { setPile(it, null) }
        allPhotos = allPhotos.filter { it.id !in set }
        set.forEach { hashCache.remove(it) }
        dupGroups = dupGroups.map { g -> g.copy(photos = g.photos.filter { it.id !in set }) }
            .filter { it.photos.size > 1 }
        history.clear()
        canUndo = false
    }

    /** Finds exact duplicates: only files sharing a byte size get hashed, then grouped by SHA-256. */
    fun scanDuplicates() {
        if (dupScanning) return
        dupScanning = true
        viewModelScope.launch {
            val candidates = allPhotos.filter { it.size > 0 }
                .groupBy { it.size }.values.filter { it.size > 1 }.flatten()
            dupTotal = candidates.size
            dupProgress = 0
            val groups = withContext(Dispatchers.IO) {
                val byHash = HashMap<String, MutableList<Photo>>()
                candidates.forEachIndexed { i, p ->
                    val h = hashCache[p.id] ?: sha256(p.uri)?.also { hashCache[p.id] = it }
                    if (h != null) byHash.getOrPut(h) { mutableListOf() }.add(p)
                    dupProgress = i + 1
                }
                byHash.filterValues { it.size > 1 }
                    .map { (h, list) -> DupGroup(h, list.sortedBy { it.dateAdded }) }
                    .sortedByDescending { it.photos.size }
            }
            dupGroups = groups
            dupScanning = false
            dupScanned = true
        }
    }

    /** Keeps one photo per group and sends every other copy to the Delete pile. */
    fun markDuplicates(keepers: Map<String, Long>): Int {
        var sent = 0
        dupGroups.forEach { g ->
            val keepId = keepers[g.hash] ?: g.photos.first().id
            g.photos.forEach { p ->
                if (p.id == keepId) {
                    if (decisions[p.id] == Pile.DELETE) setPile(p.id, null)
                } else if (decisions[p.id] != Pile.DELETE) {
                    setPile(p.id, Pile.DELETE)
                    sent++
                }
            }
        }
        history.clear()
        canUndo = false
        return sent
    }

    private fun sha256(uri: Uri): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        } ?: return null
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun startOver() {
        decisions.clear()
        skippedMaybes.clear()
        prefs.edit().clear().apply()
        history.clear()
        canUndo = false
        sortingMaybes = false
    }

    private fun setPile(id: Long, pile: Pile?) {
        if (pile == null) {
            decisions.remove(id)
            prefs.edit().remove(id.toString()).apply()
        } else {
            decisions[id] = pile
            prefs.edit().putString(id.toString(), pile.name).apply()
        }
    }

    private fun queryPhotos(): List<Photo> {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.MediaColumns.SIZE
        )
        val result = ArrayList<Photo>()
        getApplication<Application>().contentResolver.query(
            collection, projection, null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                result.add(
                    Photo(
                        id,
                        ContentUris.withAppendedId(collection, id),
                        size = cursor.getLong(sizeCol),
                        dateAdded = cursor.getLong(dateCol)
                    )
                )
            }
        }
        return result
    }
}
