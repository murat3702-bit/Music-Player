package com.mb.music.app.audio

import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import java.util.Locale

/** Parçadan okunan ReplayGain bilgisi. Değerler dB (RG2 referansı: -18 LUFS), tepe değeri doğrusal. */
data class ReplayGainInfo(
    val trackDb: Float? = null,
    val albumDb: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null
) {
    /** Karışık çalmada parça kazancı esas alınır; yoksa albüm kazancına düşülür. */
    val gainDb: Float? get() = trackDb ?: albumDb
    val peak: Float? get() = trackPeak ?: albumPeak
    val isEmpty: Boolean get() = trackDb == null && albumDb == null
}

/**
 * ReplayGain (ID3 TXXX, Vorbis/FLAC/Opus yorumları, MP4 serbest etiketleri) ve Opus R128 etiketlerini
 * ExoPlayer'ın çıkardığı metadata'dan okur; ayrıca dosya açmaz.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object ReplayGain {
    private val NUMBER = Regex("[-+]?\\d*[.,]?\\d+")

    private fun num(v: String?): Float? =
        v?.let { NUMBER.find(it)?.value?.replace(',', '.')?.toFloatOrNull() }

    fun parse(metadata: Metadata?): ReplayGainInfo? {
        if (metadata == null) return null
        var trackDb: Float? = null
        var albumDb: Float? = null
        var trackPeak: Float? = null
        var albumPeak: Float? = null

        fun put(rawKey: String?, value: String?) {
            val key = rawKey?.trim()?.uppercase(Locale.ROOT) ?: return
            when (key) {
                "REPLAYGAIN_TRACK_GAIN" -> trackDb = num(value) ?: trackDb
                "REPLAYGAIN_ALBUM_GAIN" -> albumDb = num(value) ?: albumDb
                "REPLAYGAIN_TRACK_PEAK" -> trackPeak = num(value) ?: trackPeak
                "REPLAYGAIN_ALBUM_PEAK" -> albumPeak = num(value) ?: albumPeak
                // Opus R128: Q7.8 sabit nokta, -23 LUFS referansı -> -18 LUFS referansına çevir (+5 dB)
                "R128_TRACK_GAIN" -> num(value)?.let { trackDb = it / 256f + 5f }
                "R128_ALBUM_GAIN" -> num(value)?.let { albumDb = it / 256f + 5f }
            }
        }

        for (i in 0 until metadata.length()) {
            when (val e = metadata.get(i)) {
                is VorbisComment -> put(e.key, e.value)
                is TextInformationFrame -> if (e.id == "TXXX") put(e.description, e.values.firstOrNull())
                is InternalFrame -> put(e.description, e.text)
                else -> Unit
            }
        }
        val info = ReplayGainInfo(trackDb, albumDb, trackPeak, albumPeak)
        return if (info.isEmpty) null else info
    }

    /** İki bilgiyi birleştirir; yeni olan doluysa eskisinin üzerine yazar. */
    fun merge(old: ReplayGainInfo?, add: ReplayGainInfo?): ReplayGainInfo? {
        if (add == null) return old
        if (old == null) return add
        return ReplayGainInfo(
            trackDb = add.trackDb ?: old.trackDb,
            albumDb = add.albumDb ?: old.albumDb,
            trackPeak = add.trackPeak ?: old.trackPeak,
            albumPeak = add.albumPeak ?: old.albumPeak
        )
    }
}
