package com.mb.music.app.audio

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.util.Log
import com.mb.music.app.data.PrefKeys
import com.mb.music.app.data.dataStore
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow

data class EqState(
    val enabled: Boolean = false,
    val preset: String = "Flat",
    val levels: List<Int> = emptyList(),   // milibel
    val freqsHz: List<Int> = emptyList(),
    val minLevel: Int = -1500,
    val maxLevel: Int = 1500,
    val bass: Int = 0,                      // 0..1000
    val virt: Int = 0,                      // 0..1000
    val bassSupported: Boolean = false,
    val virtSupported: Boolean = false,
    val loudness: Boolean = false,          // "Ses yüksekliğini eşitle"
    val balance: Float = 0f,                // -1 sol .. 0 orta .. +1 sağ
    val volume: Float = 1f                  // uygulama sesi 0..1
)

/**
 * ExoPlayer'ın audioSessionId'sine bağlanan yerleşik Equalizer / BassBoost / Virtualizer / LoudnessEnhancer yöneticisi.
 * Tüm değişiklikler ana iş parçacığında yapılır ve DataStore'a kaydedilir.
 */
class EqualizerManager(private val ctx: Context, private val scope: CoroutineScope) {

    companion object {
        /** ReplayGain referansı (-18 LUFS) üzerine eklenen ön yükseltme; etiketsiz parçalara da uygulanır. */
        const val PREAMP_DB = 3f
        const val MIN_GAIN_DB = -15f
        const val MAX_GAIN_DB = 12f

        val PRESETS = listOf("Flat", "Pop", "Rock", "Jazz", "Klasik", "Bas", "Özel")

        // 60 Hz, 230 Hz, 910 Hz, 3.6 kHz, 14 kHz noktaları için dB değerleri
        private val CURVES: Map<String, IntArray> = mapOf(
            "Flat" to intArrayOf(0, 0, 0, 0, 0),
            "Pop" to intArrayOf(-1, 3, 4, 2, -1),
            "Rock" to intArrayOf(5, 3, -1, 3, 5),
            "Jazz" to intArrayOf(3, 0, -2, 2, 4),
            "Klasik" to intArrayOf(3, 1, 0, 2, 3),
            "Bas" to intArrayOf(7, 5, 1, 0, 0)
        )
        private val REF_HZ = floatArrayOf(60f, 230f, 910f, 3600f, 14000f)

        private fun curveAt(freq: Float, pts: IntArray): Float {
            if (freq <= REF_HZ[0]) return pts[0].toFloat()
            if (freq >= REF_HZ[REF_HZ.size - 1]) return pts[pts.size - 1].toFloat()
            for (i in 0 until REF_HZ.size - 1) {
                if (freq <= REF_HZ[i + 1]) {
                    val t = (ln(freq) - ln(REF_HZ[i])) / (ln(REF_HZ[i + 1]) - ln(REF_HZ[i]))
                    return pts[i] + (pts[i + 1] - pts[i]) * t
                }
            }
            return 0f
        }
    }

    private val _state = MutableStateFlow(EqState())
    val state: StateFlow<EqState> = _state.asStateFlow()

    private var eq: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var sessionId: Int = 0
    private var rgDb: Float? = null
    private var rgPeak: Float? = null
    private var volumeSink: ((Float) -> Unit)? = null
    private var savedLevels: List<Int> = emptyList()
    private val loaded = CompletableDeferred<Unit>()

    init {
        scope.launch {
            val p = ctx.dataStore.data.first()
            savedLevels = p[PrefKeys.EQ_LEVELS]?.split(",")?.mapNotNull { it.toIntOrNull() } ?: emptyList()
            _state.update {
                it.copy(
                    enabled = p[PrefKeys.EQ_ENABLED] ?: false,
                    preset = p[PrefKeys.EQ_PRESET] ?: "Flat",
                    bass = p[PrefKeys.EQ_BASS] ?: 0,
                    virt = p[PrefKeys.EQ_VIRT] ?: 0,
                    loudness = p[PrefKeys.LOUDNESS_EQ] ?: false,
                    balance = p[PrefKeys.BALANCE] ?: 0f,
                    volume = p[PrefKeys.APP_VOLUME] ?: 1f
                )
            }
            applyLoudness() // kayıtlı ses düzeyi, ses oturumu beklenmeden uygulanır
            loaded.complete(Unit)
        }
    }

