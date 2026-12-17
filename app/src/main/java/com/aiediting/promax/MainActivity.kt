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

    private val pickMedia = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            aiManager.copyMediaToTempFile(it)?.let { (f, isImg) ->
                mediaPath = f.absolutePath; isImageSelected = isImg; outFile = null
                binding.previewCard.visibility = View.VISIBLE
                val auto = pendingAutoTpl; pendingAutoTpl = null
                if (auto != null) { runTpl(auto, "1-Click Template"); return@let }
                if (isImg) {
                    binding.videoPreview.visibility = View.GONE; binding.imagePreview.visibility = View.VISIBLE
                    binding.imagePreview.setImageURI(Uri.fromFile(f))
                    binding.tvStatus.text = "قدم 2: تصویر آ گئی! اب نیچے سے کوئی بھی بٹن دبائیں یا بولیں"
                } else {
                    binding.imagePreview.visibility = View.GONE; binding.videoPreview.visibility = View.VISIBLE
                    binding.videoPreview.setVideoPath(mediaPath); binding.videoPreview.start()
                    binding.tvStatus.text = "قدم 2: ویڈیو لوڈ! اب نیچے سے Slow-Mo یا کوئی ٹیمپلیٹ دبائیں"
                }
            }
        }
    }

    private val pickTwoImages = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.size < 2) { Toast.makeText(this, "2 تصاویر منتخب کریں", Toast.LENGTH_SHORT).show(); return@registerForActivityResult }
        val p1 = aiManager.copyMediaToTempFile(uris[0])?.first; val p2 = aiManager.copyMediaToTempFile(uris[1])?.first
        if (p1 != null && p2 != null) { binding.previewCard.visibility = View.VISIBLE; runSpin(p1.absolutePath, p2.absolutePath, lastVoicePrompt) }
    }

    private val pickClonePhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { aiManager.copyMediaToTempFile(it)?.first?.let { f ->
            binding.previewCard.visibility = View.VISIBLE
            val out = File(cacheDir, "Clone_${System.currentTimeMillis()}.mp4")
            binding.tvExportTitle.text = "🔗 ٹک ٹاک اسٹائل کلون ہو رہا ہے..."
            binding.exportOverlay.visibility = View.VISIBLE
            aiManager.processLinkClone(pendingCloneUrl, f.absolutePath, out.absolutePath) { ok, msg -> runOnUiThread {
                binding.exportOverlay.visibility = View.GONE
                if (ok) showFinalPreview(out, "Link Clone") else showErr("Clone", msg)
            }}
        }}
    }

    private val voiceInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val txt = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@registerForActivityResult
            if (!SafetyGuard.isPromptSafe(txt)) { binding.tvStatus.text = "⚠️ بلاک!"; return@registerForActivityResult }
            lastVoicePrompt = txt; val low = txt.lowercase()
            binding.tvExportSub.text = "آپ کا حکم: $txt"
            when {
                low.contains("steering") || low.contains("spin") || low.contains("رات") || low.contains("اسٹیئرنگ") || low.contains("स्टेयरिंग") -> pickTwoImages.launch("image/*")
                low.contains("slow") || low.contains("سلو") || low.contains("स्लो") || low.contains("धीरे") || low.contains("آہستہ") -> triggerTpl("WARP_SPEED", "⚡ Ultra Slow-Mo")
                low.contains("3d") || low.contains("face") || low.contains("تھری") -> triggerTpl("HOLOGRAM_3D", "💎 3D Face-Lock")
                else -> triggerTpl("ROYAL_GOLD", "🎬 Royal Cinema HD")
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
            setContentView(TextView(this).apply { text = "Error:\n${e.stackTraceToString()}"; setTextColor(Color.RED); setPadding(32, 64, 32, 32) })
        }
    }

    private fun setupUI() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)

        binding.navEdit.setOnClickListener { switchTab("EDIT") }
        binding.navTemplates.setOnClickListener { switchTab("TEMPLATES") }
        binding.navAiLab.setOnClickListener { switchTab("EDIT"); startMic() }
        binding.navMe.setOnClickListener { openAccountDialog() }

        binding.btnThreeLines.setOnClickListener {
            val err = ProMaxApp.errorLogs.joinToString("\n---\n").ifEmpty { "✅ کوئی ایرر نہیں! اسٹوڈیو بہترین چل رہا ہے۔" }
            AlertDialog.Builder(this).setTitle("☰ Studio Diagnostics").setMessage(err)
                .setPositiveButton("🔑 Set AI Key") { _, _ -> openKeyDialog() }
                .setNeutralButton("Copy") { _, _ -> (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Err", err)) }
                .setNegativeButton("Close", null).show()
        }
        binding.btnHelpGuide.setOnClickListener { showUrduGuide() }
        binding.bannerAiLab.setOnClickListener { switchTab("TEMPLATES") }
        binding.cardNewVideo.setOnClickListener { pendingAutoTpl = null; pickMedia.launch(arrayOf("video/*")) }
        binding.cardEditPhoto.setOnClickListener { pendingAutoTpl = null; pickMedia.launch(arrayOf("image/*")) }

        binding.gridVoice.setOnClickListener { startMic() }
        binding.gridClone.setOnClickListener { openCloneDialog() }
        binding.gridSpin.setOnClickListener { lastVoicePrompt = ""; pickTwoImages.launch("image/*") }
        binding.gridEnhance.setOnClickListener { triggerTpl("ROYAL_GOLD", "✨ Cinema HD") }
        binding.grid3D.setOnClickListener { triggerTpl("HOLOGRAM_3D", "💎 3D FaceLock") }
        binding.gridSlow.setOnClickListener { triggerTpl("WARP_SPEED", "⚡ Ultra Slow-Mo") }
        binding.gridKey.setOnClickListener { openKeyDialog() }
        binding.gridUpload.setOnClickListener { openUploadDialog() }
        binding.gridTikTok.setOnClickListener { Toast.makeText(this, "🎵 TikTok Connected!", Toast.LENGTH_SHORT).show() }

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
                AlertDialog.Builder(this).setTitle("✅ گیلری میں محفوظ ہو گئی!").setMessage("Movies/AIEditingProMax/${saved.name}")
                    .setPositiveButton("🎵 Post to TikTok") { _, _ ->
                        try { startActivity(Intent(Intent.ACTION_SEND).apply { type = "video/mp4"; setPackage("com.zhiliaoapp.musically"); putExtra(Intent.EXTRA_STREAM, Uri.fromFile(saved)) }) }
                        catch (e: Exception) { Toast.makeText(this, "گیلری سے اپ لوڈ کریں", Toast.LENGTH_LONG).show() }
                    }.setNegativeButton("ٹھیک ہے", null).show()
            }
        }
    }

    private fun switchTab(tab: String) {
        val on = Color.parseColor("#00F2EA"); val off = Color.parseColor("#9CA3AF")
        if (tab == "EDIT") {
            binding.sectionEditHome.visibility = View.VISIBLE; binding.sectionTemplates.visibility = View.GONE
            binding.navEdit.setTextColor(on); binding.navTemplates.setTextColor(off)
        } else {
            binding.sectionEditHome.visibility = View.GONE; binding.sectionTemplates.visibility = View.VISIBLE
            binding.navEdit.setTextColor(off); binding.navTemplates.setTextColor(on)
        }
    }

    private fun buildTemplatesGrid(q: String) {
        binding.templateGridContainer.removeAllViews()
        val list = TemplateStore.publicTemplates.filter { q.isEmpty() || it.title.contains(q, true) }.take(40)
        var i = 0
        while (i < list.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, 18); layoutParams = lp
            }
            row.addView(makeCapCutCard(list[i], i, true))
            if (i + 1 < list.size) row.addView(makeCapCutCard(list[i + 1], i + 1, false))
            binding.templateGridContainer.addView(row)
            i += 2
        }
    }

    private fun makeCapCutCard(t: CreatorTemplate, idx: Int, left: Boolean): MaterialCardView {
        val card = MaterialCardView(this).apply {
            setCardBackgroundColor(Color.parseColor("#121622"))
            strokeColor = Color.parseColor("#242C42"); strokeWidth = 2; radius = 26f
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (left) lp.setMargins(0, 0, 8, 0) else lp.setMargins(8, 0, 0, 0)
            layoutParams = lp
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val gradients = listOf(
            intArrayOf(Color.parseColor("#1E1B4B"), Color.parseColor("#06B6D4")),
            intArrayOf(Color.parseColor("#3B0764"), Color.parseColor("#EC4899")),
            intArrayOf(Color.parseColor("#064E3B"), Color.parseColor("#10B981")),
            intArrayOf(Color.parseColor("#451A03"), Color.parseColor("#F59E0B")),
            intArrayOf(Color.parseColor("#172554"), Color.parseColor("#3B82F6"))
        )
        val gd = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            gradients[idx % gradients.size]
        )

        val thumbFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 330)
            background = gd
        }
        val viewsCount = "${(idx * 7 + 14) % 95 + 12}.${(idx % 9) + 1}K"
        thumbFrame.addView(TextView(this).apply {
            text = "✂ $viewsCount"
            setTextColor(Color.WHITE); textSize = 11f; setTypeface(null, android.graphics.Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#66000000"))
            setPadding(16, 8, 16, 8)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM or android.view.Gravity.START)
        })
        thumbFrame.addView(TextView(this).apply {
            text = "▶"
            setTextColor(Color.WHITE); textSize = 26f
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER)
        })

        val infoBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 14, 18, 16) }
        infoBox.addView(TextView(this).apply { text = t.title; setTextColor(Color.WHITE); textSize = 12.5f; setTypeface(null, android.graphics.Typeface.BOLD); maxLines = 1 })
        infoBox.addView(TextView(this).apply { text = "👤 ${t.creator} • ${t.badge}"; setTextColor(Color.parseColor("#9CA3AF")); textSize = 10.5f; setPadding(0, 4, 0, 10) })
        infoBox.addView(MaterialButton(this).apply {
            text = "Use Template"; textSize = 11f; isAllCaps = false; setTextColor(Color.BLACK)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#00F2EA")); cornerRadius = 20
            setOnClickListener { triggerTpl(t.styleCode, t.title) }
        })

        box.addView(thumbFrame)
        box.addView(infoBox)
        card.addView(box)
        return card
    }

    private fun triggerTpl(code: String, label: String) {
        if (code == "STEERING_SPIN") { lastVoicePrompt = ""; pickTwoImages.launch("image/*"); return }
        if (mediaPath != null) runTpl(code, label)
        else {
            pendingAutoTpl = code
            Toast.makeText(this, "اس ٹیمپلیٹ کے لیے تصویر یا ویڈیو چنیں!", Toast.LENGTH_SHORT).show()
            pickMedia.launch(arrayOf("video/*", "image/*"))
        }
    }

    private fun runTpl(type: String, label: String) {
        val inp = mediaPath ?: return
        val out = File(cacheDir, "ProMax_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "$label لگ رہا ہے..."
        binding.exportOverlay.visibility = View.VISIBLE
        aiManager.processMediaTemplate(inp, isImageSelected, out.absolutePath, type) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE
            if (ok) showFinalPreview(out, label) else showErr("Tpl", msg)
        }}
    }

    private fun runSpin(i1: String, i2: String, prompt: String) {
        val out = File(cacheDir, "Spin_${System.currentTimeMillis()}.mp4")
        binding.tvExportTitle.text = "🎡 2-Photo Spin بن رہی ہے..."

        binding.exportOverlay.visibility = View.VISIBLE
        aiManager.processSteeringTransition(i1, i2, out.absolutePath, prompt) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE
            if (ok) showFinalPreview(out, "Steering Spin") else showErr("Spin", msg)
        }}
    }

    private fun showFinalPreview(videoFile: File, effectName: String) {
        outFile = videoFile
        binding.previewCard.visibility = View.VISIBLE
        binding.imagePreview.visibility = View.GONE
        binding.videoPreview.visibility = View.VISIBLE
        binding.videoPreview.setVideoPath(videoFile.absolutePath)
        binding.videoPreview.setOnPreparedListener { mp -> mp.isLooping = true; binding.videoPreview.start() }
        binding.videoPreview.start()
        binding.btnShareTikTok.isEnabled = true
        binding.btnShareTikTok.text = "💾 Save to Gallery & TikTok ($effectName Ready)"
        binding.btnShareTikTok.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#10B981"))
        binding.btnShareTikTok.setTextColor(Color.BLACK)
        binding.tvStatus.text = "✅ مکمل! ($effectName) لگ گیا ہے — نیچے سبز بٹن سے Save کریں"
    }

    private fun startMic() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM); putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault()) }
        try { voiceInput.launch(i) } catch (e: Exception) { showErr("Mic", e.toString()) }
    }

    private fun openCloneDialog() {
        val input = EditText(this).apply { hint = "ٹک ٹاک لنک پیسٹ کریں" }
        AlertDialog.Builder(this).setTitle("🔗 Link Clone").setView(input)
            .setPositiveButton("تصویر چنیں") { _, _ -> val u = input.text.toString().trim(); if (u.isNotEmpty()) { pendingCloneUrl = u; pickClonePhoto.launch("image/*") } }
            .setNegativeButton("Cancel", null).show()
    }

    private fun openAccountDialog() {
        val et = EditText(this).apply { hint = "@YourName"; setText(aiManager.getCreatorName()) }
        AlertDialog.Builder(this).setTitle("👤 Creator Account").setView(et)
            .setPositiveButton("Save") { _, _ -> val n = et.text.toString().trim(); if (n.isNotEmpty()) { aiManager.saveCreatorAccount(n, ""); binding.navMe.text = "👤\n$n" } }
            .setNegativeButton("Close", null).show()
    }

    private fun openKeyDialog() {
        val et = EditText(this).apply { hint = "Fal.ai Key"; setText(aiManager.getApiKey()) }
        AlertDialog.Builder(this).setTitle("🔑 Cloud AI Key").setView(et)
            .setPositiveButton("Save") { _, _ -> aiManager.saveApiKey(et.text.toString()) }.setNegativeButton("Cancel", null).show()
    }

    private fun openUploadDialog() {
        val c = aiManager.getCreatorName().ifEmpty { "@Creator" }
        val et = EditText(this).apply { hint = "نئے ٹیمپلیٹ کا نام" }
        AlertDialog.Builder(this).setTitle("➕ Publish ($c)").setView(et)
            .setPositiveButton("Publish") { _, _ -> val n = et.text.toString().trim(); if (n.isNotEmpty()) { TemplateStore.addUserTemplate(n, c, "New", "ROYAL_GOLD"); buildTemplatesGrid(""); switchTab("TEMPLATES") } }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showUrduGuide() {
        AlertDialog.Builder(this).setTitle("📖 اردو رہنمائی")
            .setMessage("1. Edit ٹیب: New video یا Edit photo دبائیں، پھر نیچے سے کوئی بھی بٹن دبائیں۔\n2. Templates ٹیب: 120 نئے ٹیمپلیٹس میں سے کسی پر بھی Use Template دبائیں۔\n3. Save: ویڈیو سامنے چلنے لگے تو نیچے سبز بٹن سے گیلری میں محفوظ کریں۔")
            .setPositiveButton("سمجھ آ گیا", null).show()
    }

    private fun showErr(src: String, msg: String) {
        ProMaxApp.logError(src, msg)
        runOnUiThread { binding.btnThreeLines.setTextColor(Color.RED); binding.tvStatus.text = "⚠️ نوٹس! ☰ دبائیں" }
    }
}
