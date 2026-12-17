package com.aiediting.promax
import android.Manifest
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.speech.RecognizerIntent
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aiediting.promax.databinding.ActivityMainBinding
import com.google.android.material.button.MaterialButton
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val aiManager by lazy { AIEngineManager(this) }
    private var videoPath: String? = null
    private var outFile: File? = null
    private var lastVoicePrompt = ""
    private var pendingCloneUrl = ""

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { aiManager.copyUriToTempFile(it, "vid")?.let { f ->
            videoPath = f.absolutePath; binding.tvPlaceholder.visibility = View.GONE
            binding.videoPreview.setVideoPath(videoPath); binding.videoPreview.start()
            binding.tvStatus.text = "Video Loaded! Pick a Template below."
        }}
    }

    private val pickTwoImages = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.size < 2) { Toast.makeText(this, "Select 2 Images", Toast.LENGTH_SHORT).show(); return@registerForActivityResult }
        val f1 = aiManager.copyUriToTempFile(uris[0], "img1"); val f2 = aiManager.copyUriToTempFile(uris[1], "img2")
        if (f1 != null && f2 != null) runSpin(f1.absolutePath, f2.absolutePath, lastVoicePrompt)
    }

    private val pickClonePhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { aiManager.copyUriToTempFile(it, "img")?.let { f ->
            val out = File(cacheDir, "Clone_${System.currentTimeMillis()}.mp4")
            binding.exportOverlay.visibility = View.VISIBLE
            binding.tvStatus.text = "Cloning TikTok Style + Your Photo..."
            aiManager.processLinkClone(pendingCloneUrl, f.absolutePath, out.absolutePath) { ok, msg -> runOnUiThread {
                binding.exportOverlay.visibility = View.GONE
                if (ok) { outFile = out; binding.tvPlaceholder.visibility = View.GONE; binding.videoPreview.setVideoPath(out.absolutePath); binding.videoPreview.start(); binding.btnShareTikTok.isEnabled = true; binding.tvStatus.text = "Cloned Video Ready!" }
                else showErr("Clone", msg)
            }}
        }}
    }

    private val voiceInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val txt = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@registerForActivityResult
            if (!SafetyGuard.isPromptSafe(txt)) { binding.tvStatus.text = "Blocked!"; return@registerForActivityResult }
            lastVoicePrompt = txt; binding.tvStatus.text = "Voice: $txt"
            val low = txt.lowercase()
            when {
                low.contains("steering") || low.contains("spin") || low.contains("same") || low.contains("رات") || low.contains("اسٹیئرنگ") -> pickTwoImages.launch("image/*")
                low.contains("slow") || low.contains("سلو") -> runTpl("SLOW_MO")
                low.contains("trim") || low.contains("cut") || low.contains("کاٹ") -> runTpl("AUTO_TRIM")
                low.contains("beat") || low.contains("music") || low.contains("میوزک") -> runTpl("CYBER_BEAT")
                else -> runTpl("CINEMA_PRO")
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
            val err = ProMaxApp.errorLogs.joinToString("\n---\n").ifEmpty { "No Errors! 1080p Cinema Studio Active." }
            AlertDialog.Builder(this).setTitle("Studio Diagnostics").setMessage(err)
                .setPositiveButton("Set AI Key") { _, _ -> openKeyDialog() }
                .setNeutralButton("Copy") { _, _ -> (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Err", err)) }
                .setNegativeButton("Close", null).show()
        }
        binding.btnHelpGuide.setOnClickListener { showUrduHelpDialog() }
        binding.btnTikTokLogin.setOnClickListener { Toast.makeText(this, "TikTok Connected!", Toast.LENGTH_SHORT).show() }
        binding.btnSelectVideo.setOnClickListener { pickVideo.launch("video/*") }
        binding.btnVoice.setOnClickListener {
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM); putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault()) }
            try { voiceInput.launch(i) } catch (e: Exception) { showErr("Mic", e.toString()) }
        }

        binding.btnToolClone.setOnClickListener {
            val input = EditText(this).apply { hint = "Paste TikTok Video Link Here" }
            AlertDialog.Builder(this).setTitle("Clone Any TikTok Video").setView(input)
                .setPositiveButton("Select My Photo") { _, _ ->
                    val url = input.text.toString().trim()
                    if (url.isNotEmpty()) { pendingCloneUrl = url; pickClonePhoto.launch("image/*") }
                }.setNegativeButton("Cancel", null).show()
        }
        binding.btnToolSpin.setOnClickListener {
            lastVoicePrompt = ""
            Toast.makeText(this, "Select 2 Images for Spin Transition", Toast.LENGTH_SHORT).show()
            pickTwoImages.launch("image/*")
        }
        binding.btnToolKey.setOnClickListener { openKeyDialog() }
        binding.btnToolUpload.setOnClickListener { openUploadDialog() }

        refreshTemplates()
        binding.btnShareTikTok.setOnClickListener {
            outFile?.let { f ->
                try { startActivity(Intent(Intent.ACTION_SEND).apply { type = "video/mp4"; setPackage("com.zhiliaoapp.musically"); putExtra(Intent.EXTRA_STREAM, Uri.fromFile(f)) }) }
                catch (e: Exception) { Toast.makeText(this, "Saved: ${f.name}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun showUrduHelpDialog() {
        val guide = "AI Editing Pro Max استعمال کرنے کا مکمل طریقہ (اردو گائیڈ):\n\n" +
            "1. نئی ویڈیو ایڈٹ کریں (New Project):\n" +
            "نیلے رنگ کے 'New Project' بٹن پر کلک کریں اور گیلری سے کوئی بھی ویڈیو چنیں، پھر نیچے دیے گئے ٹیمپلیٹس پر ہاتھ لگائیں۔\n\n" +
            "2. بول کر ویڈیو بنائیں (Voice AI Edit):\n" +
            "جامنی رنگ کے 'Voice AI Edit' بٹن کو دبائیں اور اپنی زبان (اردو، پنجابی یا انگلش) میں بولیں:\n" +
            "- ویڈیو کو سلو موشن کر دو\n" +
            "- اسٹیئرنگ گھما کر دن سے رات کر دو\n" +
            "- ویڈیو کو سنیما ایچ ڈی بنا دو\n\n" +
            "3. ٹک ٹاک لنک سے ویڈیو کلون کریں (Link Clone):\n" +
            "ٹک ٹاک ویڈیو کا لنک کاپی کریں، 'Link Clone' دبا کر پیسٹ کریں اور اپنی تصویر چنیں—بالکل ویسی ویڈیو بن جائے گی۔\n\n" +
            "4. اسٹیئرنگ وہیل ٹرانزیشن (Spin AI):\n" +
            "'Spin AI' دبائیں اور گیلری سے 2 تصاویر (دن اور رات والی) چنیں۔\n\n" +
            "5. کوئی مسئلہ آئے تو کیا کریں؟ (☰ مینو):\n" +
            "اوپر بائیں کونے میں '☰' پر کلک کر کے ایرر رپورٹ دیکھیں یا Cloud AI Key لگائیں۔"

        AlertDialog.Builder(this)
            .setTitle("ویڈیو ایڈیٹنگ رہنمائی (Urdu Guide)")
            .setMessage(guide)
            .setPositiveButton("سمجھ آ گیا", null)
            .show()
    }

    private fun openKeyDialog() {
        val input = EditText(this).apply { hint = "Paste Fal.ai API Key"; setText(aiManager.getApiKey()) }
        AlertDialog.Builder(this).setTitle("Cloud AI Start-End Key").setView(input)
            .setPositiveButton("Save") { _, _ -> aiManager.saveApiKey(input.text.toString()); Toast.makeText(this, "Key Saved!", Toast.LENGTH_SHORT).show() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun refreshTemplates() {
        binding.templateContainer.removeAllViews()
        for (t in TemplateStore.publicTemplates) {
            val cardBtn = MaterialButton(this).apply {
                text = "${t.title}\n${t.creator} • ${t.badge}"
                textSize = 11f
                isAllCaps = false
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#141824"))
                strokeColor = ColorStateList.valueOf(Color.parseColor("#2A3147"))
                strokeWidth = 2
                cornerRadius = 28
                setPadding(32, 18, 32, 18)
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 16, 0)
                layoutParams = lp
                setOnClickListener {
                    lastVoicePrompt = ""

                    if (t.styleCode == "STEERING_SPIN") pickTwoImages.launch("image/*") else runTpl(t.styleCode)
                }
            }
            binding.templateContainer.addView(cardBtn)
        }
    }

    private fun openUploadDialog() {
        val input = EditText(this).apply { hint = "Template Name" }
        AlertDialog.Builder(this).setTitle("Publish Creator Template").setView(input)
            .setPositiveButton("Publish") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && SafetyGuard.isPromptSafe(name)) { TemplateStore.addUserTemplate(name, "@You", "CINEMA_PRO"); refreshTemplates() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showErr(src: String, msg: String) {
        ProMaxApp.logError(src, msg)
        runOnUiThread { binding.btnThreeLines.setTextColor(Color.RED); binding.tvStatus.text = "Error! Tap 3-Lines" }
    }

    private fun runSpin(i1: String, i2: String, prompt: String) {
        val out = File(cacheDir, "CinemaSpin_${System.currentTimeMillis()}.mp4")
        binding.exportOverlay.visibility = View.VISIBLE
        binding.tvStatus.text = "Rendering 1080p Cinema AI..."
        aiManager.processSteeringTransition(i1, i2, out.absolutePath, prompt) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE
            if (ok) { outFile = out; binding.tvPlaceholder.visibility = View.GONE; binding.videoPreview.setVideoPath(out.absolutePath); binding.videoPreview.start(); binding.btnShareTikTok.isEnabled = true; binding.tvStatus.text = "1080p Cinema Video Ready!" }
            else showErr("Spin", msg)
        }}
    }

    private fun runTpl(type: String) {
        val inp = videoPath ?: run { Toast.makeText(this, "Pick Video from New Project", Toast.LENGTH_SHORT).show(); return }
        val out = File(cacheDir, "CinemaHD_${System.currentTimeMillis()}.mp4")
        binding.exportOverlay.visibility = View.VISIBLE
        binding.tvStatus.text = "Rendering 1080p Cinema HD..."
        aiManager.processTemplate(inp, out.absolutePath, type) { ok, msg -> runOnUiThread {
            binding.exportOverlay.visibility = View.GONE
            if (ok) { outFile = out; binding.tvPlaceholder.visibility = View.GONE; binding.videoPreview.setVideoPath(out.absolutePath); binding.videoPreview.start(); binding.btnShareTikTok.isEnabled = true; binding.tvStatus.text = "1080p Cinema Video Ready!" }
            else showErr("Tpl", msg)
        }}
    }
}
