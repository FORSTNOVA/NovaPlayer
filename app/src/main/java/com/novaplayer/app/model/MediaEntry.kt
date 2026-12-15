package com.novaplayer.app.model

import android.net.Uri
import android.os.Parcel
import android.os.Parcelable

/**
 * 一条本地媒体（视频或音频）。
 */
data class MediaEntry(
    val uri: Uri,
    val displayName: String,
    val isVideo: Boolean,
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val modifiedMs: Long = 0L,
) : Parcelable {

    constructor(parcel: Parcel) : this(
        uri = Uri.parse(parcel.readString()!!),
        displayName = parcel.readString() ?: "",
        isVideo = parcel.readByte().toInt() != 0,
        sizeBytes = parcel.readLong(),
        durationMs = parcel.readLong(),
        modifiedMs = parcel.readLong(),
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeString(uri.toString())
        parcel.writeString(displayName)
        parcel.writeByte(if (isVideo) 1 else 0)
        parcel.writeLong(sizeBytes)
        parcel.writeLong(durationMs)
        parcel.writeLong(modifiedMs)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<MediaEntry> {
        override fun createFromParcel(parcel: Parcel): MediaEntry = MediaEntry(parcel)
        override fun newArray(size: Int): Array<MediaEntry?> = arrayOfNulls(size)
    }
}
