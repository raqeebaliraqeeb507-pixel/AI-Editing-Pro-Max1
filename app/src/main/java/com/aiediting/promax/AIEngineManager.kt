package com.aiediting.promax
import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.io.FileOutputStream

class AIEngineManager(private val context: Context) {
    fun copyUriToTempFile(uri: Uri): File? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            val out = File(context.cacheDir, "in_${System.currentTimeMillis()}.mp4")
            FileOutputStream(out).use { input.copyTo(it) }
            out
        } catch (e: Exception) { null }
    }

    fun processTemplate(inputPath: String, outputPath: String, type: String, onDone: (Boolean, String) -> Unit) {
        val vf = when (type) {
            "SLOW_MO" -> "-vf \"setpts=1.5*PTS,scale=1080:-2,eq=contrast=1.12:saturation=1.25\" -af \"atempo=0.75\""
            "CYBERPUNK" -> "-vf \"scale=1080:-2,colorbalance=bs=0.3:ms=0.2:rs=-0.1,eq=contrast=1.2:saturation=1.4\""
            "3D_FACE_LOCK" -> "-vf \"scale=1080:-2,unsharp=5:5:1.0:5:5:0.0,eq=brightness=0.05:contrast=1.15:saturation=1.3\""
            else -> "-vf \"scale=1080:-2,eq=contrast=1.1:saturation=1.15\""
        }
        val cmd = "-y -i \"$inputPath\" $vf -c:v libx264 -preset superfast -crf 22 -c:a aac -b:a 192k \"$outputPath\""
        FFmpegKit.executeAsync(cmd) { session ->
            if (ReturnCode.isSuccess(session.returnCode)) onDone(true, outputPath)
            else onDone(false, session.failStackTrace ?: "Error")
        }
    }
}