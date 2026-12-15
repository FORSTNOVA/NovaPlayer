package com.novaplayer.app.model

/**
 * 用户自定义的播放列表。
 */
data class Playlist(
    val id: String,
    val name: String,
    val entries: List<MediaEntry> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
)
