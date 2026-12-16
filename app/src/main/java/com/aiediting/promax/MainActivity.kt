package com.aiediting.promax
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.speech.RecognizerIntent
import android.view.View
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
                binding.tvStatus.text = "ویڈیو لوڈ ہو گئی! ٹیمپلیٹ چنیں یا بولیں۔"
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
        binding.btnTikTokLogin.setOnClickListener {
            Toast.makeText(this, "TikTok Login SDK تیار ہے (Client Key درکار)", Toast.LENGTH_SHORT).show()
        }
        binding.btnSelectVideo.setOnClickListener { pickVideo.launch("video/*") }
        binding.btnVoice.setOnClickListener {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            }
            try { voiceInput.launch(intent) } catch (e: Exception) { Toast.makeText(this, "مائیک دستیاب نہیں", Toast.LENGTH_SHORT).show() }
        }
        binding.btnFaceLock.setOnClickListener { runTemplate("3D_FACE_LOCK") }
        binding.btnSlowMo.setOnClickListener { runTemplate("SLOW_MO") }
        binding.btnCyber.setOnClickListener { runTemplate("CYBERPUNK") }
        binding.btnShareTikTok.setOnClickListener {
            outFile?.let { f ->
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "video/mp4"; setPackage("com.zhiliaoapp.musically")
                    putExtra(Intent.EXTRA_STREAM, Uri.fromFile(f))
                }
                try { startActivity(share) } catch (e: Exception) { Toast.makeText(this, "ویڈیو محفوظ ہے: ${f.name}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun runTemplate(type: String) {
        val inp = videoPath ?: run { Toast.makeText(this, "پہلے ویڈیو منتخب کریں", Toast.LENGTH_SHORT).show(); return }
        val target = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: cacheDir, "AIPro_${System.currentTimeMillis()}.mp4")
        binding.tvStatus.text = "⏳ ایچ ڈی رینڈرنگ جاری ہے..."
        aiManager.processTemplate(inp, target.absolutePath, type) { ok, msg ->
            runOnUiThread {
                if (ok) {
                    outFile = target
                    binding.videoPreview.setVideoPath(target.absolutePath)
                    binding.videoPreview.start()
                    binding.btnShareTikTok.isEnabled = true
                    binding.tvStatus.text = "✅ تیار ہے! محفوظ: ${target.name}"
                } else binding.tvStatus.text = "❌ ایرر: $msg"
            }
        }
    }
}
