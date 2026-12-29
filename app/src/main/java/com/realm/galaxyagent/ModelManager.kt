package com.realm.galaxyagent

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

class ModelManager(private val context: Context) {

    private val modelsDir: File
        get() = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")

    init {
        modelsDir.mkdirs()
    }

    fun downloadModel(url: String, fileName: String) {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(url)).apply {
            setTitle("Downloading Model")
            setDescription("Downloading .gguf model")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_HIDDEN)
            setDestinationUri(Uri.parse("file://${modelsDir.path}/$fileName"))
        }
        manager.enqueue(request)
    }

    fun queryDownloadProgress(id: Long): Long {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        return manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            } else {
                -1L
            }
        } ?: -1L
    }

    fun importLocalModel(uri: Uri, targetName: String): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(File(modelsDir, targetName)).use { fos ->
                    input.copyTo(fos)
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
