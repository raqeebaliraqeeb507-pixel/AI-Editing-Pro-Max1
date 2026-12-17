package com.aiediting.promax
import android.content.Context
import android.net.Uri
import android.os.Environment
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

data class CreatorTemplate(val id: String, val title: String, val creator: String, val category: String, val styleCode: String, val badge: String)

object TemplateStore {
    val publicTemplates = mutableListOf<CreatorTemplate>()
    init { if (publicTemplates.isEmpty()) load120UnseenTemplates() }
    private fun load120UnseenTemplates() {
        val base = listOf(
            Triple("Zero-Gravity Cyber Portal", "Sci-Fi", "PORTAL_ZOOM"),
            Triple("Lightning God Thunder Entry", "Action", "THUNDER_FLASH"),
            Triple("Diamond Hologram 3D Prism", "3D AI", "HOLOGRAM_3D"),
            Triple("Phoenix Fire Aura Morph", "Fantasy", "FIRE_AURA"),
            Triple("UFO Alien Beam Levitation", "Sci-Fi", "ALIEN_BEAM"),
            Triple("Royal Mughal Gold Emperor", "Luxury", "ROYAL_GOLD"),
            Triple("Underwater Atlantis Glow", "Magic", "ATLANTIS_BLUE"),
            Triple("Frozen Ice Queen Crystal", "Magic", "ICE_CRYSTAL"),
            Triple("Hyper-Speed Warp Tunnel", "Velocity", "WARP_SPEED"),
            Triple("Anime Samurai Neon Slash", "3D AI", "SAMURAI_NEON"),
            Triple("Volcanic Lava Edge Cinema", "Action", "FIRE_AURA"),
            Triple("Steering Day-to-Night Spin", "2-Photo", "STEERING_SPIN")
        )
        val eds = listOf("Unseen v1", "Viral AI", "First Look", "2026 Pro", "Ultra 8K", "Exclusive", "Next-Gen", "Trending", "Master", "Creator")
        var idx = 1
        for (ed in eds) for ((name, cat, code) in base) {
            val label = if (idx <= 12) name else "$name ($ed)"
            publicTemplates.add(CreatorTemplate("$idx", label, "@AIStudio", cat, code, "Unseen AI"))
            idx++
        }
    }
    fun addUserTemplate(title: String, creator: String, cat: String = "Custom", styleCode: String = "ROYAL_GOLD") {
        publicTemplates.add(0, CreatorTemplate("${System.currentTimeMillis()}", title, creator, cat, styleCode, "Creator"))
    }
}

class AIEngineManager(private val context: Context) {
    private val client = OkHttpClient.Builder().connectTimeout(60, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).build()
    private val prefs = context.getSharedPreferences("ai_pro_prefs", Context.MODE_PRIVATE)
    fun saveApiKey(key: String) { prefs.edit().putString("cloud_key", key.trim()).apply() }
    fun getApiKey(): String = prefs.getString("cloud_key", "") ?: ""
    fun saveCreatorAccount(name: String, bio: String) { prefs.edit().putString("c_name", name).putString("c_bio", bio).apply() }
    fun getCreatorName(): String = prefs.getString("c_name", "") ?: ""

    fun copyMediaToTempFile(uri: Uri): Pair<File, Boolean>? {
        return try {
            val mime = context.contentResolver.getType(uri) ?: ""
            val isImage = mime.startsWith("image/")
            val ext = if (isImage) "jpg" else "mp4"
            val input = context.contentResolver.openInputStream(uri) ?: return null
            val out = File(context.cacheDir, "media_${System.currentTimeMillis()}.$ext")
            FileOutputStream(out).use { input.copyTo(it) }
            Pair(out, isImage)
        } catch (e: Exception) { null }
    }

