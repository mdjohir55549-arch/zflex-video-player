package com.zflex.videoplayer

data class ReelItem(
    val id: String,
    val title: String,
    val filePath: String,
    val sizeBytes: Long,
    val addedAt: Long
)