    /** Player.Listener.onAudioSessionIdChanged / ilk oluşturma sırasında çağrılır. */
    fun attach(sessionId: Int) {
        scope.launch {
            loaded.await()
            doAttach(sessionId)
        }
    }

    private fun doAttach(sessionId: Int) {
        releaseEffects()
        this.sessionId = sessionId
        if (sessionId == 0) return
        eq = try { Equalizer(0, sessionId) } catch (e: Throwable) { Log.w("EQ", "Equalizer yok", e); null }
        bassBoost = try { BassBoost(0, sessionId) } catch (e: Throwable) { null }
        virtualizer = try { Virtualizer(0, sessionId) } catch (e: Throwable) { null }

        val e = eq
        var freqs: List<Int> = emptyList()
        var levels: List<Int> = emptyList()
        var min = -1500
        var max = 1500
        if (e != null) {
            val n = e.numberOfBands.toInt()
            val range = e.bandLevelRange
            min = range[0].toInt()
            max = range[1].toInt()
            freqs = (0 until n).map { e.getCenterFreq(it.toShort()) / 1000 }
            val preset = _state.value.preset
            levels = if (savedLevels.size == n) savedLevels
            else levelsForPreset(if (preset == "Özel") "Flat" else preset, freqs, min, max)
        }
        _state.update {
            it.copy(
                freqsHz = freqs,
                levels = levels,
                minLevel = min,
                maxLevel = max,
                bassSupported = bassBoost?.strengthSupported == true,
                virtSupported = virtualizer?.strengthSupported == true
            )
        }
        applyAll()
    }

    private fun levelsForPreset(name: String, freqs: List<Int>, min: Int, max: Int): List<Int> {
        val pts = CURVES[name] ?: CURVES.getValue("Flat")
        return freqs.map { (curveAt(it.toFloat(), pts) * 100f).toInt().coerceIn(min, max) }
    }

    private fun applyAll() {
        val s = _state.value
        eq?.let { e ->
            runCatching {
                e.setEnabled(s.enabled)
                s.levels.forEachIndexed { i, l -> e.setBandLevel(i.toShort(), l.toShort()) }
            }
        }
        bassBoost?.let { b ->
            runCatching {
                if (b.strengthSupported) b.setStrength(s.bass.toShort())
                b.setEnabled(s.enabled && s.bass > 0)
            }
        }
        virtualizer?.let { v ->
            runCatching {
                if (v.strengthSupported) v.setStrength(s.virt.toShort())
                v.setEnabled(s.enabled && s.virt > 0)
            }
        }
        applyLoudness()
    }

    /** Servis, ExoPlayer'ın çıkış sesini (0..1) buradan ayarlatır. Null verilirse bağlantı kesilir. */
    fun bindVolume(sink: ((Float) -> Unit)?) {
        volumeSink = sink
        if (sink != null) applyLoudness()
    }

    /** Yayın durumu gibi dış etkenler değişince çıkış sesini yeniden uygulatır. */
    fun refreshVolume() = applyLoudness()

    /** Çalan parçanın ReplayGain bilgisi (etiket yoksa null). Parça değiştikçe servis çağırır. */
    fun setReplayGain(info: ReplayGainInfo?) {
        rgDb = info?.gainDb
        rgPeak = info?.peak
        applyLoudness()
    }

    /**
     * Ses yüksekliğini eşitleme (parça başına). Hedef kazanç = ReplayGain (yoksa 0 dB) + ön yükseltme.
     * Tepe değeri biliniyorsa kırpılmayı önleyecek şekilde sınırlanır.
     *  - Kazanç pozitifse: LoudnessEnhancer ile yükseltilir (oynatıcı sesi 1.0).
     *  - Kazanç negatifse: oynatıcı sesi düşürülür, LoudnessEnhancer serbest bırakılır.
     * Kapalıyken efekt devre dışı bırakılıp kaynağı temizlenir ve ses 1.0'a döner.
     * Ekolayzır ayarlarından bağımsızdır.
     */
    private fun applyLoudness() {
        if (!_state.value.loudness) {
            releaseLoudness()
            output(1f)
            return
        }
        var db = (rgDb ?: 0f) + PREAMP_DB
        val peak = rgPeak
        if (db > 0f && peak != null && peak > 0f) {
            db = minOf(db, (-20.0 * log10(peak.toDouble())).toFloat())
        }
        db = db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)

