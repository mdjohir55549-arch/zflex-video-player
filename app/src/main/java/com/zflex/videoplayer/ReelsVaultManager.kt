package com.zflex.videoplayer

import android.content.Context
import android.os.StatFs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class StorageStatus(
    val uploadedCount: Int,
    val totalUploadedBytes: Long,
    val freeBytes: Long,
    val estimatedRemainingReels: Long,
    val warningMessage: String?,
    val canUploadMore: Boolean
)

class ReelsVaultManager(private val context: Context) {

    private val reelsDir: File by lazy {
        File(context.filesDir, "private_reels").apply {
            if (!exists()) mkdirs()
        }
    }

    private val indexFile: File by lazy {
        File(context.filesDir, "reels_index.json")
    }

    companion object {
        // Keep at least 1.5 GB free so device & old videos stay safe
        const val MIN_SAFE_FREE_BYTES: Long = 1500L * 1024L * 1024L
        const val DEFAULT_AVG_REEL_BYTES: Long = 20L * 1024L * 1024L

        // Natural sort: Video 1, Video 2, Video 10
        fun naturalCompare(a: String, b: String): Int {
            val tokenRegex = Regex("(\\d+|\\D+)")
            val tokensA = tokenRegex.findAll(a.lowercase()).map { it.value }.toList()
            val tokensB = tokenRegex.findAll(b.lowercase()).map { it.value }.toList()
            val minLen = minOf(tokensA.size, tokensB.size)

            for (i in 0 until minLen) {
                val ta = tokensA[i]
                val tb = tokensB[i]
                val numA = ta.toLongOrNull()
                val numB = tb.toLongOrNull()
                val cmp = if (numA != null && numB != null) {
                    numA.compareTo(numB)
                } else {
                    ta.compareTo(tb)
                }
                if (cmp != 0) return cmp
            }
            return tokensA.size.compareTo(tokensB.size)
        }
    }

    fun getReelsSortedByName(): List<ReelItem> {
        val items = loadRawItems().filter { File(it.filePath).exists() }
        return items.sortedWith { a, b -> naturalCompare(a.title, b.title) }
    }

    fun createNewReelFile(baseTitle: String): File {
        val cleanName = baseTitle.trim().ifEmpty { "Reel_${System.currentTimeMillis()}" }
            .replace(Regex("[^a-zA-Z0-9 _\\-\\u0980-\\u09FF]"), "_")
        val fileName = "${UUID.randomUUID().toString().take(8)}_${cleanName}.mp4"
        return File(reelsDir, fileName)
    }

    fun registerReel(title: String, file: File): ReelItem {
        val current = loadRawItems().toMutableList()
        val item = ReelItem(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifEmpty { file.nameWithoutExtension },
            filePath = file.absolutePath,
            sizeBytes = if (file.exists()) file.length() else 0L,
            addedAt = System.currentTimeMillis()
        )
        current.add(item)
        saveRawItems(current)
        return item
    }

    fun renameReel(id: String, newTitle: String): Boolean {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return false
        val current = loadRawItems().toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return false
        current[idx] = current[idx].copy(title = trimmed)
        saveRawItems(current)
        return true
    }

    fun deleteReel(id: String): Boolean {
        val current = loadRawItems().toMutableList()
        val target = current.find { it.id == id } ?: return false
        val file = File(target.filePath)
        if (file.exists()) {
            file.delete()
        }
        current.removeAll { it.id == id }
        saveRawItems(current)
        return true
    }

    fun getStorageStatus(): StorageStatus {
        val reels = getReelsSortedByName()
        val count = reels.size
        val totalBytes = reels.sumOf { it.sizeBytes }

        val stat = StatFs(context.filesDir.absolutePath)
        val freeBytes = stat.availableBlocksLong * stat.blockSizeLong

        val avgSize = if (count > 0 && totalBytes > 0) {
            maxOf(totalBytes / count, 5L * 1024L * 1024L)
        } else {
            DEFAULT_AVG_REEL_BYTES
        }

        val usableFree = maxOf(0L, freeBytes - MIN_SAFE_FREE_BYTES)
        val remainingEstimate = usableFree / avgSize

        val warning = when {
            freeBytes <= MIN_SAFE_FREE_BYTES ->
                "সতর্কতা: ফোনের ফাঁকা জায়গা ১.৫ GB-এর নিচে নেমে এসেছে! পুরনো বা অপ্রয়োজনীয় ভিডিও হারানো বা স্টোরেজ ভরে যাওয়া এড়াতে নতুন রিলস আপলোড সাময়িক বন্ধ রাখা হয়েছে।"
            remainingEstimate < 15 ->
                "সতর্কতা: ফোনের ফাঁকা জায়গা কমে আসছে। আর মাত্র প্রায় $remainingEstimate টি রিলস নিরাপদে রাখা যাবে। স্টোরেজ খালি রাখুন।"
            else -> null
        }

        return StorageStatus(
            uploadedCount = count,
            totalUploadedBytes = totalBytes,
            freeBytes = freeBytes,
            estimatedRemainingReels = remainingEstimate,
            warningMessage = warning,
            canUploadMore = freeBytes > MIN_SAFE_FREE_BYTES
        )
    }

    private fun loadRawItems(): List<ReelItem> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val jsonStr = indexFile.readText()
            val arr = JSONArray(jsonStr)
            val result = mutableListOf<ReelItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                result.add(
                    ReelItem(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        filePath = obj.getString("filePath"),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        addedAt = obj.optLong("addedAt", 0L)
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveRawItems(items: List<ReelItem>) {
        val arr = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("filePath", item.filePath)
                put("sizeBytes", item.sizeBytes)
                put("addedAt", item.addedAt)
            }
            arr.put(obj)
        }
        indexFile.writeText(arr.toString())
    }
}
