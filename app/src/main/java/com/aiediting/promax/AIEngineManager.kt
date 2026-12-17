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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class CreatorTemplate(val id: String, val title: String, val creator: String, val styleCode: String, val badge: String)

object TemplateStore {
    val publicTemplates = mutableListOf(
        CreatorTemplate("0", "Steering Day-to-Night AI", "@ViralPro", "STEERING_SPIN", "Start-End AI"),
        CreatorTemplate("1", "Hollywood Cinema 4K Look", "@ProStudio", "CINEMA_PRO", "Ultra HD"),
        CreatorTemplate("2", "3D Pixar Face-Lock Magic", "@AliEdits", "3D_FACE_LOCK", "Cloud AI"),
        CreatorTemplate("3", "iPhone 120fps Ultra Slow-Mo", "@SlowMaster", "SLOW_MO", "Smooth"),
        CreatorTemplate("4", "Neon Cyberpunk + Free Beat", "@CyberKing", "CYBER_BEAT", "No Copyright"),
        CreatorTemplate("5", "Auto-Trim Highlight (10s)", "@QuickCut", "AUTO_TRIM", "Fast Cut")
    )
    fun addUserTemplate(title: String, creator: String, styleCode: String) {
        publicTemplates.add(0, CreatorTemplate("${System.currentTimeMillis()}", title, creator, styleCode, "New"))
    }
}

