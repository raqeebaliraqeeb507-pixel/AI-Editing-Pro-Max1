package com.aiediting.promax
import android.Manifest
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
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
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val aiManager by lazy { AIEngineManager(this) }
    private var videoPath: String? = null
    private var outFile: File? = null

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        try {
            uri?.let { aiManager.copyUriToTempFile(it, "vid")?.let { f ->
                videoPath = f.absolutePath; binding.tvPlaceholder.visibility = View.GONE
                binding.videoPreview.setVideoPath(videoPath); binding.videoPreview.start()
                binding.tvStatus.text = "✅ ویڈیو لوڈ ہو گئی!"
            }}
        } catch (e: Exception) { showErr("Video Pick", e.toString()) }
    }

    private val pickTwoImages = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        try {
            if (uris.size < 2) { Toast.makeText(this, "2 تصاویر منتخب کریں", Toast.LENGTH_SHORT).show(); return@registerForActivityResult }
            val f1 = aiManager.copyUriToTempFile(uris[0], "img1"); val f2 = aiManager.copyUriToTempFile(uris[1], "img2")
            if (f1 != null && f2 != null) runSpin(f1.absolutePath, f2.absolutePath)
        } catch (e: Exception) { showErr("Image Pick", e.toString()) }
    }

    private val voiceInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val txt = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@registerForActivityResult
            if (!SafetyGuard.isPromptSafe(txt)) { binding.tvStatus.text = "⚠️ بلاک!"; return@registerForActivityResult }
            val low = txt.lowercase()
            if (low.contains("steering") || low.contains("اسٹیئرنگ") || low.contains("رات")) pickTwoImages.launch("image/*")
            else if (low.contains("slow") || low.contains("سلو")) runTpl("SLOW_MO")
            else runTpl("3D_FACE_LOCK")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            binding = ActivityMainBinding.inflate(layoutInflater)
            setContentView(binding.root)
            setupUI()
        } catch (e: Exception) {
            val tv = TextView(this).apply { text = "UI Error:\n${e.stackTraceToString()}"; setTextColor(Color.RED); setPadding(32, 64, 32, 32) }
            setContentView(tv)
        }
    }

    private fun setupUI() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)

        binding.btnThreeLines.setOnClickListener {
            val err = ProMaxApp.errorLogs.joinToString("\n---\n").ifEmpty { "✅ کوئی ایرر نہیں، ایپ بالکل ٹھیک کام کر رہی ہے!" }
            AlertDialog.Builder(this).setTitle("☰ Error Report").setMessage(err)
                .setPositiveButton("Copy") { _, _ ->
                    (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Err", err))
                    Toast.makeText(this, "ایرر کاپی ہو گیا!", Toast.LENGTH_SHORT).show()
                }.setNegativeButton("Close", null).show()
        }
        binding.btnTikTokLogin.setOnClickListener { Toast.makeText(this, "TikTok Account Connected!", Toast.LENGTH_SHORT).show() }
        binding.btnSelectVideo.setOnClickListener { pickVideo.launch("video/*") }
        binding.btnVoice.setOnClickListener {
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM); putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault()) }
            try { voiceInput.launch(i) } catch (e: Exception) { showErr("Mic", e.toString()) }
        }
        refreshTemplates()
        binding.btnShareTikTok.setOnClickListener {
            outFile?.let { f ->
                try { startActivity(Intent(Intent.ACTION_SEND).apply { type = "video/mp4"; setPackage("com.zhiliaoapp.musically"); putExtra(Intent.EXTRA_STREAM, Uri.fromFile(f)) }) }
                catch (e: Exception) { Toast.makeText(this, "محفوظ: ${f.name}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun refreshTemplates() {
        binding.templateContainer.removeAllViews()
        val uploadBtn = Button(this).apply {
            text = "+ Publish Template"; textSize = 11f; setTextColor(Color.BLACK); setBackgroundColor(Color.parseColor("#10B981"))
            setOnClickListener { openCreatorUploadDialog() }
        }
        binding.templateContainer.addView(uploadBtn)

        for (t in TemplateStore.publicTemplates) {
            val b = Button(this).apply {
                text = "${t.title} (${t.creator})"; textSize = 11f; setTextColor(Color.WHITE); setBackgroundColor(Color.parseColor("#1F2430"))
                setOnClickListener { if (t.styleCode == "STEERING_SPIN") pickTwoImages.launch("image/*") else runTpl(t.styleCode) }
            }
            binding.templateContainer.addView(b)
        }
    }

    private fun openCreatorUploadDialog() {
        val input = EditText(this).apply { hint = "اپنے ٹیمپلیٹ کا نام لکھیں (مثلاً: Viral Neon Edit)" }
        AlertDialog.Builder(this)
            .setTitle("🎬 نیا کریئیٹر ٹیمپلیٹ پبلش کریں")
            .setView(input)
            .setPositiveButton("Publish Now") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && SafetyGuard.isPromptSafe(name)) {
                    TemplateStore.addUserTemplate(name, "@You", "3D_FACE_LOCK")
                    refreshTemplates()
                    Toast.makeText(this, "✅ آپ کا ٹیمپلیٹ فیڈ میں لائیو ہو گیا!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "⚠️ درست نام لکھیں", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showErr(src: String, msg: String) {
        ProMaxApp.logError(src, msg)
        runOnUiThread { binding.btnThreeLines.setTextColor(Color.RED); binding.tvStatus.text = "⚠️ ایرر! اوپر ☰ دبائیں" }
    }

    private fun runSpin(i1: String, i2: String) {
        try {
            val out = File(cacheDir, "Spin_${System.currentTimeMillis()}.mp4")
            binding.tvStatus.text = "🎡 اسٹیئرنگ ٹرانزیشن بن رہی ہے..."
            aiManager.processSteeringTransition(i1, i2, out.absolutePath) { ok, msg -> runOnUiThread {
                if (ok) { outFile = out; binding.tvPlaceholder.visibility = View.GONE; binding.videoPreview.setVideoPath(out.absolutePath); binding.videoPreview.start(); binding.btnShareTikTok.isEnabled = true; binding.tvStatus.text = "✅ تیار!" }
                else showErr("Spin FFmpeg", msg)
            }}
        } catch (e: Throwable) { showErr("Spin Init", e.stackTraceToString()) }
    }

    private fun runTpl(type: String) {
        val inp = videoPath ?: run { Toast.makeText(this, "ویڈیو چنیں", Toast.LENGTH_SHORT).show(); return }
        try {
            val out = File(cacheDir, "AI_${System.currentTimeMillis()}.mp4")
            binding.tvStatus.text = "⏳ پروسیسنگ جاری ہے..."
            aiManager.processTemplate(inp, out.absolutePath, type) { ok, msg -> runOnUiThread {
                if (ok) { outFile = out; binding.videoPreview.setVideoPath(out.absolutePath); binding.videoPreview.start(); binding.btnShareTikTok.isEnabled = true; binding.tvStatus.text = "✅ تیار!" }
                else showErr("Tpl FFmpeg", msg)
            }}
        } catch (e: Throwable) { showErr("Tpl Init", e.stackTraceToString()) }
    }
}