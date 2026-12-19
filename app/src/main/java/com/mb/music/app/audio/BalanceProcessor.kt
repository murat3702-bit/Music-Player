package com.mb.music.app.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Sol/sağ denge. 16 bit PCM üzerinde kanal kazancı uygular; mono kaynak stereoya çoğaltılır.
 * [balance] -1 (yalnız sol) .. 0 (orta) .. +1 (yalnız sağ) ve her tamponda yeniden okunur.
 * 2'den fazla kanallı veya 16 bit olmayan akışlar değiştirilmeden geçer.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class BalanceProcessor(private val balance: () -> Float) : BaseAudioProcessor() {

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount in 1..2) {
            AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val mono = inputAudioFormat.channelCount == 1
        val out = replaceOutputBuffer(if (mono) size * 2 else size)
        val b = balance().coerceIn(-1f, 1f)
        val left = if (b > 0f) 1f - b else 1f
        val right = if (b < 0f) 1f + b else 1f
        while (inputBuffer.remaining() >= if (mono) 2 else 4) {
            val l = inputBuffer.short
            val r = if (mono) l else inputBuffer.short
            out.putShort((l * left).toInt().toShort())
            out.putShort((r * right).toInt().toShort())
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}
