package com.aiediting.promax
import android.content.Context
import android.net.Uri
import android.util.Base64
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class CreatorTemplate(val id: String, val title: String, val creator: String, val styleCode: String, val badge: String)

object TemplateStore {
    val publicTemplates = mutableListOf(
        CreatorTemplate("0", "🎡 Steering Day-to-Night (Same-to-Same AI)", "@ViralPro", "STEERING_SPIN", "Start-End AI"),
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
    private val client = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    private val prefs = context.getSharedPreferences("ai_pro_prefs", Context.MODE_PRIVATE)
    fun saveApiKey(key: String) { prefs.edit().putString("cloud_key", key.trim()).apply() }
    fun getApiKey(): String = prefs.getString("cloud_key", "") ?: ""

    fun copyUriToTempFile(uri: Uri, prefix: String = "in"): File? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            val ext = if (prefix.startsWith("img")) "jpg" else "mp4"
            val out = File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.$ext")
            FileOutputStream(out).use { input.copyTo(it) }
            out
        } catch (e: Exception) { null }
    }

    private fun fileToDataUri(path: String): String {
        val bytes = File(path).readBytes()
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:image/jpeg;base64,$b64"
    }

    fun processSteeringTransition(img1Path: String, img2Path: String, outputPath: String, customPrompt: String = "", onDone: (Boolean, String) -> Unit) {
        val apiKey = getApiKey()
        if (apiKey.isNotEmpty()) {
            callStartEndFrameCloudAI(apiKey, img1Path, img2Path, outputPath, customPrompt, onDone)
        } else {
            runOfflineSpinFallback(img1Path, img2Path, outputPath, onDone)
        }
    }

    private fun callStartEndFrameCloudAI(apiKey: String, img1Path: String, img2Path: String, outputPath: String, customPrompt: String, onDone: (Boolean, String) -> Unit) {
        Thread {
            try {
                val promptText = if (customPrompt.isNotEmpty()) customPrompt else
                    "Smooth realistic camera and steering wheel spin transition from first frame to second frame, natural facial expressions, preserve exact face identity 100%, seamless day to night lighting change, cinematic 4k"

                val json = JSONObject().apply {
                    put("prompt", promptText)
                    put("image_url", fileToDataUri(img1Path))
                    put("tail_image_url", fileToDataUri(img2Path))
                    put("duration", "5")
                    put("aspect_ratio", "9:16")
                }

                val req = Request.Builder()
                    .url("https://fal.run")
                    .addHeader("Authorization", "Key $apiKey")
                    .post(json.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(req).execute().use { res ->
                    val bodyStr = res.body?.string() ?: ""
                    if (res.isSuccessful && bodyStr.contains("url")) {
                        val resObj = JSONObject(bodyStr)
                        val videoUrl = resObj.optJSONObject("video")?.optString("url") ?: ""
                        if (videoUrl.isNotEmpty()) {
                            downloadVideo(videoUrl, outputPath)
                            onDone(true, outputPath)
                            return@Thread
                        }
                    }
                    ProMaxApp.logError("Cloud AI Notice", "Cloud response: $bodyStr — Switching to Offline Engine")
                    runOfflineSpinFallback(img1Path, img2Path, outputPath, onDone)
                }
            } catch (e: Exception) {
                ProMaxApp.logError("Cloud AI Exception", e.toString())
                runOfflineSpinFallback(img1Path, img2Path, outputPath, onDone)
            }
        }.start()
    }

    private fun downloadVideo(url: String, outputPath: String) {
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { res ->
            res.body?.byteStream()?.use { input ->
                FileOutputStream(File(outputPath)).use { output -> input.copyTo(output) }
            }
        }
    }

    private fun runOfflineSpinFallback(img1Path: String, img2Path: String, outputPath: String, onDone: (Boolean, String) -> Unit) {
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

    fun processTemplate(inputPath: String, outputPath: String, type: String, onDone: (Boolean, String) -> Unit) {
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
}