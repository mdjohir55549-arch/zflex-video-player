package com.zflex.videoplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.zflex.videoplayer.databinding.ActivityMainBinding
import com.zflex.videoplayer.databinding.ItemReelGalleryBinding
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var vaultManager: ReelsVaultManager
    private var selectedVideoUri: Uri? = null
    private var selectedMusicUri: Uri? = null
    private var currentTransformer: Transformer? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshUI() }

    private val pickVideoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedVideoUri = uri
            binding.btnSaveReel.isEnabled = true
            updateSelectionStatus()
        }
    }

    private val pickMusicLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedMusicUri = uri
            updateSelectionStatus()
        }
    }

    private val pickFolderForReelsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }

            val intent = Intent(this, FolderReelsActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = treeUri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        }
    }

    private val pickSingleVideoToPlayLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val intent = Intent(this, FolderReelsActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                setDataAndType(uri, "video/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        vaultManager = ReelsVaultManager(this)
        binding.rvReelsGallery.layoutManager = LinearLayoutManager(this)

        requestMediaPermissionsIfNeeded()
        setupListeners()
        refreshUI()
    }

    override fun onResume() {
        super.onResume()
        refreshUI()
    }

    private fun requestMediaPermissionsIfNeeded() {
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun setupListeners() {
        binding.btnOpenImportSheet.setOnClickListener {
            binding.importPanel.visibility =
                if (binding.importPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        binding.btnCancelImport.setOnClickListener {
            binding.importPanel.visibility = View.GONE
        }

        binding.btnSelectFolder.setOnClickListener {
            pickFolderForReelsLauncher.launch(null)
        }

        binding.btnSelectVideoFile.setOnClickListener {
            pickSingleVideoToPlayLauncher.launch("video/*")
        }

        binding.tabGallery.setOnClickListener {
            binding.tabGallery.setTextColor(Color.WHITE)
            binding.tabReels.setTextColor(Color.parseColor("#9E9EA6"))
            refreshUI()
        }

        binding.tabReels.setOnClickListener {
            binding.tabReels.setTextColor(Color.WHITE)
            binding.tabGallery.setTextColor(Color.parseColor("#9E9EA6"))
            val reels = vaultManager.getReelsSortedByName()
            if (reels.isEmpty()) {
                Toast.makeText(this, "ভল্টে এখনো কোনো রিলস নেই।", Toast.LENGTH_SHORT).show()
            } else {
                startActivity(Intent(this, ReelsVaultActivity::class.java).putExtra("START_INDEX", 0))
            }
        }

        binding.btnPickVideo.setOnClickListener {
            val status = vaultManager.getStorageStatus()
            if (!status.canUploadMore) {
                Toast.makeText(
                    this,
                    "ফোনের স্টোরেজ কম থাকায় নতুন রিলস আপলোড সাময়িক বন্ধ আছে।",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            pickVideoLauncher.launch("video/*")
        }

        binding.btnPickMusic.setOnClickListener {
            pickMusicLauncher.launch("audio/*")
        }

        binding.btnSaveReel.setOnClickListener {
            val videoUri = selectedVideoUri ?: return@setOnClickListener
            val customTitle = binding.etReelTitleInput.text?.toString()?.trim().orEmpty()
            if (customTitle.isNotEmpty()) {
                processAndSaveReel(customTitle, videoUri, selectedMusicUri, binding.cbMuteOriginal.isChecked)
            } else {
                promptTitleAndProcessReel(videoUri, selectedMusicUri, binding.cbMuteOriginal.isChecked)
            }
        }

        binding.btnPlayAllVault.setOnClickListener {
            val reels = vaultManager.getReelsSortedByName()
            if (reels.isEmpty()) {
                Toast.makeText(this, "এখনো কোনো রিলস আপলোড করা হয়নি।", Toast.LENGTH_SHORT).show()
            } else {
                startActivity(Intent(this, ReelsVaultActivity::class.java).putExtra("START_INDEX", 0))
            }
        }
    }

    private fun updateSelectionStatus() {
        val vName = selectedVideoUri?.lastPathSegment?.substringAfterLast('/') ?: "নেই"
        val mName = selectedMusicUri?.lastPathSegment?.substringAfterLast('/') ?: "নেই"
        binding.tvSelectedMediaStatus.text = "ভিডিও: $vName | ব্যাকগ্রাউন্ড মিউজিক: $mName"
    }

    private fun promptTitleAndProcessReel(videoUri: Uri, musicUri: Uri?, muteOriginal: Boolean) {
        val input = EditText(this).apply {
            hint = "রিলসের নাম লিখুন (যেমন: 01, 02...)"
        }
        AlertDialog.Builder(this)
            .setTitle("রিলস সেভ করুন")
            .setView(input)
            .setPositiveButton("সেভ") { _, _ ->
                val title = input.text?.toString()?.trim().orEmpty().ifEmpty {
                    "Reel_${System.currentTimeMillis()}"
                }
                processAndSaveReel(title, videoUri, musicUri, muteOriginal)
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun processAndSaveReel(title: String, videoUri: Uri, musicUri: Uri?, muteOriginal: Boolean) {
        val status = vaultManager.getStorageStatus()
        if (!status.canUploadMore) {
            Toast.makeText(this, "স্টোরেজ লিমিট শেষ! আপলোড করা যাবে না।", Toast.LENGTH_LONG).show()
            return
        }

        val outFile = vaultManager.createNewReelFile(title)
        binding.btnSaveReel.isEnabled = false
        binding.tvSelectedMediaStatus.text = "প্রসেসিং চলছে, অনুগ্রহ করে অপেক্ষা করুন..."

        if (musicUri == null && !muteOriginal) {
            Thread {
                val ok = copyUriToFile(videoUri, outFile)
                runOnUiThread {
                    binding.btnSaveReel.isEnabled = true
                    if (ok) {
                        vaultManager.registerReel(title, outFile)
                        resetSelectionAfterSave("রিলস সফলভাবে সেভ হয়েছে: $title")
                    } else {
                        outFile.delete()
                        Toast.makeText(this, "ভিডিও কপি করতে সমস্যা হয়েছে।", Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
            return
        }

        val videoItem = EditedMediaItem.Builder(MediaItem.fromUri(videoUri))
            .setRemoveAudio(muteOriginal)
            .build()

        val sequences = mutableListOf<EditedMediaItemSequence>()
        sequences.add(EditedMediaItemSequence(listOf(videoItem)))

        if (musicUri != null) {
            val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(musicUri))
                .setRemoveVideo(true)
                .build()
            sequences.add(EditedMediaItemSequence(listOf(audioItem)))
        }

        val composition = Composition.Builder(sequences).build()

        val transformer = Transformer.Builder(this)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    runOnUiThread {
                        binding.btnSaveReel.isEnabled = true
                        vaultManager.registerReel(title, outFile)
                        resetSelectionAfterSave("ব্যাকগ্রাউন্ড অডিওসহ রিলস সেভ হয়েছে: $title")
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    runOnUiThread {
                        binding.btnSaveReel.isEnabled = true
                        outFile.delete()
                        Toast.makeText(
                            this@MainActivity,
                            "অডিও মার্জ করতে সমস্যা হয়েছে: ${exportException.errorCodeName}",
                            Toast.LENGTH_LONG
                        ).show()
                        updateSelectionStatus()
                    }
                }
            })
            .build()

        currentTransformer = transformer
        transformer.start(composition, outFile.absolutePath)
    }

    private fun resetSelectionAfterSave(message: String) {
        selectedVideoUri = null
        selectedMusicUri = null
        binding.etReelTitleInput.setText("")
        binding.etReelCaptionInput.setText("")
        binding.cbMuteOriginal.isChecked = false
        binding.btnSaveReel.isEnabled = false
        binding.importPanel.visibility = View.GONE
        binding.tvSelectedMediaStatus.text = "কোনো নতুন ভিডিও সিলেক্ট করা হয়নি"
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        refreshUI()
    }

    private fun copyUriToFile(uri: Uri, dest: File): Boolean {
        return try {
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            } ?: return false
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun refreshUI() {
        val status = vaultManager.getStorageStatus()
        binding.tvStorageInfo.text =
            "রিলস: ${status.uploadedCount}টি | ব্যবহৃত: ${formatMb(status.totalUploadedBytes)} | খালি: ${formatMb(status.freeBytes)}"

        if (status.warningMessage != null) {
            binding.tvStorageWarning.text = status.warningMessage
            binding.tvStorageWarning.visibility = View.VISIBLE
        } else {
            binding.tvStorageWarning.visibility = View.GONE
        }

        val reels = vaultManager.getReelsSortedByName()
        binding.tvEmptyVaultHint.visibility = if (reels.isEmpty()) View.VISIBLE else View.GONE

        binding.rvReelsGallery.adapter = ReelsGalleryAdapter(
            items = reels,
            onPlay = { index ->
                startActivity(Intent(this, ReelsVaultActivity::class.java).putExtra("START_INDEX", index))
            },
            onRename = { reel ->
                val edit = EditText(this).apply { setText(reel.title) }
                AlertDialog.Builder(this)
                    .setTitle("নতুন নাম দিন")
                    .setView(edit)
                    .setPositiveButton("আপডেট") { _, _ ->
                        if (vaultManager.renameReel(reel.id, edit.text?.toString().orEmpty())) {
                            refreshUI()
                        }
                    }
                    .setNegativeButton("বাতিল", null)
                    .show()
            },
            onDelete = { reel ->
                AlertDialog.Builder(this)
                    .setTitle("রিলস ডিলিট করবেন?")
                    .setMessage("'${reel.title}' স্থায়ীভাবে মুছে যাবে।")
                    .setPositiveButton("ডিলিট") { _, _ ->
                        if (vaultManager.deleteReel(reel.id)) {
                            refreshUI()
                        }
                    }
                    .setNegativeButton("বাতিল", null)
                    .show()
            }
        )
    }

    private fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        currentTransformer?.cancel()
    }

    private class ReelsGalleryAdapter(
        private val items: List<ReelItem>,
        private val onPlay: (Int) -> Unit,
        private val onRename: (ReelItem) -> Unit,
        private val onDelete: (ReelItem) -> Unit
    ) : RecyclerView.Adapter<ReelsGalleryAdapter.GalleryVH>() {

        inner class GalleryVH(val binding: ItemReelGalleryBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GalleryVH {
            val binding = ItemReelGalleryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return GalleryVH(binding)
        }

        override fun onBindViewHolder(holder: GalleryVH, position: Int) {
            val reel = items[position]
            val sizeMb = String.format(Locale.US, "%.1f MB", reel.sizeBytes / (1024.0 * 1024.0))
            holder.binding.tvReelTitle.text = reel.title
            holder.binding.tvReelMeta.text = "সাইজ: $sizeMb • ফাইল ম্যানেজার ডিলিট করলেও সুরক্ষিত"

            holder.binding.reelItemInfo.setOnClickListener { onPlay(position) }
            holder.binding.btnRenameReel.setOnClickListener { onRename(reel) }
            holder.binding.btnDeleteReel.setOnClickListener { onDelete(reel) }
        }

        override fun getItemCount(): Int = items.size
    }
}
