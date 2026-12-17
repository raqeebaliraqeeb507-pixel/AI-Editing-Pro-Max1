package com.aiediting.promax
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.speech.RecognizerIntent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aiediting.promax.databinding.ActivityMainBinding
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var aiManager: AIEngineManager
    private var videoPath: String? = null
    private var outFile: File? = null

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            aiManager.copyUriToTempFile(it)?.let { f ->
                videoPath = f.absolutePath
                binding.tvPlaceholder.visibility = View.GONE
                binding.videoPreview.setVideoPath(videoPath)
                binding.videoPreview.start()
                binding.tvStatus.text = "✅ ویڈیو لوڈ! نیچے کسی بھی 1-Click ٹیمپلیٹ پر ہاتھ لگائیں۔"
            }
        }
    }

    private val voiceInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@registerForActivityResult
            if (!SafetyGuard.isPromptSafe(text)) {
                binding.tvStatus.text = "⚠️ ممنوعہ مواد بلاک کر دیا گیا!"
                return@registerForActivityResult
            }
            binding.tvStatus.text = "کمانڈ: $text"
            val low = text.lowercase()
            when {
                low.contains("slow") || low.contains("سلو") -> runTemplate("SLOW_MO")
                low.contains("3d") || low.contains("face") || low.contains("چہرہ") -> runTemplate("3D_FACE_LOCK")
                low.contains("hdr") || low.contains("cinema") -> runTemplate("CINEMA_HDR")
                else -> runTemplate("CYBERPUNK")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        aiManager = AIEngineManager(this)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
        }
        loadCreatorTemplates()
        binding.btnTikTokLogin.setOnClickListener {
            Toast.makeText(this, "TikTok Account Connected!", Toast.LENGTH_SHORT).show()
        }
        binding.btnPublishTpl.setOnClickListener {
            Toast.makeText(this, "آپ کا ٹیمپلیٹ پبلک فیڈ میں شائع ہونے کے لیے تیار ہے!", Toast.LENGTH_LONG).show()
        }
        binding.btnSelectVideo.setOnClickListener { pickVideo.launch("video/*") }
        binding.btnVoice.setOnClickListener {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            }
            try { voiceInput.launch(intent) } catch (e: Exception) { Toast.makeText(this, "مائیک دستیاب نہیں", Toast.LENGTH_SHORT).show() }
        }
        binding.btnShareTikTok.setOnClickListener {
            outFile?.let { f ->
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "video/mp4"; setPackage("com.zhiliaoapp.musically")
                    putExtra(Intent.EXTRA_STREAM, Uri.fromFile(f))
                }
                try { startActivity(share) } catch (e: Exception) { Toast.makeText(this, "ویڈیو محفوظ: ${f.name}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun loadCreatorTemplates() {
        binding.templateContainer.removeAllViews()
        for (tpl in TemplateStore.publicTemplates) {
            val btn = Button(this).apply {
                text = "${tpl.title}\n(${tpl.creator} • ${tpl.badge})"
                textSize = 11f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#1F2430"))
                val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                params.setMargins(0, 0, 16, 0)
                layoutParams = params
                setPadding(24, 16, 24, 16)
                setOnClickListener { runTemplate(tpl.styleCode) }
            }
            binding.templateContainer.addView(btn)
        }
    }

    private fun runTemplate(type: String) {
        val inp = videoPath ?: run { Toast.makeText(this, "پہلے ویڈیو منتخب کریں", Toast.LENGTH_SHORT).show(); return }
        val target = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: cacheDir, "AIPro_${System.currentTimeMillis()}.mp4")
        binding.tvStatus.text = "⏳ 1-Click AI رینڈرنگ جاری ہے (No Watermark)..."
        aiManager.processTemplate(inp, target.absolutePath, type) { ok, msg ->
            runOnUiThread {
                if (ok) {
                    outFile = target
                    binding.videoPreview.setVideoPath(target.absolutePath)
                    binding.videoPreview.start()
                    binding.btnShareTikTok.isEnabled = true
                    binding.tvStatus.text = "✅ ویڈیو تیار ہے! محفوظ: ${target.name}"
                } else binding.tvStatus.text = "❌ ایرر: $msg"
            }
        }
    }
}