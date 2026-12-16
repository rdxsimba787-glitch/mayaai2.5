package com.mrluma.maya.tools

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ProjectFiles {
    fun root(ctx: Context) = File(ctx.filesDir, "projects").also { it.mkdirs() }
    fun safeName(n: String) = n.trim().replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').ifBlank { "project" }.take(40)

    /** Writes files into projects/<name>. Rejects absolute paths and ".." for safety. */
    fun write(ctx: Context, name: String, files: Map<String, String>): File {
        val dir = File(root(ctx), safeName(name)).also { it.mkdirs() }
        for ((rel, content) in files) {
            val clean = rel.trim().trimStart('/')
            if (clean.isBlank() || clean.split('/').any { it == ".." }) continue
            val f = File(dir, clean); f.parentFile?.mkdirs(); f.writeText(content)
        }
        return dir
    }
    fun list(dir: File): List<String> = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).path }.sorted().toList()

    fun zip(dir: File, out: File) {
        out.parentFile?.mkdirs()
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            dir.walkTopDown().filter { it.isFile }.forEach { f ->
                z.putNextEntry(ZipEntry(dir.name + "/" + f.relativeTo(dir).path)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
    }

    /** Saves <name>.zip into Downloads/MAYA (Android 10+), where Termux can reach it via ~/storage/downloads/MAYA. */
    fun exportToDownloads(ctx: Context, dir: File): String? {
        val tmp = File(ctx.cacheDir, "exports/${dir.name}.zip"); zip(dir, tmp)
        if (Build.VERSION.SDK_INT < 29) return null
        val cv = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "${dir.name}.zip"); put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/MAYA")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return null
        ctx.contentResolver.openOutputStream(uri)?.use { o -> tmp.inputStream().use { it.copyTo(o) } }
        return "Download/MAYA/${dir.name}.zip"
    }

    fun shareZip(ctx: Context, dir: File) {
        val tmp = File(ctx.cacheDir, "exports/${dir.name}.zip"); zip(dir, tmp)
        val uri: Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", tmp)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share project").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

object ProjectGen {
    const val SYSTEM = """You are a senior software engineer generating a COMPLETE, runnable project.
Output ONLY files in exactly this format, with no text outside it:
=== FILE: relative/path/file.ext ===
<entire file content>
=== END FILE ===
After all files output:
=== COMMANDS ===
<one shell command per line to install/run/build it inside Termux on Android>
=== END COMMANDS ===
Rules: never use absolute paths or "..". Never put real API keys or passwords in code; read them from environment variables. Include a README.md. Write real, working code, no placeholders."""

    data class Result(val files: Map<String, String>, val commands: List<String>)

    fun parse(text: String): Result {
        val files = linkedMapOf<String, String>()
        Regex("=== FILE: (.+?) ===\\r?\\n([\\s\\S]*?)\\r?\\n=== END FILE ===").findAll(text).forEach {
            var body = it.groupValues[2]
            if (body.trimStart().startsWith("```")) body = body.trim().lines().drop(1).dropLastWhile { l -> l.trim().startsWith("```") || l.isBlank() }.joinToString("\n")
            files[it.groupValues[1].trim()] = body
        }
        val cmds = Regex("=== COMMANDS ===\\r?\\n([\\s\\S]*?)\\r?\\n=== END COMMANDS ===").find(text)?.groupValues?.get(1)
            ?.lines()?.map { it.trim() }?.filter { it.isNotBlank() && !it.startsWith("#") } ?: emptyList()
        return Result(files, cmds)
    }
}
