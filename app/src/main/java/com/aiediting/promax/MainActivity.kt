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
import android.view.Gravity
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
    private var pendingAutoTemplateCode: String? = null

    private val pickMedia = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            aiManager.copyMediaToTempFile(it)?.let { (f, isImg) ->
                mediaPath = f.absolutePath
                isImageSelected = isImg
                outFile = null
                binding.previewCard.visibility = View.VISIBLE

                val autoTpl = pendingAutoTemplateCode
                pendingAutoTemplateCode = null
                if (autoTpl != null) {
                    runTpl(autoTpl)
                    return@let
                }

                if (isImg) {
                    binding.videoPreview.visibility = View.GONE
                    binding.imagePreview.visibility = View.VISIBLE
                    binding.imagePreview.setImageURI(Uri.fromFile(f))
                    binding.tvStatus.text = "🖼️ تصویر لوڈ! اب نیچے سے کوئی بھی ٹیمپلیٹ دبائیں یا بولیں"
                } else {
                    binding.imagePreview.visibility = View.GONE
                    binding.videoPreview.visibility = View.VISIBLE
                    binding.videoPreview.setVideoPath(mediaPath)
                    binding.videoPreview.start()
                    binding.tvStatus.text = "🎬 ویڈیو لوڈ! اب نیچے سے ٹیمپلیٹ دبائیں یا بولیں"
                }
            }
        }
    }

    private val pickTwoImages = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.size < 2) { Toast.makeText(this, "براہِ کرم 2 تصاویر (دن اور رات والی) چنیں", Toast.LENGTH_SHORT).show(); return@registerForActivityResult }
        val p1 = aiManager.copyMediaToTempFile(uris[0])?.first
        val p2 = aiManager.copyMediaToTempFile(uris[1])?.first
        if (p1 != null && p2 != null) {
            binding.previewCard.visibility = View.VISIBLE
            runSpin(p1.absolutePath, p2.absolutePath, lastVoicePrompt)
        }
    }

    private val pickClonePhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { aiManager.copyMediaToTempFile(it)?.first?.let { f ->
            binding.previewCard.visibility = View.VISIBLE
            val out = File(cacheDir, "Clone_${System.currentTimeMillis()}.mp4")
            binding.exportOverlay.visibility = View.VISIBLE
            binding.tvStatus.text = "🔗 ٹک ٹاک اسٹائل اور آپ کی تصویر سے ویڈیو بن رہی ہے..."
            aiManager.processLinkClone(pendingCloneUrl, f.absolutePath, out.absolutePath) { ok, msg -> runOnUiThread {
                binding.exportOverlay.visibility = View.GONE
                if (ok) showFinalPreview(out) else showErr("Clone", msg)
            }}
        }}
    }

    private val voiceInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val txt = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@registerForActivityResult
            if (!SafetyGuard.isPromptSafe(txt)) { binding.tvStatus.text = "⚠️ بلاک!"; return@registerForActivityResult }
            lastVoicePrompt = txt; binding.tvStatus.text = "🎙️ حکم: $txt"
            val low = txt.lowercase()
            when {
                low.contains("steering") || low.contains("spin") || low.contains("رات") || low.contains("اسٹیئرنگ") -> pickTwoImages.launch("image/*")
                low.contains("slow") || low.contains("سلو") -> triggerTemplateOrPick("SLOW_MO")
                low.contains("beat") || low.contains("music") || low.contains("میوزک") -> triggerTemplateOrPick("CYBER_BEAT")
                else -> triggerTemplateOrPick("CINEMA_PRO")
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

        binding.btnThreeLines.setOnClickListener {
            val err = ProMaxApp.errorLogs.joinToString("\n---\n").ifEmpty { "✅ کوئی ایرر نہیں! اسٹوڈیو بہترین کام کر رہا ہے۔" }
            AlertDialog.Builder(this).setTitle("☰ Studio Diagnostics").setMessage(err)
                .setPositiveButton("🔑 Set AI Key") { _, _ -> openKeyDialog() }
                .setNeutralButton("Copy") { _, _ -> (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Err", err)) }
                .setNegativeButton("Close", null).show()
        }
        binding.btnHelpGuide.setOnClickListener { showUrduHelpDialog() }
        binding.btnTikTokLogin.setOnClickListener { Toast.makeText(this, "🎵 TikTok Connected!", Toast.LENGTH_SHORT).show() }
        binding.cardNewProject.setOnClickListener {
            pendingAutoTemplateCode = null
            pickMedia.launch(arrayOf("video/*", "image/*"))
        }
        binding.btnVoice.setOnClickListener {
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM); putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault()) }
            try { voiceInput.launch(i) } catch (e: Exception) { showErr("Mic", e.toString()) }
        }
        binding.btnToolClone.setOnClickListener {
            val input = EditText(this).apply { hint = "ٹک ٹاک ویڈیو کا لنک پیسٹ کریں" }
            AlertDialog.Builder(this).setTitle("🔗 Clone TikTok Video").setView(input)
                .setPositiveButton("اپنی تصویر چنیں") { _, _ ->
                    val url = input.text.toString().trim()
                    if (url.isNotEmpty()) { pendingCloneUrl = url; pickClonePhoto.launch("image/*") }
                }.setNegativeButton("Cancel", null).show()
        }
        binding.btnToolKey.setOnClickListener { openKeyDialog() }
        binding.btnToolUpload.setOnClickListener { openUploadDialog() }
        refreshTemplates()

        binding.btnShareTikTok.setOnClickListener {
            val file = outFile ?: return@setOnClickListener
            val saved = aiManager.exportToPublicGallery(file)
            if (saved != null) {
                MediaScannerConnection.scanFile(this, arrayOf(saved.absolutePath), arrayOf("video/mp4"), null)
                AlertDialog.Builder(this)
                    .setTitle("✅ ویڈیو گیلری میں محفوظ ہو گئی!")
                    .setMessage("مقام: Movies/AIEditingProMax/${saved.name}")
                    .setPositiveButton("🎵 Post to TikTok") { _, _ ->
                        try { startActivity(Intent(Intent.ACTION_SEND).apply { type = "video/mp4"; setPackage("com.zhiliaoapp.musically"); putExtra(Intent.EXTRA_STREAM, Uri.fromFile(saved)) }) }
                        catch (e: Exception) { Toast.makeText(this, "ٹک ٹاک کھول کر گیلری سے اپ لوڈ کریں", Toast.LENGTH_LONG).show() }
                    }
                    .setNegativeButton("ٹھیک ہے", null).show()
            }
        }
    }

    private fun triggerTemplateOrPick(code: String) {
        if (code == "STEERING_SPIN") {
            lastVoicePrompt = ""
            Toast.makeText(this, "2 تصاویر منتخب کریں (پہلی اور دوسری)", Toast.LENGTH_SHORT).show()
            pickTwoImages.launch("image/*")
            return
        }
        if (mediaPath != null) {
            runTpl(code)
        } else {
            pendingAutoTemplateCode = code
            Toast.makeText(this, "اس ٹیمپلیٹ کے لیے اپنی تصویر یا ویڈیو چنیں!", Toast.LENGTH_SHORT).show()
            pickMedia.launch(arrayOf("video/*", "image/*"))
        }
    }

    private fun refreshTemplates() {
        binding.templateContainer.removeAllViews()
        for (t in TemplateStore.publicTemplates) {
            val card = MaterialCardView(this).apply {
                setCardBackgroundColor(Color.parseColor("#131724"))
                strokeColor = Color.parseColor("#252C42")
                strokeWidth = 2
                radius = 36f
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, 20)
                layoutParams = lp
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(32, 24, 24, 24)
            }
            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            infoCol.addView(TextView(this).apply { text = "✨ ${t.title}"; setTextColor(Color.WHITE); textSize = 14f; setTypeface(null, android.graphics.Typeface.BOLD) })
            infoCol.addView(TextView(this).apply { text = "${t.creator} • ${t.badge}"; setTextColor(Color.parseColor("#9CA3AF")); textSize = 11f })

            val useBtn = MaterialButton(this).apply {
                text = "Use Template"
                textSize = 11.5f
                isAllCaps = false
                setTextColor(Color.BLACK)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#00F2EA"))
                cornerRadius = 28
                setOnClickListener { triggerTemplateOrPick(t.styleCode) }
            }
            row.addView(infoCol)
            row.addView(useBtn)
            card.addView(row)
            binding.templateContainer.addView(card)
        }
    }

    private fun showFinalPreview(videoFile: File) {
        outFile = videoFile
        binding.previewCard.visibility = View.VISIBLE
        binding.imagePreview.visibility = View.GONE
        binding.videoPreview.visibility = View.VISIBLE
        binding.videoPreview.setVideoPath(videoFile.absolutePath)
        binding.videoPreview.setOnPreparedListener { mp -> mp.isLooping = true; binding.videoPreview.start() }
        binding.videoPreview.start()
        binding.btnShareTikTok.isEnabled = true
        binding.btnShareTikTok.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#10B981"))
        binding.btnShareTikTok.setTextColor(Color.BLACK)
        binding.tvStatus.text = "👀 سامنے بنی ہوئی ویڈیو چیک کریں! پسند آئے تو نیچے سبز بٹن سے Save کریں"
    }

    private fun showUrduHelpDialog() {
        val guide = "CapCut اسٹائل میں ویڈیو بنانے کے 2 آسان طریقے:\n\n" +
            "طریقہ 1 (ریڈی میڈ ٹیمپلیٹ — 1 کلک):\n" +
            "نیچے دیے گئے کسی بھی ٹیمپلیٹ کے سامنے 'Use Template' بٹن دبائیں، گیلری سے اپنی تصویر یا ویڈیو چنیں، ٹیمپلیٹ خودکار لگ کر سامنے ویڈیو چلنے لگے گی!\n\n" +
            "طریقہ 2 (خود ایڈٹ کریں — New Project):\n" +
            "سب سے اوپر نیلے رنگ کا 'New Project' کارڈ دبائیں، اپنی ویڈیو/تصویر چنیں اور پھر اپنی مرضی سے Voice AI یا ایفیکٹ لگائیں۔\n\n" +
            "محفوظ کریں (Save to Gallery):\n" +
            "سامنے ویڈیو دیکھ کر مطمئن ہونے کے بعد سب سے نیچے سبز بٹن دبائیں، ویڈیو گیلری میں سیو ہو جائے گی!"
        AlertDialog.Builder(this).setTitle("📖 اردو رہنمائی (Guide)").setMessage(guide).setPositiveButton("سمجھ آ گیا", null).show()
    }

    private fun openKeyDialog() {
        val input = EditText(this).apply { hint = "Fal.ai API Key یہاں پیسٹ کریں"; setText(aiManager.getApiKey()) }
        AlertDialog.Builder(this).setTitle("🔑 Cloud AI Key").setView(input)
            .setPositiveButton("Save") { _, _ -> aiManager.saveApiKey(input.text.toString()); Toast.makeText(this, "Key Saved!", Toast.LENGTH_SHORT).show() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun openUploadDialog() {
        val input = EditText(this).apply { hint = "نئے ٹیمپلیٹ کا نام لکھیں" }
        AlertDialog.Builder(this).setTitle("➕ Publish Template").setView(input)
            .setPositiveButton("Publish") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && SafetyGuard.isPromptSafe(name)) { TemplateStore.addUserTemplate(name, "@You", "CINEMA_PRO"); refreshTemplates() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showErr(src: String, msg: String) {
        ProMaxApp.logError(src, msg)
        runOnUiThread { binding.btnThreeLines.setTextColor(Color.RED); binding.tvStatus.text = "⚠️ نوٹس! تفصیل کے لیے ☰ دبائیں" }
    }

    private fun runSpin(i1: String, i2: String, prompt: String) {
        val out = File(cacheDir, "CinemaSpin_${System.currentTimeMillis()}.mp4")
        binding.exportOverlay.visibility = View.VISIBLE
        binding.tvStatus.text = "🎡 ویڈیو بن رہی ہے..."
        aiManager.processSteeringTransition(i1, i2, out.absolutePath, prompt) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE
            if (ok) showFinalPreview(out) else showErr("Spin", msg)
        }}
    }

    private fun runTpl(type: String) {
        val inp = mediaPath ?: return
        val out = File(cacheDir, "CinemaHD_${System.currentTimeMillis()}.mp4")
        binding.exportOverlay.visibility = View.VISIBLE
        binding.tvStatus.text = "✨ ٹیمپلیٹ لگ رہا ہے (1080p HD)..."
        aiManager.processMediaTemplate(inp, isImageSelected, out.absolutePath, type) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE
            if (ok) showFinalPreview(out) else showErr("Tpl", msg)
        }}
    }
}
