package io.github.meet46.omnibar

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** The Windows receiver script bundled as res/raw/omni_windows_receiver.py. */
object PcScriptProvider {

    const val FILE_NAME = "omni_windows_receiver.py"
    private const val SHARE_DIR = "share"
    private const val MIME = "text/x-python"

    fun read(context: Context): String =
        context.resources.openRawResource(R.raw.omni_windows_receiver).bufferedReader(Charsets.UTF_8).use { it.readText() }

    /** Copies the script to the clipboard. Returns false if it couldn't be read. */
    fun copy(context: Context): Boolean = try {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText(FILE_NAME, read(context)))
        clipboard != null
    } catch (_: Exception) {
        false
    }

    /**
     * Writes the script to cacheDir/share/ and opens the share sheet via the FileProvider.
     * Returns false if anything failed.
     */
    fun share(context: Context): Boolean = try {
        val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
        val file = File(dir, FILE_NAME)
        file.writeText(read(context), Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(MIME)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, FILE_NAME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, "Share Windows script")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(chooser)
        true
    } catch (_: Exception) {
        false
    }
}
