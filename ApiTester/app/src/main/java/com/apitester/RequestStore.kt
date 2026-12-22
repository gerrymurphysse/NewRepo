package com.apitester

import android.util.AtomicFile
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

@Serializable
data class StoredData(
    val draft: ApiRequest = ApiRequest(),
    val saved: List<SavedRequest> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val variables: List<KeyValue> = emptyList(),
)

/** Keeps everything in one JSON file in the app's private storage. */
class RequestStore(private val file: File) {
    private val atomicFile = AtomicFile(file)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): StoredData {
        if (!file.exists()) return StoredData()
        return try {
            json.decodeFromString(atomicFile.readFully().decodeToString())
        } catch (e: Exception) {
            // Keep the unreadable file, so the next save doesn't destroy it.
            Log.w("RequestStore", "Couldn't read stored requests", e)
            file.copyTo(File(file.path + ".unreadable"), overwrite = true)
            StoredData()
        }
    }

    @Synchronized
    fun save(data: StoredData) {
        val bytes = json.encodeToString(data).encodeToByteArray()
        try {
            val stream = atomicFile.startWrite()
            try {
                stream.write(bytes)
                atomicFile.finishWrite(stream)
            } catch (e: IOException) {
                atomicFile.failWrite(stream)
                throw e
            }
        } catch (e: IOException) {
            Log.w("RequestStore", "Couldn't store requests", e)
        }
    }
}