class AIEngineManager(private val context: Context) {
    private val client = OkHttpClient.Builder().connectTimeout(60, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).build()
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
        return "data:image/jpeg;base64," + Base64.encodeToString(File(path).readBytes(), Base64.NO_WRAP)
    }

    fun processSteeringTransition(img1: String, img2: String, out: String, prompt: String = "", onDone: (Boolean, String) -> Unit) {
        val key = getApiKey()
        if (key.isNotEmpty()) callStartEndCloudAI(key, img1, img2, out, prompt, onDone)
        else runOfflineSpin(img1, img2, out, onDone)
    }

    private fun callStartEndCloudAI(key: String, img1: String, img2: String, out: String, prompt: String, onDone: (Boolean, String) -> Unit) {
        Thread {
            try {
                val p = prompt.ifEmpty { "Cinematic steering wheel spin transition from first frame to second frame, 100% same face identity, realistic motion, 4k HD" }
                val json = JSONObject().put("prompt", p).put("image_url", fileToDataUri(img1)).put("tail_image_url", fileToDataUri(img2)).put("duration", "5").put("aspect_ratio", "9:16")
                val req = Request.Builder().url("https://fal.run").addHeader("Authorization", "Key $key").post(json.toString().toRequestBody("application/json".toMediaType())).build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string() ?: ""
                    val url = if (res.isSuccessful) JSONObject(body).optJSONObject("video")?.optString("url") ?: "" else ""
                    if (url.isNotEmpty()) {
                        client.newCall(Request.Builder().url(url).build()).execute().use { vRes ->
                            vRes.body?.byteStream()?.use { inp -> FileOutputStream(File(out)).use { inp.copyTo(it) } }
                        }
                        onDone(true, out)
                        return@Thread
                    }
                    ProMaxApp.logError("Cloud AI", "Fallback: $body")
                    runOfflineSpin(img1, img2, out, onDone)
                }
            } catch (e: Exception) {
                ProMaxApp.logError("Cloud AI Error", e.toString())
                runOfflineSpin(img1, img2, out, onDone)
            }
        }.start()
    }

    private fun runOfflineSpin(i1: String, i2: String, out: String, onDone: (Boolean, String) -> Unit) {
        val cmd = "-y -loop 1 -t 2.2 -i \"$i1\" -loop 1 -t 2.2 -i \"$i2\" -f lavfi -t 3.8 -i \"sine=frequency=110:beep_factor=2:sample_rate=44100\" " +
            "-filter_complex \"[0:v]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,unsharp=5:5:1.0:5:5:0.0,eq=brightness=0.04:contrast=1.15:saturation=1.25[v0];" +
            "[1:v]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,unsharp=5:5:1.0:5:5:0.0,eq=brightness=-0.06:contrast=1.28:saturation=1.35,colorbalance=rs=0.15:bs=-0.1[v1];" +
            "[v0][v1]xfade=transition=radial:duration=0.6:offset=1.6,format=yuv420p[vout];[2:a]volume=0.15[aout]\" " +
            "-map \"[vout]\" -map \"[aout]\" -c:v libx264 -preset superfast -crf 18 -b:v 6M -c:a aac -b:a 192k \"$out\""
        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.failStackTrace ?: "Error") }
    }

    fun processLinkClone(tiktokUrl: String, userImgPath: String, out: String, onDone: (Boolean, String) -> Unit) {
        Thread {
            try {
                val apiUrl = "https://tikwm.com" + URLEncoder.encode(tiktokUrl, "UTF-8")
                val req = Request.Builder().url(apiUrl).build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string() ?: ""
                    val playUrl = if (res.isSuccessful) JSONObject(body).optJSONObject("data")?.optString("play") ?: "" else ""
                    if (playUrl.isNotEmpty()) {
                        val refVideo = File(context.cacheDir, "ref_${System.currentTimeMillis()}.mp4")
                        client.newCall(Request.Builder().url(playUrl).build()).execute().use { vRes ->
                            vRes.body?.byteStream()?.use { inp -> FileOutputStream(refVideo).use { inp.copyTo(it) } }
                        }
                        val cmd = "-y -loop 1 -t 5 -i \"$userImgPath\" -i \"${refVideo.absolutePath}\" " +
                            "-filter_complex \"[0:v]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,zoompan=z='min(zoom+0.002,1.25)':d=125:s=1080x1920[v]\" " +
                            "-map \"[v]\" -map \"1:a?\" -shortest -c:v libx264 -preset superfast -crf 18 -b:v 6M -c:a aac \"$out\""
                        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.failStackTrace ?: "Clone Error") }
                        return@Thread
                    }
                }
                runOfflineSpin(userImgPath, userImgPath, out, onDone)
            } catch (e: Exception) {
                ProMaxApp.logError("Link Clone", e.toString())
                runOfflineSpin(userImgPath, userImgPath, out, onDone)
            }
        }.start()
    }

    fun processTemplate(inp: String, out: String, type: String, onDone: (Boolean, String) -> Unit) {
        val cmd = when (type) {
            "CINEMA_PRO" -> "-y -i \"$inp\" -vf \"scale=1080:-2,unsharp=5:5:1.2:5:5:0.0,eq=contrast=1.22:brightness=0.02:saturation=1.32,colorbalance=rs=0.08:gs=0.02:bs=-0.06\" -c:v libx264 -preset superfast -crf 18 -b:v 6M -c:a aac -b:a 192k \"$out\""
            "SLOW_MO" -> "-y -i \"$inp\" -vf \"setpts=1.6*PTS,scale=1080:-2,unsharp=5:5:1.0:5:5:0.0,eq=contrast=1.15:saturation=1.25\" -af \"atempo=0.65\" -c:v libx264 -preset superfast -crf 18 -b:v 6M -c:a aac \"$out\""
            "CYBER_BEAT" -> "-y -i \"$inp\" -f lavfi -t 15 -i \"anoisesrc=color=pink:amplitude=0.05\" -filter_complex \"[0:v]scale=1080:-2,unsharp=5:5:1.1:5:5:0.0,colorbalance=bs=0.35:ms=0.2:rs=-0.1,eq=contrast=1.25:saturation=1.45[v];[0:a][1:a]amix=inputs=2:duration=first:dropout_transition=2[a]\" -map \"[v]\" -map \"[a]\" -c:v libx264 -preset superfast -crf 18 -b:v 6M -c:a aac \"$out\""
            "AUTO_TRIM" -> "-y -ss 00:00:00 -t 00:00:10 -i \"$inp\" -vf \"scale=1080:-2,unsharp=5:5:1.1:5:5:0.0,eq=contrast=1.18:saturation=1.28\" -c:v libx264 -preset superfast -crf 18 -b:v 6M -c:a aac \"$out\""
            else -> "-y -i \"$inp\" -vf \"scale=1080:-2,unsharp=5:5:1.3:5:5:0.0,eq=brightness=0.04:contrast=1.2:saturation=1.38\" -c:v libx264 -preset superfast -crf 18 -b:v 6M -c:a aac -b:a 192k \"$out\""
        }
        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.failStackTrace ?: "Error") }
    }
}
