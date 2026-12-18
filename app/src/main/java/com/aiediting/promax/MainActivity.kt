package com.aiediting.promax
import android.Manifest
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.*
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aiediting.promax.databinding.ActivityMainBinding
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val aiManager by lazy { AIEngineManager(this) }
    private var mediaPath: String? = null
    private var isImageSelected = false
    private var outFile: File? = null
    private var lastVoicePrompt = ""
    private var pendingCloneUrl = ""
    private var pendingAutoTpl: String? = null
    private var activeFilter = "Normal"

    private val pickMedia = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            aiManager.copyMediaToTempFile(it)?.let { (f, isImg) ->
                mediaPath = f.absolutePath; isImageSelected = isImg; outFile = null
                binding.homeScreenContainer.visibility = View.GONE; binding.editorScreenContainer.visibility = View.VISIBLE
                binding.trackVideoLabel.text = "🎞️ ${f.name}"
                val auto = pendingAutoTpl; pendingAutoTpl = null
                if (auto != null) { runTpl(auto, "AI Effect"); return@let }
                binding.liveFilterOverlay.setBackgroundColor(Color.TRANSPARENT)
                binding.tvActiveEffectBadge.text = "🎬 Original HD • Playing"
                binding.tvNoProjects.text = "📁 Last Project: ${f.name} (تبدیلیاں محفوظ)"
                if (isImg) { binding.videoPreview.visibility = View.GONE; binding.imagePreview.visibility = View.VISIBLE; binding.imagePreview.setImageURI(Uri.fromFile(f)) }
                else {
                    binding.imagePreview.visibility = View.GONE
                    binding.videoPreview.visibility = View.VISIBLE
                    binding.videoPreview.setOnPreparedListener { mp -> mp.isLooping = true; mp.start() }
                    binding.videoPreview.setOnCompletionListener { binding.videoPreview.start() }
                    binding.videoPreview.setOnClickListener { if (binding.videoPreview.isPlaying) binding.videoPreview.pause() else binding.videoPreview.start() }
                    binding.videoPreview.setVideoPath(mediaPath)
                    binding.videoPreview.start()
                }
            }
        }
    }

    private val pickAudio = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            val vInp = outFile?.absolutePath ?: mediaPath ?: return@let
            val aFile = aiManager.copyMediaToTempFile(it)?.first ?: return@let
            val out = File(cacheDir, "AudioMix_${System.currentTimeMillis()}.mp4")
            binding.tvExportTitle.text = "🎵 Adding Audio..."; binding.exportOverlay.visibility = View.VISIBLE
            aiManager.mixCustomAudio(vInp, aFile.absolutePath, out.absolutePath) { ok, msg -> runOnUiThread {
                binding.exportOverlay.visibility = View.GONE; if (ok) showFinalPreview(out, "Custom Audio") else showErr("Audio", msg)
            }}
        }
    }

    private val pickTwoImages = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.size < 2) return@registerForActivityResult
        val p1 = aiManager.copyMediaToTempFile(uris[0])?.first; val p2 = aiManager.copyMediaToTempFile(uris[1])?.first
        if (p1 != null && p2 != null) { binding.homeScreenContainer.visibility = View.GONE; binding.editorScreenContainer.visibility = View.VISIBLE; runSpin(p1.absolutePath, p2.absolutePath, lastVoicePrompt) }
    }

    private val pickClonePhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { aiManager.copyMediaToTempFile(it)?.first?.let { f ->
            binding.homeScreenContainer.visibility = View.GONE; binding.editorScreenContainer.visibility = View.VISIBLE
            val out = File(cacheDir, "Clone_${System.currentTimeMillis()}.mp4")
            binding.tvExportTitle.text = "Applying AI effects... 40%"; binding.exportOverlay.visibility = View.VISIBLE
            aiManager.processLinkClone(pendingCloneUrl, f.absolutePath, out.absolutePath) { ok, msg -> runOnUiThread {
                binding.exportOverlay.visibility = View.GONE; if (ok) showFinalPreview(out, "Link Clone") else showErr("Clone", msg)
            }}
        }}
    }

    private val voiceInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val txt = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@registerForActivityResult
            if (!SafetyGuard.isPromptSafe(txt)) return@registerForActivityResult
            lastVoicePrompt = txt; val low = txt.lowercase()
            when {
                low.contains("steering") || low.contains("spin") || low.contains("رات") -> pickTwoImages.launch("image/*")
                low.contains("slow") || low.contains("سلو") || low.contains("स्लो") -> triggerTpl("WARP_SPEED", "Slow-Mo 2x")
                else -> triggerTpl("ROYAL_GOLD", "Cinema 4K")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { binding = ActivityMainBinding.inflate(layoutInflater); setContentView(binding.root); setupUI() }
        catch (e: Exception) { setContentView(TextView(this).apply { text = "Error:\n${e.stackTraceToString()}"; setTextColor(Color.RED); setPadding(32, 64, 32, 32) }) }
    }

    private fun setupUI() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)

        binding.btnCloseTplPreview.setOnClickListener {
            binding.templatePreviewOverlay.visibility = View.GONE
            binding.homeScreenContainer.visibility = View.VISIBLE
        }
        binding.btnUseSelectedTemplate.setOnClickListener {
            val t = selectedPreviewTemplate ?: return@setOnClickListener
            binding.templatePreviewOverlay.visibility = View.GONE
            binding.homeScreenContainer.visibility = View.VISIBLE
            if (t.styleCode == "STEERING_SPIN") {
                lastVoicePrompt = ""
                pickTwoImages.launch("image/*")
            } else {
                pendingAutoTpl = t.styleCode
                pickMedia.launch(arrayOf("video/*", "image/*"))
            }
        }
        binding.navEdit.setOnClickListener {
            binding.editTopHeroSection.visibility = View.VISIBLE
            binding.etSearchTemplate.visibility = View.GONE
            binding.templateGridContainer.visibility = View.GONE
            binding.navEdit.setTextColor(Color.parseColor("#00F2EA"))
            binding.navTemplates.setTextColor(Color.parseColor("#9CA3AF"))
        }
        generate100Templates()
        binding.navTemplates.setOnClickListener {
            generate100Templates()
            binding.editTopHeroSection.visibility = View.GONE
            binding.etSearchTemplate.visibility = View.VISIBLE
            binding.templateGridContainer.visibility = View.VISIBLE
            binding.navEdit.setTextColor(Color.parseColor("#9CA3AF"))
            binding.navTemplates.setTextColor(Color.parseColor("#00F2EA"))
        }
        binding.cardNewVideo.setOnClickListener { pendingAutoTpl = null; pickMedia.launch(arrayOf("video/*", "image/*")) }
        binding.homePhoto.setOnClickListener { pendingAutoTpl = null; pickMedia.launch(arrayOf("image/*")) }
        binding.homeVoice.setOnClickListener { startMic() }
        binding.homeClone.setOnClickListener { openCloneDialog() }
        binding.homeSpin.setOnClickListener { lastVoicePrompt = ""; pickTwoImages.launch("image/*") }
        binding.navEdit.setOnClickListener { if (mediaPath != null) { binding.homeScreenContainer.visibility = View.GONE; binding.editorScreenContainer.visibility = View.VISIBLE } else pickMedia.launch(arrayOf("video/*", "image/*")) }
        generate100Templates()
        binding.navTemplates.setOnClickListener {
            generate100Templates(); binding.etSearchTemplate.requestFocus() }
        binding.navAiLab.setOnClickListener { openGenerateMenu() }
        binding.navMe.setOnClickListener { openAccountDialog() }
        binding.btnHomeAccount.setOnClickListener { openAccountDialog() }
        binding.btnBackHome.setOnClickListener { binding.editorScreenContainer.visibility = View.GONE; binding.homeScreenContainer.visibility = View.VISIBLE }
        binding.btnPlayPause.setOnClickListener { if (binding.videoPreview.isPlaying) binding.videoPreview.pause() else binding.videoPreview.start() }

        binding.btnMuteClip.setOnClickListener { runStudioTool("MUTE", "", "Muted Clip") }
        binding.btnTrackAddAudio.setOnClickListener { pickAudio.launch("audio/*") }
        binding.btnTrackAddText.setOnClickListener { openTextDialog() }

        binding.toolEdit.setOnClickListener { showSubTools(listOf("Split/Trim" to { openTrimDialog() }, "Speed (0.25x-2x)" to { openSpeedDialog() }, "Duplicate 2x" to { runStudioTool("DUPLICATE", "", "Duplicated 2x") }, "Rotate 90°" to { runAdvEdit("ROTATE", "", "", "Rotated 90°") }, "Mirror Flip" to { runAdvEdit("FLIP", "", "", "Flipped") })) }
        binding.toolViralHook.setOnClickListener { runStudioTool("VIRAL_HOOK", "", "3s Viral Hook") }
        binding.toolVoiceDub.setOnClickListener { openVoiceDubMenu() }
        binding.toolFaceGlow.setOnClickListener { runStudioTool("8K_FACE_GLOW", "", "8K Face Glow") }
        binding.toolFilters.setOnClickListener { togglePanel(binding.panelFilters) }
        binding.toolAdjust.setOnClickListener { togglePanel(binding.panelAdjust) }
        binding.toolText.setOnClickListener { showSubTools(listOf("White Text" to { openTextDialog() }, "Gold Text" to { runAdvEdit("COLOR_TEXT", "AI PRO MAX", "yellow", "Gold Text") }, "Neon Text" to { runAdvEdit("COLOR_TEXT", "TRENDING 2026", "cyan", "Neon Text") }, "King Badge" to { runAdvEdit("COLOR_TEXT", "KING EDITION", "gold", "King Badge") })) }
        binding.toolAudio.setOnClickListener { showSubTools(listOf("Pick Music" to { pickAudio.launch("audio/*") }, "Deep Voice" to { runStudioTool("DEEP_VOICE", "", "Deep Voice") }, "Funny Voice" to { runStudioTool("CHIPMUNK_VOICE", "", "Funny Voice") }, "Mute Video" to { runStudioTool("MUTE", "", "Muted") })) }
        binding.toolGenMedia.setOnClickListener { openGenerateMenu() }
        binding.toolBg.setOnClickListener { showSubTools(listOf("Blur BG" to { runStudioTool("BLUR_BG", "", "Blur Background") }, "9:16 TikTok" to { runStudioTool("RATIO_9_16", "", "9:16 TikTok") }, "16:9 YouTube" to { runAdvEdit("RATIO_16_9", "", "", "16:9 YouTube") }, "1:1 Insta" to { runStudioTool("RATIO_1_1", "", "1:1 Square") })) }

        binding.btnApplyAdjust.setOnClickListener { applyCustomSettings() }
        binding.btnPublishEdit.setOnClickListener { publishCurrentEditAsTemplate() }

        binding.btnThreeLines.setOnClickListener {
            val err = ProMaxApp.errorLogs.joinToString("\n---\n").ifEmpty { "No Errors! All tools ready." }
            AlertDialog.Builder(this).setTitle("Diagnostics").setMessage(err).setPositiveButton("AI Key") { _, _ -> openKeyDialog() }.setNegativeButton("Close", null).show()
        }
        binding.btnHelpGuide.setOnClickListener {
            AlertDialog.Builder(this).setTitle("اردو گائیڈ")
                .setMessage("1. '+ New project' دبا کر ویڈیو یا تصویر چنیں۔\n2. Viral Hook, Voice Dub, 8K Face, Filters اور Adjust استعمال کریں۔\n3. اوپر 'Export' دبائیں!")
                .setPositiveButton("سمجھ آ گیا", null).show()
        }

        build56ProFilters()
        buildTemplatesGrid("")
        binding.etSearchTemplate.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { buildTemplatesGrid(s.toString()) }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        binding.btnShareTikTok.setOnClickListener {
            val file = outFile ?: return@setOnClickListener
            val saved = aiManager.exportToPublicGallery(file)
            if (saved != null) {
                MediaScannerConnection.scanFile(this, arrayOf(saved.absolutePath), arrayOf("video/mp4"), null)
                val viralTags = "Trending 2026 Edit #fyp #viral #aiedit #cinema4k #foryou"
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Tags", viralTags))
                AlertDialog.Builder(this).setTitle("محفوظ ہو گئی + وائرل ہیش ٹیگز کاپی!")
                    .setMessage("Movies/AIEditingProMax/${saved.name}")
                    .setPositiveButton("Post to TikTok") { _, _ ->
                        try { startActivity(Intent(Intent.ACTION_SEND).apply { type = "video/mp4"; setPackage("com.zhiliaoapp.musically"); putExtra(Intent.EXTRA_STREAM, Uri.fromFile(saved)) }) }
                        catch (e: Exception) { Toast.makeText(this, "گیلری سے اپ لوڈ کریں", Toast.LENGTH_LONG).show() }
                    }.setNegativeButton("Done", null).show()
            }
        }
    }

    private fun showSubTools(items: List<Pair<String, () -> Unit>>) {
        binding.panelFilters.visibility = View.GONE
        binding.panelAdjust.visibility = View.GONE
        binding.subToolBarContainer.removeAllViews()
        for ((title, action) in items) {
            val btn = MaterialButton(this).apply {
                text = title; textSize = 11f; isAllCaps = false; setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1E2638"))
                cornerRadius = 20
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 10, 0); layoutParams = lp
                setOnClickListener { action() }
            }
            binding.subToolBarContainer.addView(btn)
        }
        binding.subToolBarScroll.visibility = View.VISIBLE
    }

    private fun openTrimDialog() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 20, 48, 10) }
        val etStart = EditText(this).apply { hint = "Start Seconds (مثلاً: 0)"; setText("0") }
        val etDur = EditText(this).apply { hint = "Duration Seconds (مثلاً: 5)"; setText("5") }
        layout.addView(etStart); layout.addView(etDur)
        AlertDialog.Builder(this).setTitle("Split / Trim Video").setView(layout)
            .setPositiveButton("Trim Now") { _, _ ->
                runAdvEdit("TRIM", etStart.text.toString().ifEmpty { "0" }, etDur.text.toString().ifEmpty { "5" }, "Trimmed")
            }.setNegativeButton("Cancel", null).show()
    }

    private fun runAdvEdit(mode: String, p1: String, p2: String, label: String) {
        val inp = outFile?.absolutePath ?: mediaPath ?: return
        val out = File(cacheDir, "Adv_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying $label..."; binding.exportOverlay.visibility = View.VISIBLE
        aiManager.applyAdvancedEdit(inp, out.absolutePath, mode, p1, p2) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE; if (ok) showFinalPreview(out, label) else showErr("Edit", msg)
        }}
    }

    private fun openVoiceDubMenu() {
        val voices = arrayOf("Deep Hero Voice (بھاری آواز)", "Fast Funny Voice (تیز آواز)")
        AlertDialog.Builder(this).setTitle("AI Voice Dubbing").setItems(voices) { _, i ->
            runStudioTool(if (i == 0) "DEEP_VOICE" else "CHIPMUNK_VOICE", "", voices[i])
        }.show()
    }

    private fun openEditMenu() {
        val opts = arrayOf("Custom Speed (0.25x - 2.0x)", "Duplicate Clip (2x Loop)", "Replace Media")
        AlertDialog.Builder(this).setTitle("Edit Clip").setItems(opts) { _, which ->
            when (which) {
                0 -> openSpeedDialog()
                1 -> runStudioTool("DUPLICATE", "", "Duplicated 2x")
                2 -> { pendingAutoTpl = null; pickMedia.launch(arrayOf("video/*", "image/*")) }
            }
        }.show()
    }

    private fun openSpeedDialog() {
        val inp = outFile?.absolutePath ?: mediaPath ?: return
        val sb = SeekBar(this).apply { max = 175; progress = 35 }
        AlertDialog.Builder(this).setTitle("Custom Speed (0.25x -> 2.0x)").setView(sb)
            .setPositiveButton("Apply") { _, _ ->
                val spd = (sb.progress + 25) / 100f
                val out = File(cacheDir, "Spd_${System.currentTimeMillis()}.mp4")
                binding.tvExportTitle.text = "Speed ${spd}x..."; binding.exportOverlay.visibility = View.VISIBLE
                aiManager.applySpeedAndDuplicate(inp, out.absolutePath, spd, false) { ok, msg -> runOnUiThread {
                    binding.exportOverlay.visibility = View.GONE; if (ok) showFinalPreview(out, "Speed ${spd}x") else showErr("Spd", msg)
                }}
            }.setNegativeButton("Cancel", null).show()
    }

    private fun openTextDialog() {
        val et = EditText(this).apply { hint = "ویڈیو پر لکھنے کے لیے ٹیکسٹ لکھیں" }
        AlertDialog.Builder(this).setTitle("Add Text").setView(et)
            .setPositiveButton("Apply") { _, _ -> val t = et.text.toString().trim(); if (t.isNotEmpty() && SafetyGuard.isPromptSafe(t)) runStudioTool("ADD_TEXT", t, "Text Added") }
            .setNegativeButton("Cancel", null).show()
    }

    private fun openGenerateMenu() {
        val opts = arrayOf("Voice AI Director", "TikTok Link Clone", "2-Photo Spin", "Cloud AI Key")
        AlertDialog.Builder(this).setTitle("AI Lab").setItems(opts) { _, i ->
            when (i) { 0 -> startMic(); 1 -> openCloneDialog(); 2 -> { lastVoicePrompt = ""; pickTwoImages.launch("image/*") }; 3 -> openKeyDialog() }
        }.show()
    }

    private fun runStudioTool(type: String, param: String, label: String) {
        val inp = outFile?.absolutePath ?: mediaPath ?: return
        val out = File(cacheDir, "Tool_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying $label..."; binding.exportOverlay.visibility = View.VISIBLE
        aiManager.applyProStudioTool(inp, out.absolutePath, type, param) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE; if (ok) showFinalPreview(out, label) else showErr("Tool", msg)
        }}
    }

    private fun togglePanel(target: View) {
        val was = target.visibility == View.VISIBLE
        binding.panelFilters.visibility = View.GONE; binding.panelAdjust.visibility = View.GONE
        if (!was) target.visibility = View.VISIBLE
    }

    private fun build56ProFilters() {
        binding.filterChipsContainer.removeAllViews()
        val base = listOf("Teal & Orange", "Tokyo Night", "Golden Hour", "B&W Noir", "Cyber Neon", "Emerald Cinema", "Retro 90s", "Arctic Ice")
        val vars = listOf("Pro", "HD", "Vivid", "Soft", "Ultra", "Max", "2026")
        for (v in vars) for (b in base) {
            binding.filterChipsContainer.addView(MaterialButton(this).apply {
                text = "$b ($v)"; textSize = 11f; isAllCaps = false; setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1E2638")); cornerRadius = 24
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 12, 0); layoutParams = lp
                setOnClickListener { activeFilter = b; applyCustomSettings() }
            })
        }
    }

    private fun applyCustomSettings() {
        val inp = mediaPath ?: return
        val bVal = (binding.seekBrightness.progress - 50) / 100f
        val cVal = (binding.seekContrast.progress / 100f).coerceAtLeast(0.5f)
        val sVal = (binding.seekSaturation.progress / 100f).coerceAtLeast(0.1f)
        val out = File(cacheDir, "Custom_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying $activeFilter..."; binding.exportOverlay.visibility = View.VISIBLE
        aiManager.applyCustomFilterAndAdjust(inp, isImageSelected, out.absolutePath, activeFilter, bVal, cVal, sVal) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE; if (ok) showFinalPreview(out, activeFilter) else showErr("Filter", msg)
        }}
    }

    private fun publishCurrentEditAsTemplate() {
        val c = aiManager.getCreatorName().ifEmpty { "@ProCreator" }
        val input = EditText(this).apply { hint = "نئے ٹیمپلیٹ کا نام لکھیں" }
        AlertDialog.Builder(this).setTitle("Post Template ($c)").setView(input)
            .setPositiveButton("Publish") { _, _ -> val n = input.text.toString().trim(); if (n.isNotEmpty() && SafetyGuard.isPromptSafe(n)) { TemplateStore.addUserTemplate(n, c, "Creator", "ROYAL_GOLD"); buildTemplatesGrid("") } }
            .setNegativeButton("Cancel", null).show()
    }

    private fun buildTemplatesGrid(q: String) {
        binding.templateGridContainer.removeAllViews()
        val list = TemplateStore.publicTemplates.filter { q.isEmpty() || it.title.contains(q, true) }.take(40)
        var i = 0
        while (i < list.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, 12) }
            row.addView(makeCard(list[i], true))
            if (i + 1 < list.size) row.addView(makeCard(list[i + 1], false))
            binding.templateGridContainer.addView(row)
            i += 2
        }
    }

    private var selectedPreviewTemplate: CreatorTemplate? = null

    private fun openFullTemplatePreview(t: CreatorTemplate) {
        selectedPreviewTemplate = t
        binding.homeScreenContainer.visibility = View.GONE
        binding.templatePreviewOverlay.visibility = View.VISIBLE
        binding.tvTplPreviewTitle.text = t.title
        binding.tvTplBigName.text = t.title
        binding.tvTplBigIcon.text = when (t.styleCode) {
            "STEERING_SPIN" -> "🎡"
            "PORTAL_ZOOM" -> "🌌"
            "THUNDER_FLASH" -> "⚡"
            "HOLOGRAM_3D" -> "💎"
            "WARP_SPEED" -> "🚀"
            else -> "👑"
        }
        binding.tvTplBigDesc.text = "کریئیٹر: ${t.creator} • 1080p HD No Watermark\nنیچے Use Template دبائیں اور گیلری سے اپنی تصویر یا ویڈیو چنیں!"
        binding.tvTplBigIcon.animate().scaleX(1.25f).scaleY(1.25f).setDuration(900).withEndAction {
            binding.tvTplBigIcon.animate().scaleX(1.0f).scaleY(1.0f).setDuration(900).start()
        }.start()
    }

    private fun makeCard(t: CreatorTemplate, left: Boolean): MaterialCardView {
        val card = MaterialCardView(this).apply {
            setCardBackgroundColor(Color.parseColor("#141926")); strokeColor = Color.parseColor("#252E44"); strokeWidth = 2; radius = 22f
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (left) lp.setMargins(0, 0, 6, 0) else lp.setMargins(6, 0, 0, 0)
            layoutParams = lp
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 14) }
        box.addView(TextView(this).apply { text = t.badge; setTextColor(Color.parseColor("#00F2EA")); textSize = 9.5f })
        box.addView(TextView(this).apply { text = t.title; setTextColor(Color.WHITE); textSize = 12f; maxLines = 1; setPadding(0, 4, 0, 4) })
        box.addView(MaterialButton(this).apply {
            text = "Use Template"; textSize = 10.5f; isAllCaps = false; setTextColor(Color.BLACK)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#00F2EA")); cornerRadius = 16
            setOnClickListener { openFullTemplatePreview(t) }
        })
        card.addView(box); return card
    }

    private fun triggerTpl(code: String, label: String) {
        if (code == "STEERING_SPIN") { lastVoicePrompt = ""; pickTwoImages.launch("image/*"); return }
        if (mediaPath != null) { binding.homeScreenContainer.visibility = View.GONE; binding.editorScreenContainer.visibility = View.VISIBLE; runTpl(code, label) }
        else { pendingAutoTpl = code; pickMedia.launch(arrayOf("video/*", "image/*")) }
    }

    private fun runTpl(type: String, label: String) {
        val inp = mediaPath ?: return
        val out = File(cacheDir, "Studio_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying AI effects... 50%"; binding.exportOverlay.visibility = View.VISIBLE
        aiManager.processMediaTemplate(inp, isImageSelected, out.absolutePath, type) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE; if (ok) showFinalPreview(out, label) else showErr("Tpl", msg)
        }}
    }

    private fun runSpin(i1: String, i2: String, prompt: String) {
        val out = File(cacheDir, "Spin_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying AI effects... 50%"; binding.exportOverlay.visibility = View.VISIBLE
        aiManager.processSteeringTransition(i1, i2, out.absolutePath, prompt) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE; if (ok) showFinalPreview(out, "2-Photo Spin") else showErr("Spin", msg)
        }}
    }

    private fun showFinalPreview(videoFile: File, effectName: String) {
        outFile = videoFile; binding.imagePreview.visibility = View.GONE; binding.videoPreview.visibility = View.VISIBLE
        binding.videoPreview.setVideoPath(videoFile.absolutePath)
        binding.videoPreview.setOnPreparedListener { mp -> mp.isLooping = true; binding.videoPreview.start() }
        binding.videoPreview.start(); binding.tvStatus.text = "$effectName Ready • اوپر Export دبائیں"
    }

    private fun startMic() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM); putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault()) }
        try { voiceInput.launch(i) } catch (e: Exception) { showErr("Mic", e.toString()) }
    }

    private fun openCloneDialog() {

        val input = EditText(this).apply { hint = "ٹک ٹاک لنک پیسٹ کریں" }
        AlertDialog.Builder(this).setTitle("Link Clone").setView(input)
            .setPositiveButton("تصویر چنیں") { _, _ -> val u = input.text.toString().trim(); if (u.isNotEmpty()) { pendingCloneUrl = u; pickClonePhoto.launch("image/*") } }
            .setNegativeButton("Cancel", null).show()
    }

    private fun openAccountDialog() {
        val et = EditText(this).apply { hint = "@YourName"; setText(aiManager.getCreatorName()) }
        AlertDialog.Builder(this).setTitle("Creator Account").setView(et)
            .setPositiveButton("Save") { _, _ -> val n = et.text.toString().trim(); if (n.isNotEmpty()) { aiManager.saveCreatorAccount(n, ""); binding.btnHomeAccount.text = n } }
            .setNegativeButton("Close", null).show()
    }

    private fun openKeyDialog() {
        val et = EditText(this).apply { hint = "Fal.ai Key"; setText(aiManager.getApiKey()) }
        AlertDialog.Builder(this).setTitle("Cloud AI Key").setView(et)
            .setPositiveButton("Save") { _, _ -> aiManager.saveApiKey(et.text.toString()) }.setNegativeButton("Cancel", null).show()
    }

    private fun showErr(src: String, msg: String) {
        ProMaxApp.logError(src, msg); runOnUiThread { binding.btnThreeLines.setTextColor(Color.RED) }
    }

    private fun generate100Templates() {
        val box = binding.templateGridContainer
        box.removeAllViews()
        val names = listOf("Zero-Gravity Cyber Portal", "Lightning God Thunder", "Royal Mughal Gold", "Diamond Hologram 3D", "Phoenix Fire Aura", "Underwater Atlantis", "Frozen Ice Queen", "Neon Tokyo Drift", "Golden Desert Mirage", "Matrix Code Glitch")
        val colors = listOf("#1E1B4B", "#1E293B", "#291D0A", "#0F292E", "#2B1109", "#082F49", "#0F172A", "#270926", "#2C1A0E", "#052E16")
        for (i in 1..100) {
            val title = "${names[(i - 1) % names.size]} #$i"
            val col = colors[(i - 1) % colors.size]
            val card = MaterialCardView(this).apply {
                radius = 28f
                setCardBackgroundColor(Color.parseColor(col))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, 22)
                layoutParams = lp
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(32, 28, 32, 28)
            }
            val tvTitle = TextView(this).apply {
                text = "🎬 $title"
                setTextColor(Color.WHITE)
                textSize = 15f
            }
            val tvSub = TextView(this).apply {
                text = "▶ Tap to Preview & Use Template • 1080p AI"
                setTextColor(Color.parseColor("#00F2EA"))
                textSize = 11.5f
                setPadding(0, 8, 0, 14)
            }
            val btnUse = MaterialButton(this).apply {
                text = "Use Template"
                setTextColor(Color.parseColor("#08090D"))
                setBackgroundColor(Color.parseColor("#00F2EA"))
                cornerRadius = 24
                setOnClickListener {
                    pendingAutoTpl = title
                    pickMedia.launch(arrayOf("video/*", "image/*"))
                }
            }
            row.addView(tvTitle); row.addView(tvSub); row.addView(btnUse)
            card.addView(row)
            card.setOnClickListener {
                binding.tvTplBigName.text = title
                binding.tvTplBigDesc.text = "Auto-Beat Sync • 3D Motion • Tap Use Template below"
                binding.tplAnimatedBg.setBackgroundColor(Color.parseColor(col))
                binding.templatePreviewOverlay.visibility = View.VISIBLE
                binding.btnUseSelectedTemplate.setOnClickListener {
                    binding.templatePreviewOverlay.visibility = View.GONE
                    pendingAutoTpl = title
                    pickMedia.launch(arrayOf("video/*", "image/*"))
                }
            }
            box.addView(card)
        }
    }

}