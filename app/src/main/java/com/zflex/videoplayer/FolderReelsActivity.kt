package com.zflex.videoplayer

import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.appcompat.app.AppCompatActivity
import androidx.viewpager2.widget.ViewPager2
import com.zflex.videoplayer.databinding.ActivityReelsPlayerBinding
import java.io.File

class FolderReelsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReelsPlayerBinding
    private var adapter: ReelsPagerAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReelsPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val incomingUri: Uri? = extractVideoUri(intent)
        val videosInFolder = loadFolderVideos(incomingUri)

        val startIdx = findStartIndex(videosInFolder, incomingUri)
        val pagerAdapter = ReelsPagerAdapter(videosInFolder)
        adapter = pagerAdapter

        binding.vpReels.orientation = ViewPager2.ORIENTATION_VERTICAL
        binding.vpReels.isUserInputEnabled = true
        binding.vpReels.adapter = pagerAdapter

        if (videosInFolder.isNotEmpty()) {
            val safeIdx = startIdx.coerceIn(0, videosInFolder.lastIndex)
            binding.vpReels.setCurrentItem(safeIdx, false)
            binding.vpReels.post { pagerAdapter.setActivePage(safeIdx) }
        }

        binding.vpReels.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                pagerAdapter.setActivePage(position)
            }
        })
    }

    private fun extractVideoUri(intent: Intent?): Uri? {
        if (intent == null) return null
        intent.data?.let { return it }
        if (intent.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            val clipUri = intent.clipData?.getItemAt(0)?.uri
            if (clipUri != null) return clipUri
            @Suppress("DEPRECATION")
            return intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        return null
    }

    private fun loadFolderVideos(sourceUri: Uri?): List<PlayableVideo> {
        val allVideos = queryAllMediaStoreVideos()
        if (allVideos.isEmpty()) {
            return if (sourceUri != null) {
                val title = resolveDisplayName(sourceUri) ?: "Video"
                listOf(PlayableVideo(title, sourceUri))
            } else {
                emptyList()
            }
        }

        if (sourceUri == null) {
            return allVideos
                .sortedWith { a, b -> ReelsVaultManager.naturalCompare(a.title, b.title) }
                .map { PlayableVideo(it.title, it.uri) }
        }

        val sourceName = resolveDisplayName(sourceUri)
        val sourcePathHint = sourceUri.path.orEmpty()

        // ১. সরাসরি URI বা ফাইল পাথ দিয়ে ম্যাচ খোঁজা
        val directMatch = allVideos.find {
            it.uri == sourceUri ||
                (it.fullPath != null && sourcePathHint.isNotBlank() && sourcePathHint.endsWith(it.fullPath))
        }

        // ২. URI না মিললে ফাইলের নাম ও পাথের অংশ দিয়ে ম্যাচ খোঁজা
        val matched = directMatch ?: allVideos.find { entry ->
            !sourceName.isNullOrBlank() &&
                entry.title.equals(sourceName, ignoreCase = true) &&
                (sourcePathHint.isBlank() || (entry.folderKey.isNotBlank() && sourcePathHint.contains(entry.folderKey.trim('/'), ignoreCase = true)))
        } ?: allVideos.find { entry ->
            !sourceName.isNullOrBlank() && entry.title.equals(sourceName, ignoreCase = true)
        }

        if (matched != null) {
            val sameFolder = allVideos.filter { it.folderKey == matched.folderKey }
            if (sameFolder.isNotEmpty()) {
                return sameFolder
                    .sortedWith { a, b -> ReelsVaultManager.naturalCompare(a.title, b.title) }
                    .map { PlayableVideo(it.title, it.uri) }
            }
        }

        // ৩. কোনোভাবেই ফোল্ডার না মিললে অন্তত সব ভিডিও সোয়াইপ করার জন্য দিয়ে দেওয়া
        val fallbackList = allVideos
            .sortedWith { a, b -> ReelsVaultManager.naturalCompare(a.title, b.title) }
            .map { PlayableVideo(it.title, it.uri) }
            .toMutableList()

        if (!sourceName.isNullOrBlank() && fallbackList.none { it.uri == sourceUri || it.title.equals(sourceName, ignoreCase = true) }) {
            fallbackList.add(0, PlayableVideo(sourceName, sourceUri))
        }
        return fallbackList
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.lastPathSegment?.substringAfterLast('/')
        }
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            } ?: uri.lastPathSegment?.substringAfterLast('/')
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/')
        }
    }

    private data class MediaVideoEntry(
        val title: String,
        val uri: Uri,
        val folderKey: String,
        val fullPath: String?
    )

    private fun queryAllMediaStoreVideos(): List<MediaVideoEntry> {
        val result = mutableListOf<MediaVideoEntry>()
        val projection = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                add(MediaStore.Video.Media.RELATIVE_PATH)
            }
            @Suppress("DEPRECATION")
            add(MediaStore.Video.Media.DATA)
        }.toTypedArray()

        contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val relPathCol = cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
            @Suppress("DEPRECATION")
            val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: "Video_$id"
                val bucket = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) else null
                val fullPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                val parentDirFromPath = fullPath?.substringBeforeLast('/', missingDelimiterValue = "")

                val folderKey = when {
                    !relPath.isNullOrBlank() -> relPath
                    !parentDirFromPath.isNullOrBlank() -> parentDirFromPath
                    !bucket.isNullOrBlank() -> bucket
                    else -> "default"
                }

                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    id
                )
                result.add(MediaVideoEntry(name, contentUri, folderKey, fullPath))
            }
        }
        return result
    }

    private fun findStartIndex(videos: List<PlayableVideo>, sourceUri: Uri?): Int {
        if (videos.isEmpty() || sourceUri == null) return 0
        val exactIdx = videos.indexOfFirst { it.uri == sourceUri }
        if (exactIdx >= 0) return exactIdx

        val resolvedName = resolveDisplayName(sourceUri)
        if (!resolvedName.isNullOrBlank()) {
            val nameIdx = videos.indexOfFirst {
                it.title.equals(resolvedName, ignoreCase = true) ||
                    File(it.title).name.equals(resolvedName, ignoreCase = true)
            }
            if (nameIdx >= 0) return nameIdx
        }

        val lastSeg = sourceUri.lastPathSegment?.substringAfterLast('/')
        if (!lastSeg.isNullOrBlank()) {
            val segIdx = videos.indexOfFirst {
                it.title.equals(lastSeg, ignoreCase = true) ||
                    File(it.title).name.equals(lastSeg, ignoreCase = true)
            }
            if (segIdx >= 0) return segIdx
        }
        return 0
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    override fun onPause() {
        super.onPause()
        adapter?.pauseAll()
    }

    override fun onDestroy() {
        super.onDestroy()
        adapter?.releaseAll()
    }
}
