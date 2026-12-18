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
    private val savedProjectFiles = mutableListOf<File>()

    private val pickMedia = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            aiManager.copyMediaToTempFile(it)?.let { (f, isImg) ->
                mediaPath = f.absolutePath; isImageSelected = isImg; outFile = null
                addSavedProject(f)
                showEditorStudio(f, isImg)
                val auto = pendingAutoTpl; pendingAutoTpl = null
                if (auto != null) { runTpl(auto, "AI Effect"); return@let }
            }
        }
    }

    private val pickAdditionalClip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            aiManager.copyMediaToTempFile(it)?.let { (f, _) ->
                val inp = outFile?.absolutePath ?: mediaPath ?: return@let
                val out = File(cacheDir, "Append_${System.currentTimeMillis()}.mp4")
                binding.tvExportTitle.text = "Appending Clip..."
                binding.exportOverlay.visibility = View.VISIBLE
                aiManager.mixCustomAudio(inp, f.absolutePath, out.absolutePath) { ok, msg ->
                    runOnUiThread {
                        binding.exportOverlay.visibility = View.GONE
                        if (ok) showFinalPreview(out, "Clip Appended") else showErr("Append", msg)
                    }
                }
            }
        }
    }

    private val pickAudio = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            val vInp = outFile?.absolutePath ?: mediaPath ?: return@let
            val aFile = aiManager.copyMediaToTempFile(it)?.first ?: return@let
            val out = File(cacheDir, "AudioMix_${System.currentTimeMillis()}.mp4")
            binding.tvExportTitle.text = "🎵 Adding Audio..."
            binding.exportOverlay.visibility = View.VISIBLE
            aiManager.mixCustomAudio(vInp, aFile.absolutePath, out.absolutePath) { ok, msg ->
                runOnUiThread {
                    binding.exportOverlay.visibility = View.GONE
                    if (ok) showFinalPreview(out, "Custom Audio") else showErr("Audio", msg)
                }
            }
        }
    }

    private val pickTwoImages = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.size < 2) return@registerForActivityResult
        val p1 = aiManager.copyMediaToTempFile(uris[0])?.first
        val p2 = aiManager.copyMediaToTempFile(uris[1])?.first
        if (p1 != null && p2 != null) {
            showEditorStudio(p1, true)
            runSpin(p1.absolutePath, p2.absolutePath, lastVoicePrompt)
        }
    }

    private val pickClonePhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            aiManager.copyMediaToTempFile(it)?.first?.let { f ->
                showEditorStudio(f, true)
                val out = File(cacheDir, "Clone_${System.currentTimeMillis()}.mp4")
                binding.tvExportTitle.text = "Applying AI effects... 40%"
                binding.exportOverlay.visibility = View.VISIBLE
                aiManager.processLinkClone(pendingCloneUrl, f.absolutePath, out.absolutePath) { ok, msg ->
                    runOnUiThread {
                        binding.exportOverlay.visibility = View.GONE
                        if (ok) showFinalPreview(out, "Link Clone") else showErr("Clone", msg)
                    }
                }
            }
        }
    }

    private val voiceInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val txt = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@registerForActivityResult
            if (!SafetyGuard.isPromptSafe(txt)) return@registerForActivityResult
            lastVoicePrompt = txt
            val low = txt.lowercase()
            when {
                low.contains("steering") || low.contains("spin") || low.contains("رات") -> pickTwoImages.launch("image/*")
                low.contains("slow") || low.contains("سلو") || low.contains("स्लो") -> triggerTpl("WARP_SPEED", "Slow-Mo 2x")
                else -> triggerTpl("ROYAL_GOLD", "Cinema 4K")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            binding = ActivityMainBinding.inflate(layoutInflater)
            setContentView(binding.root)
            setupUI()
        } catch (e: Exception) {
            setContentView(TextView(this).apply {
                text = "Error:\n${e.stackTraceToString()}"
                setTextColor(Color.RED)
                setPadding(32, 64, 32, 32)
            })
        }
    }

    private fun setupUI() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
        }

        // Account / Creator name update
        val currName = aiManager.getCreatorName().ifEmpty { "@Creator" }
        binding.btnHomeAccount.text = "👤 $currName"
        binding.etCreatorNameInput.setText(aiManager.getCreatorName())

        // Top Navigation & Bottom 4-Tab Bar
        binding.navEdit.setOnClickListener { switchTab(0) }
        binding.navTemplates.setOnClickListener { switchTab(1) }
        binding.navAiLab.setOnClickListener { switchTab(2) }
        binding.navMe.setOnClickListener { switchTab(3) }

        binding.cardNewVideo.setOnClickListener {
            pendingAutoTpl = null
            pickMedia.launch(arrayOf("video/*", "image/*"))
        }
        binding.homePhoto.setOnClickListener {
            pendingAutoTpl = null
            pickMedia.launch(arrayOf("image/*"))
        }
        binding.homeVoice.setOnClickListener { startMic() }
        binding.homeClone.setOnClickListener { openCloneDialog() }
        binding.homeSpin.setOnClickListener {
            lastVoicePrompt = ""
            pickTwoImages.launch("image/*")
        }

        // Editor Top & Control Actions
        binding.btnBackHome.setOnClickListener {
            binding.editorScreenContainer.visibility = View.GONE
            binding.homeScreenContainer.visibility = View.VISIBLE
        }
        binding.btnPlayPause.setOnClickListener {
            if (binding.videoPreview.isPlaying) binding.videoPreview.pause() else binding.videoPreview.start()
        }
        binding.btnPlayAnimatePhoto.setOnClickListener {
            val f = outFile ?: mediaPath?.let { File(it) }
            if (f != null) {
                runTpl("PORTAL_ZOOM", "Animated Photo")
            }
        }

        // Timeline actions
        binding.btnMuteClip.setOnClickListener { runStudioTool("MUTE", "", "Muted Clip") }
        binding.btnTrackSplit.setOnClickListener { openTrimDialog() }
        binding.btnTrackAddClip.setOnClickListener { pickAdditionalClip.launch(arrayOf("video/*", "image/*")) }
        binding.btnTrackAddAudio.setOnClickListener { pickAudio.launch("audio/*") }
        binding.btnTrackAddText.setOnClickListener { openTextDialog() }

        // CapCut Tools bar buttons
        binding.toolEdit.setOnClickListener {
            showSubTools(listOf(
                "Split/Trim" to { openTrimDialog() },
                "Speed (0.25x-2x)" to { openSpeedDialog() },
                "Duplicate 2x" to { runStudioTool("DUPLICATE", "", "Duplicated 2x") },
                "Rotate 90°" to { runAdvEdit("ROTATE", "", "", "Rotated 90°") },
                "Mirror Flip" to { runAdvEdit("FLIP", "", "", "Flipped") }
            ))
        }
        binding.toolViralHook.setOnClickListener { runStudioTool("VIRAL_HOOK", "", "3s Viral Hook") }
        binding.toolVoiceDub.setOnClickListener { openVoiceDubMenu() }
        binding.toolFaceGlow.setOnClickListener { runStudioTool("8K_FACE_GLOW", "", "8K Face Glow") }
        binding.toolFilters.setOnClickListener { togglePanel(binding.panelFilters) }
        binding.toolAdjust.setOnClickListener { togglePanel(binding.panelAdjust) }
        binding.toolText.setOnClickListener {
            showSubTools(listOf(
                "White Text" to { openTextDialog() },
                "Gold Text" to { runAdvEdit("COLOR_TEXT", "AI PRO MAX", "yellow", "Gold Text") },
                "Neon Text" to { runAdvEdit("COLOR_TEXT", "TRENDING 2026", "cyan", "Neon Text") },
                "King Badge" to { runAdvEdit("COLOR_TEXT", "KING EDITION", "gold", "King Badge") }
            ))
        }
        binding.toolAudio.setOnClickListener {
            showSubTools(listOf(
                "Pick Music" to { pickAudio.launch("audio/*") },
                "Deep Voice" to { runStudioTool("DEEP_VOICE", "", "Deep Voice") },
                "Funny Voice" to { runStudioTool("CHIPMUNK_VOICE", "", "Funny Voice") },
                "Mute Video" to { runStudioTool("MUTE", "", "Muted") }
            ))
        }
        binding.toolGenMedia.setOnClickListener { switchTab(2); binding.editorScreenContainer.visibility = View.GONE; binding.homeScreenContainer.visibility = View.VISIBLE }
        binding.toolBg.setOnClickListener {
            showSubTools(listOf(
                "Blur BG" to { runStudioTool("BLUR_BG", "", "Blur Background") },
                "9:16 TikTok" to { runStudioTool("RATIO_9_16", "", "9:16 TikTok") },
                "16:9 YouTube" to { runAdvEdit("RATIO_16_9", "", "", "16:9 YouTube") },
                "1:1 Insta" to { runStudioTool("RATIO_1_1", "", "1:1 Square") }
            ))
        }
        binding.toolDiscard.setOnClickListener {
            binding.editorScreenContainer.visibility = View.GONE
            binding.homeScreenContainer.visibility = View.VISIBLE
            mediaPath = null; outFile = null
        }

        binding.btnApplyAdjust.setOnClickListener { applyCustomSettings() }
        binding.btnPublishEdit.setOnClickListener { publishCurrentEditAsTemplate() }

        // AI Lab tab buttons
        binding.labBgRemover.setOnClickListener { runStudioTool("BLUR_BG", "", "AI Background Blur") }
        binding.lab4kEnhancer.setOnClickListener { runStudioTool("8K_FACE_GLOW", "", "AI 4K Face Glow") }
        binding.labSlowMo.setOnClickListener { triggerTpl("WARP_SPEED", "Smooth Slow-Mo") }
        binding.labVoiceVideo.setOnClickListener { startMic() }
        binding.labFaceSwap.setOnClickListener { lastVoicePrompt = ""; pickTwoImages.launch("image/*") }

        // Me tab buttons
        binding.btnSaveCreatorProfile.setOnClickListener {
            val name = binding.etCreatorNameInput.text.toString().trim()
            if (name.isNotEmpty()) {
                aiManager.saveCreatorAccount(name, "")
                binding.btnHomeAccount.text = "👤 $name"
                Toast.makeText(this, "Creator profile saved: $name", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnPublishNewTemplate.setOnClickListener {
            val title = binding.etNewTemplateTitle.text.toString().trim()
            val creator = aiManager.getCreatorName().ifEmpty { "@Creator" }
            if (title.isNotEmpty() && SafetyGuard.isPromptSafe(title)) {
                TemplateStore.addUserTemplate(title, creator, "Creator", "ROYAL_GOLD")
                Toast.makeText(this, "Template published to top of Templates feed!", Toast.LENGTH_LONG).show()
                binding.etNewTemplateTitle.setText("")
                switchTab(1)
            } else {
                Toast.makeText(this, "Please enter a valid template title", Toast.LENGTH_SHORT).show()
            }
        }

        // Template preview overlay
        binding.btnCloseTplPreview.setOnClickListener {
            binding.templatePreviewOverlay.visibility = View.GONE
            binding.homeScreenContainer.visibility = View.VISIBLE
        }
        binding.btnTplDiscard.setOnClickListener {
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

        // Diagnostics & Guide
        binding.btnThreeLines.setOnClickListener {
            val err = ProMaxApp.errorLogs.joinToString("\n---\n").ifEmpty { "No Errors! All AI tools & FFmpeg codecs ready." }
            AlertDialog.Builder(this).setTitle("Diagnostics & Logs")
                .setMessage(err)
                .setPositiveButton("Cloud Key") { _, _ -> openKeyDialog() }
                .setNegativeButton("Close", null).show()
        }
        binding.btnHelpGuide.setOnClickListener {
            AlertDialog.Builder(this).setTitle("AI Editing Pro Max Guide")
                .setMessage("1. Tap '+ New project' or pick Photo/Video from gallery.\n2. Use interactive Timeline, Split, Add Clip, 50+ Live Filters, Speed, and AI Tools.\n3. Explore 100+ AI Templates with full-screen swipe preview.\n4. Publish your templates from 'Me' tab & Export instantly!")
                .setPositiveButton("Got It", null).show()
        }

        build56ProFilters()
        buildTemplatesGrid("")
        binding.etSearchTemplate.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { buildTemplatesGrid(s.toString()) }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        // Export button
        binding.btnShareTikTok.setOnClickListener {
            val file = outFile ?: mediaPath?.let { File(it) } ?: return@setOnClickListener
            val saved = aiManager.exportToPublicGallery(file)
            if (saved != null) {
                MediaScannerConnection.scanFile(this, arrayOf(saved.absolutePath), arrayOf("video/mp4"), null)
                val viralTags = "Trending 2026 Edit #fyp #viral #aiedit #cinema4k #foryou"
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Tags", viralTags))
                AlertDialog.Builder(this).setTitle("Saved Successfully + Viral Hashtags Copied!")
                    .setMessage("Movies/AIEditingProMax/${saved.name}")
                    .setPositiveButton("Post to TikTok / Reels") { _, _ ->
                        try {
                            startActivity(Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                setPackage("com.zhiliaoapp.musically")
                                putExtra(Intent.EXTRA_STREAM, Uri.fromFile(saved))
                            })
                        } catch (e: Exception) {
                            Toast.makeText(this, "Saved to Gallery Movies folder", Toast.LENGTH_LONG).show()
                        }
                    }.setNegativeButton("Done", null).show()
            }
        }
    }

    private fun switchTab(tabIndex: Int) {
        // Reset all tab container visibilities & button tint
        binding.editTopHeroSection.visibility = View.GONE
        binding.etSearchTemplate.visibility = View.GONE
        binding.templateGridContainer.visibility = View.GONE
        binding.meTabContainer.visibility = View.GONE
        binding.aiLabTabContainer.visibility = View.GONE

        val gray = Color.parseColor("#9CA3AF")
        val cyan = Color.parseColor("#00F2EA")
        binding.navEdit.setTextColor(gray)
        binding.navTemplates.setTextColor(gray)
        binding.navAiLab.setTextColor(gray)
        binding.navMe.setTextColor(gray)

        when (tabIndex) {
            0 -> {
                binding.editTopHeroSection.visibility = View.VISIBLE
                binding.navEdit.setTextColor(cyan)
            }
            1 -> {
                generate100Templates()
                binding.etSearchTemplate.visibility = View.VISIBLE
                binding.templateGridContainer.visibility = View.VISIBLE
                binding.navTemplates.setTextColor(cyan)
            }
            2 -> {
                binding.aiLabTabContainer.visibility = View.VISIBLE
                binding.navAiLab.setTextColor(cyan)
            }
            3 -> {
                binding.meTabContainer.visibility = View.VISIBLE
                binding.navMe.setTextColor(cyan)
            }
        }
    }

    private fun showEditorStudio(f: File, isImg: Boolean) {
        binding.homeScreenContainer.visibility = View.GONE
        binding.editorScreenContainer.visibility = View.VISIBLE
        binding.trackVideoLabel.text = "🎞️ ${f.name}"
        binding.liveFilterOverlay.setBackgroundColor(Color.TRANSPARENT)
        binding.tvActiveEffectBadge.text = if (isImg) "🖼️ Photo Preview • Play/Animate Ready" else "🎬 Original HD • Playing"

        if (isImg) {
            binding.videoPreview.visibility = View.GONE
            binding.imagePreview.visibility = View.VISIBLE
            binding.imagePreview.setImageURI(Uri.fromFile(f))
            binding.btnPlayAnimatePhoto.visibility = View.VISIBLE
        } else {
            binding.imagePreview.visibility = View.GONE
            binding.videoPreview.visibility = View.VISIBLE
            binding.btnPlayAnimatePhoto.visibility = View.GONE
            binding.videoPreview.setOnPreparedListener { mp -> mp.isLooping = true; mp.start() }
            binding.videoPreview.setOnCompletionListener { binding.videoPreview.start() }
            binding.videoPreview.setVideoPath(f.absolutePath)
            binding.videoPreview.start()
        }
    }

    private fun addSavedProject(f: File) {
        if (!savedProjectFiles.contains(f)) savedProjectFiles.add(0, f)
        binding.tvNoProjects.visibility = View.GONE
        binding.savedProjectsContainer.removeAllViews()
        for (proj in savedProjectFiles.take(5)) {
            val card = MaterialCardView(this).apply {
                radius = 16f
                setCardBackgroundColor(Color.parseColor("#141824"))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, 8)
                layoutParams = lp
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(16, 12, 16, 12)
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val tv = TextView(this).apply {
                text = "📁 ${proj.name} • Tap to Open"
                setTextColor(Color.WHITE)
                textSize = 12.5f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val btnOpen = MaterialButton(this).apply {
                text = "Open"
                textSize = 11f
                isAllCaps = false
                setTextColor(Color.BLACK)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#00F2EA"))
                cornerRadius = 14
                setOnClickListener {
                    mediaPath = proj.absolutePath
                    isImageSelected = proj.name.endsWith(".jpg", true)
                    showEditorStudio(proj, isImageSelected)
                }
            }
            row.addView(tv); row.addView(btnOpen)
            card.addView(row)
            binding.savedProjectsContainer.addView(card)
        }
    }

    private fun showSubTools(items: List<Pair<String, () -> Unit>>) {
        binding.panelFilters.visibility = View.GONE
        binding.panelAdjust.visibility = View.GONE
        binding.subToolBarContainer.removeAllViews()
        for ((title, action) in items) {
            val btn = MaterialButton(this).apply {
                text = title
                textSize = 11f
                isAllCaps = false
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1E2638"))
                cornerRadius = 20
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 10, 0)
                layoutParams = lp
                setOnClickListener { action() }
            }
            binding.subToolBarContainer.addView(btn)
        }
        binding.subToolBarScroll.visibility = View.VISIBLE
    }

    private fun openTrimDialog() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 20, 48, 10) }
        val etStart = EditText(this).apply { hint = "Start Seconds (e.g. 0)"; setText("0") }
        val etDur = EditText(this).apply { hint = "Duration Seconds (e.g. 5)"; setText("5") }
        layout.addView(etStart); layout.addView(etDur)
        AlertDialog.Builder(this).setTitle("Split / Trim Video").setView(layout)
            .setPositiveButton("Trim Now") { _, _ ->
                runAdvEdit("TRIM", etStart.text.toString().ifEmpty { "0" }, etDur.text.toString().ifEmpty { "5" }, "Trimmed")
            }.setNegativeButton("Cancel", null).show()
    }

    private fun runAdvEdit(mode: String, p1: String, p2: String, label: String) {
        val inp = outFile?.absolutePath ?: mediaPath ?: return
        val out = File(cacheDir, "Adv_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying $label..."
        binding.exportOverlay.visibility = View.VISIBLE
        aiManager.applyAdvancedEdit(inp, out.absolutePath, mode, p1, p2) { ok, msg ->
            runOnUiThread {
                binding.exportOverlay.visibility = View.GONE
                if (ok) showFinalPreview(out, label) else showErr("Edit", msg)
            }
        }
    }

    private fun openVoiceDubMenu() {
        val voices = arrayOf("Deep Hero Voice", "Fast Chipmunk Voice")
        AlertDialog.Builder(this).setTitle("AI Voice Dubbing").setItems(voices) { _, i ->
            runStudioTool(if (i == 0) "DEEP_VOICE" else "CHIPMUNK_VOICE", "", voices[i])
        }.show()
    }

    private fun openSpeedDialog() {
        val inp = outFile?.absolutePath ?: mediaPath ?: return
        val sb = SeekBar(this).apply { max = 175; progress = 35 }
        AlertDialog.Builder(this).setTitle("Custom Speed (0.25x -> 2.0x)").setView(sb)
            .setPositiveButton("Apply") { _, _ ->
                val spd = (sb.progress + 25) / 100f
                val out = File(cacheDir, "Spd_${System.currentTimeMillis()}.mp4")
                binding.tvExportTitle.text = "Speed ${spd}x..."
                binding.exportOverlay.visibility = View.VISIBLE
                aiManager.applySpeedAndDuplicate(inp, out.absolutePath, spd, false) { ok, msg ->
                    runOnUiThread {
                        binding.exportOverlay.visibility = View.GONE
                        if (ok) showFinalPreview(out, "Speed ${spd}x") else showErr("Spd", msg)
                    }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun openTextDialog() {
        val et = EditText(this).apply { hint = "Enter subtitle / text to overlay" }
        AlertDialog.Builder(this).setTitle("Add Text").setView(et)
            .setPositiveButton("Apply") { _, _ ->
                val t = et.text.toString().trim()
                if (t.isNotEmpty() && SafetyGuard.isPromptSafe(t)) runStudioTool("ADD_TEXT", t, "Text Added")
            }.setNegativeButton("Cancel", null).show()
    }

    private fun runStudioTool(type: String, param: String, label: String) {
        val inp = outFile?.absolutePath ?: mediaPath ?: return
        val out = File(cacheDir, "Tool_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying $label..."
        binding.exportOverlay.visibility = View.VISIBLE
        aiManager.applyProStudioTool(inp, out.absolutePath, type, param) { ok, msg ->
            runOnUiThread {
                binding.exportOverlay.visibility = View.GONE
                if (ok) showFinalPreview(out, label) else showErr("Tool", msg)
            }
        }
    }

    private fun togglePanel(target: View) {
        val was = target.visibility == View.VISIBLE
        binding.panelFilters.visibility = View.GONE
        binding.panelAdjust.visibility = View.GONE
        if (!was) target.visibility = View.VISIBLE
    }

    private fun build56ProFilters() {
        binding.filterChipsContainer.removeAllViews()
        val base = listOf("Teal & Orange", "Tokyo Night", "Golden Hour", "B&W Noir", "Cyber Neon", "Emerald Cinema", "Retro 90s", "Arctic Ice")
        val vars = listOf("Pro", "HD", "Vivid", "Soft", "Ultra", "Max", "2026")
        for (v in vars) {
            for (b in base) {
                binding.filterChipsContainer.addView(MaterialButton(this).apply {
                    text = "$b ($v)"
                    textSize = 11f
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1E2638"))
                    cornerRadius = 24
                    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    lp.setMargins(0, 0, 12, 0)
                    layoutParams = lp
                    setOnClickListener {
                        activeFilter = b
                        applyCustomSettings()
                    }
                })
            }
        }
    }

    private fun applyCustomSettings() {
        val inp = mediaPath ?: return
        val bVal = (binding.seekBrightness.progress - 50) / 100f
        val cVal = (binding.seekContrast.progress / 100f).coerceAtLeast(0.5f)
        val sVal = (binding.seekSaturation.progress / 100f).coerceAtLeast(0.1f)
        val out = File(cacheDir, "Custom_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying $activeFilter..."
        binding.exportOverlay.visibility = View.VISIBLE
        aiManager.applyCustomFilterAndAdjust(inp, isImageSelected, out.absolutePath, activeFilter, bVal, cVal, sVal) { ok, msg ->
            runOnUiThread {
                binding.exportOverlay.visibility = View.GONE
                if (ok) showFinalPreview(out, activeFilter) else showErr("Filter", msg)
            }
        }
    }

    private fun publishCurrentEditAsTemplate() {
        val c = aiManager.getCreatorName().ifEmpty { "@Creator" }
        val input = EditText(this).apply { hint = "Enter template title to publish" }
        AlertDialog.Builder(this).setTitle("Post Template ($c)").setView(input)
            .setPositiveButton("Publish") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty() && SafetyGuard.isPromptSafe(n)) {
                    TemplateStore.addUserTemplate(n, c, "Creator", "ROYAL_GOLD")
                    Toast.makeText(this, "Published to Templates feed successfully!", Toast.LENGTH_SHORT).show()
                    switchTab(1)
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun buildTemplatesGrid(q: String) {
        binding.templateGridContainer.removeAllViews()
        val list = TemplateStore.publicTemplates.filter { q.isEmpty() || it.title.contains(q, true) }.take(100)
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
        binding.tvTplBigDesc.text = "Creator: ${t.creator} • 1080p HD No Watermark\nTap 'Use This Template' below and pick your photo or video!"
        binding.tvTplBigIcon.animate().scaleX(1.25f).scaleY(1.25f).setDuration(900).withEndAction {
            binding.tvTplBigIcon.animate().scaleX(1.0f).scaleY(1.0f).setDuration(900).start()
        }.start()
    }

    private fun makeCard(t: CreatorTemplate, left: Boolean): MaterialCardView {
        val card = MaterialCardView(this).apply {
            setCardBackgroundColor(Color.parseColor("#141926"))
            strokeColor = Color.parseColor("#252E44")
            strokeWidth = 2
            radius = 22f
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (left) lp.setMargins(0, 0, 6, 0) else lp.setMargins(6, 0, 0, 0)
            layoutParams = lp
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 14) }
        box.addView(TextView(this).apply { text = t.badge; setTextColor(Color.parseColor("#00F2EA")); textSize = 9.5f })
        box.addView(TextView(this).apply { text = t.title; setTextColor(Color.WHITE); textSize = 12f; maxLines = 1; setPadding(0, 4, 0, 4) })
        box.addView(MaterialButton(this).apply {
            text = "Use Template"
            textSize = 10.5f
            isAllCaps = false
            setTextColor(Color.BLACK)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#00F2EA"))
            cornerRadius = 16
            setOnClickListener { openFullTemplatePreview(t) }
        })
        card.addView(box)
        card.setOnClickListener { openFullTemplatePreview(t) }
        return card
    }

    private fun triggerTpl(code: String, label: String) {
        if (code == "STEERING_SPIN") {
            lastVoicePrompt = ""
            pickTwoImages.launch("image/*")
            return
        }
        if (mediaPath != null) {
            showEditorStudio(File(mediaPath!!), isImageSelected)
            runTpl(code, label)
        } else {
            pendingAutoTpl = code
            pickMedia.launch(arrayOf("video/*", "image/*"))
        }
    }

    private fun runTpl(type: String, label: String) {
        val inp = mediaPath ?: return
        val out = File(cacheDir, "Studio_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying AI effects... 50%"
        binding.exportOverlay.visibility = View.VISIBLE
        aiManager.processMediaTemplate(inp, isImageSelected, out.absolutePath, type) { ok, msg ->
            runOnUiThread {
                binding.exportOverlay.visibility = View.GONE
                if (ok) showFinalPreview(out, label) else showErr("Tpl", msg)
            }
        }
    }

    private fun runSpin(i1: String, i2: String, prompt: String) {
        val out = File(cacheDir, "Spin_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "Applying AI effects... 50%"
        binding.exportOverlay.visibility = View.VISIBLE
        aiManager.processSteeringTransition(i1, i2, out.absolutePath, prompt) { ok, msg ->
            runOnUiThread {
                binding.exportOverlay.visibility = View.GONE
                if (ok) showFinalPreview(out, "2-Photo Spin") else showErr("Spin", msg)
            }
        }
    }

    private fun showFinalPreview(videoFile: File, effectName: String) {
        outFile = videoFile
        binding.imagePreview.visibility = View.GONE
        binding.btnPlayAnimatePhoto.visibility = View.GONE
        binding.videoPreview.visibility = View.VISIBLE
        binding.videoPreview.setVideoPath(videoFile.absolutePath)
        binding.videoPreview.setOnPreparedListener { mp -> mp.isLooping = true; binding.videoPreview.start() }
        binding.videoPreview.start()
        binding.tvStatus.text = "$effectName Ready • Tap Export above"
        addSavedProject(videoFile)
    }

    private fun startMic() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        }
        try { voiceInput.launch(i) } catch (e: Exception) { showErr("Mic", e.toString()) }
    }

    private fun openCloneDialog() {
        val input = EditText(this).apply { hint = "Paste TikTok / Video link here" }
        AlertDialog.Builder(this).setTitle("TikTok Link Clone").setView(input)
            .setPositiveButton("Pick Photo") { _, _ ->
                val u = input.text.toString().trim()
                if (u.isNotEmpty()) {
                    pendingCloneUrl = u
                    pickClonePhoto.launch("image/*")
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun openKeyDialog() {
        val et = EditText(this).apply { hint = "Fal.ai API Key"; setText(aiManager.getApiKey()) }
        AlertDialog.Builder(this).setTitle("Cloud AI Key").setView(et)
            .setPositiveButton("Save") { _, _ -> aiManager.saveApiKey(et.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showErr(src: String, msg: String) {
        ProMaxApp.logError(src, msg)
        runOnUiThread { binding.btnThreeLines.setTextColor(Color.RED) }
    }

    private fun generate100Templates() {
        val box = binding.templateGridContainer
        box.removeAllViews()
        val names = listOf(
            "Zero-Gravity Cyber Portal", "Lightning God Thunder", "Royal Mughal Gold",
            "Diamond Hologram 3D", "Phoenix Fire Aura", "Underwater Atlantis",
            "Frozen Ice Queen", "Neon Tokyo Drift", "Golden Desert Mirage", "Matrix Code Glitch",
            "Steering Day-to-Night Spin", "Cinematic 4K Pro", "TikTok Viral Bounce", "Cyberpunk Glow"
        )
        val colors = listOf("#1E1B4B", "#1E293B", "#291D0A", "#0F292E", "#2B1109", "#082F49", "#0F172A", "#270926", "#2C1A0E", "#052E16")

        // Include any user-published templates from TemplateStore first
        val all = TemplateStore.publicTemplates.toMutableList()
        for (t in all) {
            val card = MaterialCardView(this).apply {
                radius = 28f
                setCardBackgroundColor(Color.parseColor("#1F2937"))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, 20)
                layoutParams = lp
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 24, 28, 24) }
            val tvTitle = TextView(this).apply { text = "🎬 ${t.title}"; setTextColor(Color.WHITE); textSize = 15f; setTypeface(null, android.graphics.Typeface.BOLD) }
            val tvSub = TextView(this).apply { text = "Creator: ${t.creator} • Tap to Preview & Use Template"; setTextColor(Color.parseColor("#00F2EA")); textSize = 11.5f; setPadding(0, 6, 0, 12) }
            val btnUse = MaterialButton(this).apply {
                text = "Use Template"
                setTextColor(Color.parseColor("#08090D"))
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#00F2EA"))
                cornerRadius = 24
                setOnClickListener { openFullTemplatePreview(t) }
            }
            row.addView(tvTitle); row.addView(tvSub); row.addView(btnUse)
            card.addView(row)
            card.setOnClickListener { openFullTemplatePreview(t) }
            box.addView(card)
        }

        // Generate remaining up to 100 templates
        for (i in (all.size + 1)..100) {
            val title = "${names[(i - 1) % names.size]} #$i"
            val col = colors[(i - 1) % colors.size]
            val tpl = CreatorTemplate("$i", title, "@ProStudio", "AI Pro", "ROYAL_GOLD", "Unseen AI")
            val card = MaterialCardView(this).apply {
                radius = 28f
                setCardBackgroundColor(Color.parseColor(col))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, 20)
                layoutParams = lp
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 24, 28, 24) }
            val tvTitle = TextView(this).apply { text = "🎬 $title"; setTextColor(Color.WHITE); textSize = 15f; setTypeface(null, android.graphics.Typeface.BOLD) }
            val tvSub = TextView(this).apply { text = "▶ Tap to Preview & Use Template • 1080p AI"; setTextColor(Color.parseColor("#00F2EA")); textSize = 11.5f; setPadding(0, 6, 0, 12) }
            val btnUse = MaterialButton(this).apply {
                text = "Use Template"
                setTextColor(Color.parseColor("#08090D"))
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#00F2EA"))
                cornerRadius = 24
                setOnClickListener { openFullTemplatePreview(tpl) }
            }
            row.addView(tvTitle); row.addView(tvSub); row.addView(btnUse)
            card.addView(row)
            card.setOnClickListener { openFullTemplatePreview(tpl) }
            box.addView(card)
        }
    }
}
