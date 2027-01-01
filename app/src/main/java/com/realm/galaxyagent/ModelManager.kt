package com.realm.galaxyagent

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream

data class ModelOpResult(
    val success: Boolean,
    val message: String,
    val file: File? = null,
    val downloadId: Long? = null
)

class ModelManager(private val context: Context) {

    companion object {
        private const val TAG = "GalaxyAgentModel"
    }

    private val modelsDir: File
        get() = (context.getExternalFilesDir("models") ?: File(context.filesDir, "models")).also {
            if (!it.exists()) it.mkdirs()
        }

    fun listModels(): List<File> {
        return modelsDir.listFiles()
            ?.filter { it.isFile }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    fun deleteModel(file: File): ModelOpResult {
        return try {
            if (file.exists() && file.delete()) {
                Log.i(TAG, "Deleted model ${file.name}")
                ModelOpResult(true, "Deleted ${file.name}")
            } else {
                ModelOpResult(false, "Could not delete ${file.name}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Delete failed for ${file.name}", e)
            ModelOpResult(false, "Delete failed: ${e.message}")
        }
    }

    fun downloadModel(rawUrl: String, fileName: String): ModelOpResult {
        val url = rawUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return ModelOpResult(false, "Model URL must start with http:// or https://")
        }
        val safeName = sanitizeFileName(fileName)
        val destination = File(modelsDir, safeName)
        return try {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle("Downloading $safeName")
                setDescription("Downloading model for GalaxyAgent")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationUri(Uri.fromFile(destination))
            }
            val id = manager.enqueue(request)
            Log.i(TAG, "Enqueued model download id=$id -> ${destination.path}")
            ModelOpResult(true, "Started download: $safeName (ID $id)", destination, id)
        } catch (e: Exception) {
            Log.e(TAG, "Model download enqueue failed", e)
            ModelOpResult(false, "Download failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun queryDownloadProgress(id: Long): Long {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        return try {
            manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                } else {
                    -1L
                }
            } ?: -1L
        } catch (e: Exception) {
            Log.w(TAG, "queryDownloadProgress failed for $id", e)
            -1L
        }
    }

    fun importLocalModel(uri: Uri, targetName: String): ModelOpResult {
        val safeName = sanitizeFileName(targetName)
        val targetFile = File(modelsDir, safeName)
        return try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return ModelOpResult(false, "Could not open selected file stream")
            input.use { stream ->
                FileOutputStream(targetFile).use { fos ->
                    val copied = stream.copyTo(fos)
                    Log.i(TAG, "Imported $safeName ($copied bytes)")
                }
            }
            ModelOpResult(true, "Imported $safeName", targetFile)
        } catch (e: Exception) {
            if (targetFile.exists()) targetFile.delete()
            Log.e(TAG, "Import failed for $safeName", e)
            ModelOpResult(false, "Import failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "model.gguf" }
        return if (cleaned.endsWith(".gguf", ignoreCase = true)) cleaned else "$cleaned.gguf"
    }
}
