package com.novaplayer.app.model

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.icu.util.ULocale

enum class SortField(val label: String) {
    NAME("名称"), MODIFIED("修改时间"), SIZE("文件大小"), DURATION("时长"),
    ADDED("添加顺序"), CREATED("创建时间")
}

data class SortOrder(val field: SortField, val descending: Boolean) {
    private fun <T> byName(name: (T) -> String) = Comparator<T> { a, b ->
        pinyin.compare(name(a), name(b))
    }

    private fun <T> directed(comparator: Comparator<T>) =
        if (descending) comparator.reversed() else comparator

    fun media(entries: List<MediaEntry>): List<MediaEntry> {
        val names = byName(MediaEntry::displayName)
        val order = when (field) {
            SortField.NAME -> directed(names)
            SortField.ADDED -> return if (descending) entries.asReversed() else entries
            SortField.CREATED -> error("Creation time applies to playlists only")
            SortField.MODIFIED -> numeric(MediaEntry::modifiedMs)
            SortField.SIZE -> numeric(MediaEntry::sizeBytes)
            SortField.DURATION -> numeric(MediaEntry::durationMs)
        }
        return entries.sortedWith(order.then(names).thenBy { it.uri.toString() })
    }

    // SAF 未提供的时间、大小或未解析的时长统一排在已知值之后。
    private fun numeric(value: (MediaEntry) -> Long) =
        compareBy<MediaEntry> { value(it) <= 0L }.then(directed(compareBy(value)))

    fun playlists(entries: List<Playlist>): List<Playlist> {
        val order = when (field) {
            SortField.NAME -> byName(Playlist::name)
            SortField.CREATED -> compareBy(Playlist::createdAt)
            else -> error("Unsupported playlist sort: $field")
        }
        return entries.sortedWith(directed(order))
    }

    companion object {
        private val pinyin = (Collator.getInstance(ULocale("zh_CN@collation=pinyin")) as RuleBasedCollator).apply {
            numericCollation = true
            strength = Collator.SECONDARY
            freeze()
        }
    }
}
