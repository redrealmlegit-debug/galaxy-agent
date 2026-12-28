package com.realm.galaxyagent

import android.content.Context
import android.net.Uri
import android.os.AsyncTask
import android.util.Log
import android.app.DownloadManager
import java.io.File
import java.io.InputStream
import java.io.FileOutputStream

class ModelManager(private val context: Context) {

    private val modelsDir: File
        get() = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")

    init {
        modelsDir.mkdirs()
    }

    fun downloadModel(url: String, fileName: String) {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(android.net.Uri.parse(url)).apply {
            setTitle("Downloading Model")
            setDescription("Downloading .gguf model")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_HIDDEN)
            setDestinationUri(android.net.Uri.parse("file://${modelsDir.path}/$fileName"))
        }
        manager.enqueue(request)
    }

    fun queryDownloadProgress(id: Long): Long {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        return manager?.query(DownloadManager.Query().setFilterById(id))?.run {
            if (moveToFirst()) getLong(getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)) else -1L
        } ?: -1L
    }

    fun importLocalModel(uri: Uri, targetName: String): Boolean {
        return try {
            contentResolver.openInputStream(uri)?.use { is ->
                FileOutputStream(File(modelsDir, targetName)).use { fos ->
                    is.copyTo(fos)
                }
            }
            true
        } catch (e: Exception) {
            Log.e("ModelManager", "Import failed", e)
            false
        }
    }

    fun listModels(): List<File> {
        return modelsDir.listFiles()?.filter { it.name.endsWith(".gguf") }?.toList() ?: emptyList()
    }

    fun deleteModel(file: File): Boolean = file.delete()
}