        if (db >= 0.05f) {
            output(1f)
            if (sessionId == 0) return
            if (loudnessEnhancer == null) {
                loudnessEnhancer = try {
                    LoudnessEnhancer(sessionId)
                } catch (e: Throwable) {
                    Log.w("EQ", "LoudnessEnhancer yok", e)
                    null
                }
            }
            loudnessEnhancer?.let { le ->
                runCatching {
                    le.setTargetGain((db * 100f).toInt())
                    le.setEnabled(true)
                }
            }
        } else {
            releaseLoudness()
            output(10.0.pow((db / 20f).toDouble()).toFloat().coerceIn(0f, 1f))
        }
    }

    /** Eşitleme kazancı kullanıcının ses düzeyiyle çarpılarak oynatıcıya verilir. */
    private fun output(gain: Float) {
        volumeSink?.invoke(gain * _state.value.volume)
    }

    fun setVolume(v: Float) {
        _state.update { it.copy(volume = v.coerceIn(0f, 1f)) }
        applyLoudness()
        persist()
    }

    /** Dengeyi BalanceProcessor doğrudan [state] üzerinden okur. */
    fun setBalance(v: Float) {
        val rounded = kotlin.math.round(v.coerceIn(-1f, 1f) * 100f) / 100f + 0f // "-0,00" olmasın
        _state.update { it.copy(balance = rounded) }
        persist()
    }

    private fun releaseLoudness() {
        loudnessEnhancer?.let { le ->
            runCatching { le.setEnabled(false) }
            runCatching { le.release() }
        }
        loudnessEnhancer = null
    }

    private fun persist() {
        val s = _state.value
        scope.launch {
            ctx.dataStore.edit {
                it[PrefKeys.EQ_ENABLED] = s.enabled
                it[PrefKeys.EQ_PRESET] = s.preset
                if (s.levels.isNotEmpty()) it[PrefKeys.EQ_LEVELS] = s.levels.joinToString(",")
                it[PrefKeys.EQ_BASS] = s.bass
                it[PrefKeys.EQ_VIRT] = s.virt
                it[PrefKeys.LOUDNESS_EQ] = s.loudness
                it[PrefKeys.BALANCE] = s.balance
                it[PrefKeys.APP_VOLUME] = s.volume
            }
        }
    }

    private fun commit() {
        applyAll()
        persist()
    }

    fun setEnabled(on: Boolean) {
        _state.update { it.copy(enabled = on) }
        commit()
    }

    fun setPreset(name: String) {
        val s = _state.value
        if (name == "Özel") {
            _state.update { it.copy(preset = name) }
        } else {
            val lv = levelsForPreset(name, s.freqsHz, s.minLevel, s.maxLevel)
            _state.update { it.copy(preset = name, levels = lv) }
        }
        commit()
    }

    fun setBand(index: Int, level: Int) {
        val s = _state.value
        if (index !in s.levels.indices) return
        val lv = s.levels.toMutableList()
        lv[index] = level.coerceIn(s.minLevel, s.maxLevel)
        _state.update { it.copy(levels = lv, preset = "Özel") }
        commit()
    }

    fun setLoudnessEqualizer(on: Boolean) {
        _state.update { it.copy(loudness = on) }
        commit()
    }

    fun setBass(v: Int) {
        _state.update { it.copy(bass = v.coerceIn(0, 1000)) }
        commit()
    }

    fun setVirtualizer(v: Int) {
        _state.update { it.copy(virt = v.coerceIn(0, 1000)) }
        commit()
    }

    private fun releaseEffects() {
        runCatching { eq?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        releaseLoudness()
        eq = null
        bassBoost = null
        virtualizer = null
    }

    fun release() = releaseEffects()
}
