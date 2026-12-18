package com.aiediting.promax

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aiediting.promax.databinding.ActivityMainBinding
import com.google.android.material.card.MaterialCardView
import java.io.File
import java.util.*

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val aiManager by lazy { AIEngineManager(this) }
    private val selectedMedia = mutableListOf<MediaItem>()
    private var allMedia = mutableListOf<MediaItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            binding = ActivityMainBinding.inflate(layoutInflater)
            setContentView(binding.root)
            setupNavigation()
            setupHomeActions()
            setupMediaPicker()
            setupEditor()
            setupTemplates()
            setupAiTools()
            checkPermissions()
        } catch (e: Exception) {
            ProMaxApp.logError("Init", e.toString())
            setContentView(TextView(this).apply { text = "Error: $e"; setTextColor(Color.RED) })
        }
    }

    private fun setupAiTools() {
        val tools = listOf(
            binding.toolAutoCut, binding.toolRetouch, binding.toolAiGenerator,
            binding.toolAutoEnhance, binding.toolPhotoEditor, binding.toolRemoveBg,
            binding.toolTeleprompter, binding.toolCamera, binding.toolImageEnhancer
        )
        tools.forEach { tool ->
            tool.setOnClickListener {
                val name = (it as Button).text.toString()
                if (selectedMedia.isNotEmpty()) {
                    runToolOnSelected(name)
                } else {
                    Toast.makeText(this, "Select media first for $name", Toast.LENGTH_SHORT).show()
                    showMediaPicker()
                }
            }
        }
    }

    private fun runToolOnSelected(toolName: String) {
        val item = selectedMedia.first()
        val out = File(cacheDir, "${toolName}_${System.currentTimeMillis()}.mp4")
        showExportProgress()
        aiManager.applyProStudioTool(item.path, out.absolutePath, toolName, "") { ok, msg ->
            runOnUiThread {
                if (ok) {
                    Toast.makeText(this, "$toolName Applied!", Toast.LENGTH_SHORT).show()
                } else {
                    ProMaxApp.logError(toolName, msg)
                    Toast.makeText(this, "Error applying $toolName", Toast.LENGTH_SHORT).show()
                }
                binding.exportProgressContainer.visibility = View.GONE
                binding.mainAppContainer.visibility = View.VISIBLE
            }
        }
    }

    private fun checkPermissions() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (perms.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
            ActivityCompat.requestPermissions(this, perms, 101)
        }
    }

    private fun setupNavigation() {
        val navItems = listOf(binding.navEdit, binding.navTemplates, binding.navAiLab, binding.navLibrary, binding.navMe)
        val containers = listOf(binding.tabEditContainer, binding.tabTemplatesContainer, binding.tabAiLabContainer, binding.tabLibraryContainer, binding.tabMeContainer)
        val texts = listOf(binding.txtNavEdit, binding.txtNavTemplates, binding.txtNavAiLab, binding.txtNavLibrary, binding.txtNavMe)

        navItems.forEachIndexed { index, layout ->
            layout.setOnClickListener {
                containers.forEach { it.visibility = View.GONE }
                texts.forEach { it.setTextColor(Color.parseColor("#888888")) }
                
                containers[index].visibility = View.VISIBLE
                texts[index].setTextColor(Color.parseColor("#00F2EA"))
            }
        }
    }

    private fun setupHomeActions() {
        binding.btnNewProject.setOnClickListener {
            showMediaPicker()
        }
        binding.btnEditPhoto.setOnClickListener {
            showMediaPicker(onlyPhotos = true)
        }
        
        // Mock Creator ID
        val name = aiManager.getCreatorName().ifEmpty { "Creator_123" }
        binding.tvCreatorId.text = "ID: @$name"
        binding.etProfileName.setText(name)
        
        binding.btnPublishTemplate.setOnClickListener {
            Toast.makeText(this, "Template Published!", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showMediaPicker(onlyPhotos: Boolean = false) {
        binding.mainAppContainer.visibility = View.GONE
        binding.mediaPickerContainer.visibility = View.VISIBLE
        loadMedia(onlyPhotos)
    }

    private fun setupMediaPicker() {
        binding.btnClosePicker.setOnClickListener {
            binding.mediaPickerContainer.visibility = View.GONE
            binding.mainAppContainer.visibility = View.VISIBLE
        }

        binding.btnPickerNext.setOnClickListener {
            if (selectedMedia.isNotEmpty()) {
                openEditor()
            } else {
                Toast.makeText(this, "Select at least one item", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadMedia(onlyPhotos: Boolean = false) {
        allMedia.clear()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Video.VideoColumns.DURATION)
        val selection = if (onlyPhotos) {
            "${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}"
        } else {
            "${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE} OR ${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"
        }
        
        contentResolver.query(uri, projection, selection, null, "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val pathCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
            val typeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.VideoColumns.DURATION)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val path = cursor.getString(pathCol)
                val type = cursor.getInt(typeCol)
                val duration = if (type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) cursor.getLong(durCol) else 0L
                val isVideo = type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                val contentUri = Uri.withAppendedPath(if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
                allMedia.add(MediaItem(contentUri, path, isVideo, duration))
            }
        }

        binding.rvMediaGrid.layoutManager = GridLayoutManager(this, 3)
        binding.rvMediaGrid.adapter = MediaAdapter(allMedia) { item ->
            toggleMediaSelection(item)
        }
    }

    private fun toggleMediaSelection(item: MediaItem) {
        if (selectedMedia.contains(item)) {
            selectedMedia.remove(item)
        } else {
            selectedMedia.add(item)
        }
        updateSelectionTray()
    }

    private fun updateSelectionTray() {
        binding.trayItemsRow.removeAllViews()
        selectedMedia.forEach { item ->
            val view = LayoutInflater.from(this).inflate(R.layout.tray_item, binding.trayItemsRow, false)
            val img = view.findViewById<ImageView>(R.id.trayImage)
            val remove = view.findViewById<TextView>(R.id.btnRemoveTray)
            img.setImageURI(item.uri)
            remove.setOnClickListener {
                selectedMedia.remove(item)
                updateSelectionTray()
                binding.rvMediaGrid.adapter?.notifyDataSetChanged()
            }
            binding.trayItemsRow.addView(view)
        }
        binding.btnPickerNext.text = if (selectedMedia.isEmpty()) "Next" else "Next (${selectedMedia.size})"
    }

    private fun openEditor() {
        binding.mediaPickerContainer.visibility = View.GONE
        binding.editorContainer.visibility = View.VISIBLE
        val first = selectedMedia.first()
        if (first.isVideo) {
            binding.editorVideoView.visibility = View.VISIBLE
            binding.editorImageView.visibility = View.GONE
            binding.editorVideoView.setVideoURI(first.uri)
            binding.editorVideoView.start()
        } else {
            binding.editorVideoView.visibility = View.GONE
            binding.editorImageView.visibility = View.VISIBLE
            binding.editorImageView.setImageURI(first.uri)
        }
        
        // Build Timeline
        binding.videoTrack.removeAllViews()
        selectedMedia.forEach { item ->
            val thumb = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(120, 120)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageURI(item.uri)
                setPadding(2, 0, 2, 0)
            }
            binding.videoTrack.addView(thumb)
        }
    }

    private fun setupEditor() {
        binding.btnEditorClose.setOnClickListener {
            binding.editorContainer.visibility = View.GONE
            binding.mainAppContainer.visibility = View.VISIBLE
            selectedMedia.clear()
            updateSelectionTray()
        }

        binding.btnPlayPauseEditor.setOnClickListener {
            if (binding.editorVideoView.isPlaying) {
                binding.editorVideoView.pause()
                binding.btnPlayPauseEditor.text = "▶"
            } else {
                binding.editorVideoView.start()
                binding.btnPlayPauseEditor.text = "⏸"
            }
        }

        binding.btnEditorExport.setOnClickListener {
            showResolutionSheet()
        }
    }

    private fun showResolutionSheet() {
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.export_sheet, null)
        view.findViewById<Button>(R.id.btnSaveDevice).setOnClickListener {
            sheet.dismiss()
            showExportProgress()
        }
        view.findViewById<Button>(R.id.btnSaveTikTok).setOnClickListener {
            sheet.dismiss()
            showExportProgress()
        }
        sheet.setContentView(view)
        sheet.show()
    }

    private fun showExportProgress() {
        binding.editorContainer.visibility = View.GONE
        binding.exportProgressContainer.visibility = View.VISIBLE
        
        var progress = 0
        val handler = Handler(Looper.getMainLooper())
        handler.post(object : Runnable {
            override fun run() {
                if (progress <= 100) {
                    binding.exportProgressBar.progress = progress
                    binding.tvExportPercent.text = "$progress%"
                    progress += 2
                    handler.postDelayed(this, 50)
                } else {
                    Toast.makeText(this@MainActivity, "Export Complete!", Toast.LENGTH_LONG).show()
                    binding.exportProgressContainer.visibility = View.GONE
                    binding.mainAppContainer.visibility = View.VISIBLE
                }
            }
        })
    }

    private fun setupTemplates() {
        val templates = TemplateStore.publicTemplates
        binding.rvTemplates.layoutManager = GridLayoutManager(this, 2)
        binding.rvTemplates.adapter = TemplateAdapter(templates) { tpl ->
            showTemplatePreview(tpl)
        }
    }

    private fun showTemplatePreview(tpl: CreatorTemplate) {
        binding.tplPreviewOverlay.visibility = View.VISIBLE
        binding.btnUseTemplate.setOnClickListener {
            binding.tplPreviewOverlay.visibility = View.GONE
            showMediaPicker()
        }
        binding.btnCloseTplPreview.setOnClickListener {
            binding.tplPreviewOverlay.visibility = View.GONE
        }
    }

    data class MediaItem(val uri: Uri, val path: String, val isVideo: Boolean, val duration: Long)

    inner class MediaAdapter(val items: List<MediaItem>, val onClick: (MediaItem) -> Unit) : RecyclerView.Adapter<MediaAdapter.ViewHolder>() {
        inner class ViewHolder(v: View) : RecyclerView.ViewHolder(v) {
            val img = v.findViewById<ImageView>(R.id.mediaThumb)
            val badge = v.findViewById<TextView>(R.id.mediaBadge)
            val check = v.findViewById<CheckBox>(R.id.mediaCheck)
        }
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.media_grid_item, parent, false)
            return ViewHolder(v)
        }
        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.img.setImageURI(item.uri)
            holder.badge.visibility = if (item.isVideo) View.VISIBLE else View.GONE
            holder.badge.text = formatDuration(item.duration)
            holder.check.isChecked = selectedMedia.contains(item)
            holder.itemView.setOnClickListener { 
                onClick(item)
                notifyItemChanged(position)
            }
        }
        override fun getItemCount() = items.size
    }

    inner class TemplateAdapter(val items: List<CreatorTemplate>, val onClick: (CreatorTemplate) -> Unit) : RecyclerView.Adapter<TemplateAdapter.ViewHolder>() {
        inner class ViewHolder(v: View) : RecyclerView.ViewHolder(v) {
            val title = v.findViewById<TextView>(R.id.tplTitle)
            val creator = v.findViewById<TextView>(R.id.tplCreator)
            val usage = v.findViewById<TextView>(R.id.tplUsage)
        }
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.template_item, parent, false)
            return ViewHolder(v)
        }
        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.title.text = item.title
            holder.creator.text = item.creator
            holder.usage.text = "${(100..999).random()}K used"
            holder.itemView.setOnClickListener { onClick(item) }
        }
        override fun getItemCount() = items.size
    }

    private fun formatDuration(ms: Long): String {
        val s = ms / 1000
        val m = s / 60
        val ss = s % 60
        return String.format("%02d:%02d", m, ss)
    }
}
