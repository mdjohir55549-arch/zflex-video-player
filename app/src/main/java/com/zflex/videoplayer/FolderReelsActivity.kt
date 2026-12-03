package com.zflex.videoplayer

import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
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

        val incomingUri: Uri? = intent?.data
        val videosInFolder = loadFolderVideos(incomingUri)

        val startIdx = findStartIndex(videosInFolder, incomingUri)
        val pagerAdapter = ReelsPagerAdapter(videosInFolder)
        adapter = pagerAdapter
        binding.vpReels.adapter = pagerAdapter

        if (videosInFolder.isNotEmpty()) {
            binding.vpReels.setCurrentItem(startIdx, false)
            binding.vpReels.post { pagerAdapter.setActivePage(startIdx) }
        }

        binding.vpReels.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                pagerAdapter.setActivePage(position)
            }
        })
    }

    private fun loadFolderVideos(sourceUri: Uri?): List<PlayableVideo> {
        val allVideos = queryAllMediaStoreVideos()
        if (sourceUri == null) {
            return allVideos.map { PlayableVideo(it.title, it.uri) }
        }

        val matched = allVideos.find { it.uri == sourceUri }
        if (matched != null) {
            val targetFolder = matched.folderKey
            val sameFolder = allVideos.filter { it.folderKey == targetFolder }
            if (sameFolder.isNotEmpty()) {
                return sameFolder
                    .sortedWith { a, b -> ReelsVaultManager.naturalCompare(a.title, b.title) }
                    .map { PlayableVideo(it.title, it.uri) }
            }
        }

        val fallbackTitle = sourceUri.lastPathSegment?.substringAfterLast('/') ?: "Video"
        return listOf(PlayableVideo(fallbackTitle, sourceUri))
    }

    private data class MediaVideoEntry(
        val title: String,
        val uri: Uri,
        val folderKey: String
    )

    private fun queryAllMediaStoreVideos(): List<MediaVideoEntry> {
        val result = mutableListOf<MediaVideoEntry>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.RELATIVE_PATH
        )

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

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: "Video_$id"
                val bucket = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) else null
                val folderKey = relPath ?: bucket ?: "default"
                val contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                result.add(MediaVideoEntry(name, contentUri, folderKey))
            }
        }
        return result
    }

    private fun findStartIndex(videos: List<PlayableVideo>, sourceUri: Uri?): Int {
        if (videos.isEmpty() || sourceUri == null) return 0
        val exactIdx = videos.indexOfFirst { it.uri == sourceUri }
        if (exactIdx >= 0) return exactIdx

        val lastSeg = sourceUri.lastPathSegment?.substringAfterLast('/')
        if (!lastSeg.isNullOrBlank()) {
            val nameIdx = videos.indexOfFirst {
                it.title.equals(lastSeg, ignoreCase = true) || File(it.title).name.equals(lastSeg, ignoreCase = true)
            }
            if (nameIdx >= 0) return nameIdx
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
