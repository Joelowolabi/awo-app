package app.awo.data

import android.content.Context
import android.net.Uri
import app.awo.edit.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reading and writing `.awo.json` files in the place the user picked. */
object LookFiles {
    const val MIME = "application/json"
    fun fileName(look: Look) = look.name.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').ifEmpty { "look" } + ".awo.json"

    suspend fun write(context: Context, to: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) } }.isSuccess
    }

    /** The looks in a file, or null when it isn't one of ours. */
    suspend fun read(context: Context, from: Uri): List<Look>? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(from)!!.use { it.readNBytes(5_000_000) }
            Look.readFile(bytes.toString(Charsets.UTF_8))
        }.getOrNull()
    }
}