    fun exportToPublicGallery(cacheFile: File): File? {
        return try {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "AIEditingProMax")
            if (!dir.exists()) dir.mkdirs()
            val dest = File(dir, "AIPro_${System.currentTimeMillis()}.mp4")
            cacheFile.copyTo(dest, overwrite = true)
            dest
        } catch (e: Exception) { null }
    }

    private fun fileToDataUri(path: String): String = "data:image/jpeg;base64," + Base64.encodeToString(File(path).readBytes(), Base64.NO_WRAP)

    fun processSteeringTransition(img1: String, img2: String, out: String, prompt: String = "", onDone: (Boolean, String) -> Unit) {
        val key = getApiKey()
        if (key.isNotEmpty()) callStartEndCloudAI(key, img1, img2, out, prompt, onDone) else runOfflineSpin(img1, img2, out, onDone)
    }

    private fun callStartEndCloudAI(key: String, img1: String, img2: String, out: String, prompt: String, onDone: (Boolean, String) -> Unit) {
        Thread {
            try {
                val p = prompt.ifEmpty { "Cinematic steering wheel spin transition, 100% same face identity, realistic motion, 4k HD" }
                val json = JSONObject().put("prompt", p).put("image_url", fileToDataUri(img1)).put("tail_image_url", fileToDataUri(img2)).put("duration", "5").put("aspect_ratio", "9:16")
                val req = Request.Builder().url("https://fal.run").addHeader("Authorization", "Key $key").post(json.toString().toRequestBody("application/json".toMediaType())).build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string() ?: ""
                    val url = if (res.isSuccessful) JSONObject(body).optJSONObject("video")?.optString("url") ?: "" else ""
                    if (url.isNotEmpty()) {
                        client.newCall(Request.Builder().url(url).build()).execute().use { vRes ->
                            vRes.body?.byteStream()?.use { inp -> FileOutputStream(File(out)).use { inp.copyTo(it) } }
                        }
                        onDone(true, out); return@Thread
                    }
                    runOfflineSpin(img1, img2, out, onDone)
                }
            } catch (e: Exception) { runOfflineSpin(img1, img2, out, onDone) }
        }.start()
    }

    private fun runOfflineSpin(i1: String, i2: String, out: String, onDone: (Boolean, String) -> Unit) {
        val cmd = "-y -loop 1 -t 2.2 -i \"$i1\" -loop 1 -t 2.2 -i \"$i2\" -filter_complex \"[0:v]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,unsharp=5:5:1.0:5:5:0.0,eq=brightness=0.04:contrast=1.15:saturation=1.25[v0];[1:v]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,unsharp=5:5:1.0:5:5:0.0,eq=brightness=-0.06:contrast=1.28:saturation=1.35,colorbalance=rs=0.15:bs=-0.1[v1];[v0][v1]xfade=transition=radial:duration=0.6:offset=1.6,format=yuv420p[vout]\" -map \"[vout]\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 \"$out\""
        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.allLogsAsString ?: "FFmpeg Failed") }
    }

    fun processLinkClone(tiktokUrl: String, userImgPath: String, out: String, onDone: (Boolean, String) -> Unit) {
        Thread {
            try {
                val apiUrl = "https://tikwm.com" + URLEncoder.encode(tiktokUrl, "UTF-8")
                client.newCall(Request.Builder().url(apiUrl).build()).execute().use { res ->
                    val body = res.body?.string() ?: ""
                    val playUrl = if (res.isSuccessful) JSONObject(body).optJSONObject("data")?.optString("play") ?: "" else ""
                    if (playUrl.isNotEmpty()) {
                        val refVideo = File(context.cacheDir, "ref_${System.currentTimeMillis()}.mp4")
                        client.newCall(Request.Builder().url(playUrl).build()).execute().use { vRes ->
                            vRes.body?.byteStream()?.use { inp -> FileOutputStream(refVideo).use { inp.copyTo(it) } }
                        }
                        val cmd = "-y -loop 1 -t 5 -i \"$userImgPath\" -i \"${refVideo.absolutePath}\" -filter_complex \"[0:v]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,zoompan=z='min(zoom+0.002,1.25)':d=125:s=1080x1920[v]\" -map \"[v]\" -map \"1:a?\" -shortest -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a aac \"$out\""
                        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.failStackTrace ?: "Clone Error") }
                        return@Thread
                    }
                }
                runOfflineSpin(userImgPath, userImgPath, out, onDone)
            } catch (e: Exception) { runOfflineSpin(userImgPath, userImgPath, out, onDone) }
        }.start()
    }

    fun processMediaTemplate(inp: String, isImage: Boolean, out: String, type: String, onDone: (Boolean, String) -> Unit) {
        val grade = when (type) {
            "PORTAL_ZOOM" -> "unsharp=5:5:1.3:5:5:0.0,colorbalance=bs=0.4:ms=0.25:rs=-0.15,eq=contrast=1.28:saturation=1.5"
            "THUNDER_FLASH" -> "unsharp=5:5:1.4:5:5:0.0,eq=brightness=0.08:contrast=1.35:saturation=1.4,colorbalance=bs=0.3:gs=0.1"
            "HOLOGRAM_3D" -> "unsharp=5:5:1.3:5:5:0.0,colorbalance=gs=0.25:bs=0.35:rs=0.1,eq=contrast=1.25:saturation=1.45"
            "FIRE_AURA" -> "unsharp=5:5:1.2:5:5:0.0,colorbalance=rs=0.4:gs=0.15:bs=-0.25,eq=contrast=1.3:saturation=1.5"
            else -> "unsharp=5:5:1.2:5:5:0.0,eq=contrast=1.24:brightness=0.03:saturation=1.36"
        }
        val cmd = if (isImage) "-y -loop 1 -t 4 -i \"$inp\" -vf \"scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,zoompan=z='min(zoom+0.0025,1.25)':d=100:s=1080x1920,$grade,format=yuv420p\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 \"$out\""
        else if (type == "WARP_SPEED") "-y -i \"$inp\" -vf \"setpts=2.0*PTS,scale=1080:-2,$grade\" -af \"atempo=0.6\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a aac \"$out\""
        else "-y -i \"$inp\" -vf \"scale=1080:-2,$grade\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a aac -b:a 192k \"$out\""
        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.allLogsAsString ?: "FFmpeg Failed") }
    }

    fun applyCustomFilterAndAdjust(inp: String, isImage: Boolean, out: String, filterName: String, brightness: Float, contrast: Float, saturation: Float, onDone: (Boolean, String) -> Unit) {
        val tone = when (filterName) {
            "Teal & Orange" -> "colorbalance=rs=0.25:gs=0.05:bs=-0.25,"
            "Tokyo Night" -> "colorbalance=bs=0.38:ms=0.22:rs=-0.15,"
            "Golden Hour" -> "colorbalance=rs=0.32:gs=0.18:bs=-0.20,"
            "B&W Noir" -> "hue=s=0,"
            "Cyber Neon" -> "colorbalance=bs=0.40:rs=0.25:gs=-0.10,"
            "Emerald Cinema" -> "colorbalance=gs=0.32:bs=0.15:rs=-0.18,"
            "Retro 90s" -> "colorchannelmixer=.393:.769:.189:0:.349:.686:.168:0:.272:.534:.131,"
            else -> "colorbalance=bs=0.35:gs=0.20:rs=-0.12,"
        }
        val vf = "${tone}unsharp=5:5:1.1:5:5:0.0,eq=brightness=$brightness:contrast=$contrast:saturation=$saturation"
        val cmd = if (isImage) "-y -loop 1 -t 4 -i \"$inp\" -vf \"scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,$vf,format=yuv420p\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 \"$out\""
        else "-y -i \"$inp\" -vf \"scale=1080:-2,$vf\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a aac -b:a 192k \"$out\""
        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.allLogsAsString ?: "Filter Failed") }
    }

    fun applySpeedAndDuplicate(inp: String, out: String, speed: Float, duplicate: Boolean, onDone: (Boolean, String) -> Unit) {
        val pts = String.format(java.util.Locale.US, "%.2f", 1.0f / speed.coerceIn(0.25f, 2.0f))
        val atempo = String.format(java.util.Locale.US, "%.2f", speed.coerceIn(0.5f, 2.0f))
        val loop = if (duplicate) "-stream_loop 1 " else ""
        val cmd = "-y $loop-i \"$inp\" -vf \"setpts=$pts*PTS,scale=1080:-2\" -af \"atempo=$atempo\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a aac \"$out\""
        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.allLogsAsString ?: "Speed Failed") }
    }

    fun applyProStudioTool(inp: String, out: String, toolType: String, param: String = "", onDone: (Boolean, String) -> Unit) {
        val cmd = when (toolType) {
            "MUTE" -> "-y -i \"$inp\" -c:v copy -an \"$out\""
            "ADD_TEXT" -> {
                val safeTxt = param.replace(":", " ").replace("'", "")
                "-y -i \"$inp\" -vf \"scale=1080:-2,drawtext=text='$safeTxt':fontcolor=white:fontsize=54:box=1:boxcolor=black@0.65:boxborderw=14:x=(w-text_w)/2:y=h-260\" -c:v libx264 -preset superfast -crf 18 -c:a copy \"$out\""
            }
            "VIRAL_HOOK" -> "-y -i \"$inp\" -vf \"scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,zoompan=z='if(lte(on,75),min(zoom+0.004,1.3),1.0)':d=1:s=1080x1920,unsharp=5:5:1.3:5:5:0.0\" -c:v libx264 -preset superfast -crf 18 -c:a copy \"$out\""
            "DEEP_VOICE" -> "-y -i \"$inp\" -vf \"scale=1080:-2\" -af \"asetrate=44100*0.8,aresample=44100,atempo=1.15\" -c:v copy -c:a aac \"$out\""
            "CHIPMUNK_VOICE" -> "-y -i \"$inp\" -vf \"scale=1080:-2\" -af \"asetrate=44100*1.35,aresample=44100,atempo=0.8\" -c:v copy -c:a aac \"$out\""
            "8K_FACE_GLOW" -> "-y -i \"$inp\" -vf \"scale=1080:-2,unsharp=7:7:1.5:7:7:0.0,eq=brightness=0.05:contrast=1.25:saturation=1.35\" -c:v libx264 -preset superfast -crf 17 -b:v 8M -c:a copy \"$out\""
            "BLUR_BG" -> "-y -i \"$inp\" -filter_complex \"[0:v]scale=1080:1920,boxblur=20:5[bg];[0:v]scale=1080:-2[fg];[bg][fg]overlay=(W-w)/2:(H-h)/2\" -c:v libx264 -preset superfast -crf 18 -c:a copy \"$out\""
            else -> "-y -stream_loop 1 -i \"$inp\" -c:v libx264 -preset superfast -crf 18 -c:a aac \"$out\""
        }
        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.allLogsAsString ?: "Tool Failed") }
    }

    fun mixCustomAudio(videoPath: String, audioPath: String, out: String, onDone: (Boolean, String) -> Unit) {
        val cmd = "-y -i \"$videoPath\" -i \"$audioPath\" -map 0:v:0 -map 1:a:0 -shortest -c:v copy -c:a aac -b:a 192k \"$out\""
        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.failStackTrace ?: "Audio Error") }
    }

    fun applyAdvancedEdit(inp: String, out: String, mode: String, p1: String = "", p2: String = "", onDone: (Boolean, String) -> Unit) {
        val cmd = when (mode) {
            "TRIM" -> "-y -ss $p1 -t $p2 -i \"$inp\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a aac \"$out\""
            "ROTATE" -> "-y -i \"$inp\" -vf \"transpose=1,scale=1080:-2\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a copy \"$out\""
            "FLIP" -> "-y -i \"$inp\" -vf \"hflip,scale=1080:-2\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a copy \"$out\""
            "COLOR_TEXT" -> {
                val safe = p1.replace(":", " ").replace("'", "")
                val col = p2.ifEmpty { "white" }
                "-y -i \"$inp\" -vf \"scale=1080:-2,drawtext=text='$safe':fontcolor=$col:fontsize=58:box=1:boxcolor=black@0.7:boxborderw=16:x=(w-text_w)/2:y=h-280\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a copy \"$out\""
            }
            "RATIO_16_9" -> "-y -i \"$inp\" -vf \"scale=1920:1080:force_original_aspect_ratio=decrease,pad=1920:1080:(ow-iw)/2:(oh-ih)/2:black\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a copy \"$out\""
            else -> "-y -i \"$inp\" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -crf 23 -c:a copy \"$out\""
        }
        FFmpegKit.executeAsync(cmd) { s -> if (ReturnCode.isSuccess(s.returnCode)) onDone(true, out) else onDone(false, s.allLogsAsString ?: "Edit Failed") }
    }
}