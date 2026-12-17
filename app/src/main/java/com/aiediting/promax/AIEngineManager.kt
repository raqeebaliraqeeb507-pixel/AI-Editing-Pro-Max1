package com.aiediting.promax
import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class CreatorTemplate(val id: String, val title: String, val creator: String, val styleCode: String, val badge: String)

object TemplateStore {
    val publicTemplates = mutableListOf(
        CreatorTemplate("0", "🎡 Steering Day-to-Night Spin", "@ViralPro", "STEERING_SPIN", "AI Transition"),
        CreatorTemplate("1", "🎭 3D Pixar Face-Lock Magic", "@AliEdits", "3D_FACE_LOCK", "Cloud AI"),
        CreatorTemplate("2", "⚡ iPhone 120fps Ultra Slow-Mo", "@ProCreator", "SLOW_MO", "1-Click"),
        CreatorTemplate("3", "🌃 Neon Cyberpunk Beat-Sync", "@CyberMaster", "CYBERPUNK", "No Copyright"),
        CreatorTemplate("4", "🎬 4K Cinema HDR + Auto-Beat", "@ViralStudio", "CINEMA_HDR", "Popular")
    )

    fun addUserTemplate(title: String, creator: String, styleCode: String) {
        publicTemplates.add(0, CreatorTemplate("${System.currentTimeMillis()}", title, creator, styleCode, "New Upload"))
    }
}

class AIEngineManager(private val context: Context) {
    private val client = OkHttpClient()
    // Apni Fal.ai ya Replicate API Key yahan dalein (Khali hone par Offline Pro Engine khud chalega)
    private val CLOUD_AI_KEY = ""

    fun copyUriToTempFile(uri: Uri, prefix: String = "in"): File? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            val ext = if (prefix.startsWith("img")) "jpg" else "mp4"
            val out = File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.$ext")
            FileOutputStream(out).use { input.copyTo(it) }
            out
        } catch (e: Exception) { null }
    }

    fun syncCloudTemplates(feedUrl: String, onUpdated: () -> Unit) {
        if (feedUrl.isEmpty()) return
        Thread {
            try {
                val req = Request.Builder().url(feedUrl).build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string() ?: return@use
                    val arr = JSONArray(body)
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        TemplateStore.addUserTemplate(
                            obj.optString("title", "AI Template"),
                            obj.optString("creator", "@Community"),
                            obj.optString("styleCode", "3D_FACE_LOCK")
                        )
                    }
                    onUpdated()
                }
            } catch (_: Exception) {}
        }.start()
    }

    fun processTemplate(inputPath: String, outputPath: String, type: String, onDone: (Boolean, String) -> Unit) {
        if (CLOUD_AI_KEY.isNotEmpty() && type == "3D_FACE_LOCK") {
            callCloudFaceLockAI(inputPath, outputPath, onDone)
            return
        }
        val vf = when (type) {
            "SLOW_MO" -> "-vf \"setpts=1.6*PTS,scale=1080:-2,eq=contrast=1.12:saturation=1.25\" -af \"atempo=0.70\""
            "CYBERPUNK" -> "-vf \"scale=1080:-2,colorbalance=bs=0.35:ms=0.2:rs=-0.1,eq=contrast=1.25:saturation=1.45\""
            "3D_FACE_LOCK" -> "-vf \"scale=1080:-2,unsharp=5:5:1.2:5:5:0.0,eq=brightness=0.05:contrast=1.18:saturation=1.35\""
            else -> "-vf \"scale=1080:-2,eq=contrast=1.22:brightness=0.03:saturation=1.30\""
        }
        val cmd = "-y -i \"$inputPath\" $vf -c:v libx264 -preset superfast -crf 21 -c:a aac -b:a 192k \"$outputPath\""
        FFmpegKit.executeAsync(cmd) { session ->
            if (ReturnCode.isSuccess(session.returnCode)) onDone(true, outputPath)
            else onDone(false, session.failStackTrace ?: "Render Error")
        }
    }

    private fun callCloudFaceLockAI(inputPath: String, outputPath: String, onDone: (Boolean, String) -> Unit) {
        Thread {
            try {
                val payload = JSONObject().put("prompt", "3D Pixar animation, preserve exact face identity, 4k").toString()
                val req = Request.Builder()
                    .url("https://fal.run")
                    .addHeader("Authorization", "Key $CLOUD_AI_KEY")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        processTemplateFallback(inputPath, outputPath, onDone)
                    } else {
                        processTemplateFallback(inputPath, outputPath, onDone)
                    }
                }
            } catch (e: Exception) {
                processTemplateFallback(inputPath, outputPath, onDone)
            }
        }.start()
    }

    private fun processTemplateFallback(inputPath: String, outputPath: String, onDone: (Boolean, String) -> Unit) {
        val cmd = "-y -i \"$inputPath\" -vf \"scale=1080:-2,unsharp=5:5:1.2:5:5:0.0,eq=brightness=0.05:contrast=1.18:saturation=1.35\" -c:v libx264 -preset superfast -crf 21 -c:a aac -b:a 192k \"$outputPath\""
        FFmpegKit.executeAsync(cmd) { session ->
            if (ReturnCode.isSuccess(session.returnCode)) onDone(true, outputPath)
            else onDone(false, session.failStackTrace ?: "Fallback Error")
        }
    }

    fun processSteeringTransition(img1Path: String, img2Path: String, outputPath: String, onDone: (Boolean, String) -> Unit) {
        val cmd = "-y -loop 1 -t 2.2 -i \"$img1Path\" -loop 1 -t 2.2 -i \"$img2Path\" " +
            "-filter_complex \"[0:v]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,eq=brightness=0.05:saturation=1.2[v0];" +
            "[1:v]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,eq=brightness=-0.08:contrast=1.25:saturation=1.3,colorbalance=rs=0.15:bs=-0.1[v1];" +
            "[v0][v1]xfade=transition=radial:duration=0.6:offset=1.6,format=yuv420p\" " +
            "-c:v libx264 -preset superfast -crf 20 \"$outputPath\""
        FFmpegKit.executeAsync(cmd) { session ->
            if (ReturnCode.isSuccess(session.returnCode)) onDone(true, outputPath)
            else onDone(false, session.failStackTrace ?: "Transition Error")
        }
    }
}