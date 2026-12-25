@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package kanlu

import kotlinx.cinterop.*
import platform.AVFAudio.*
import platform.Foundation.*
import kotlin.math.abs
import kotlin.math.pow

/** 播放內建的語音與提示音。播報時請其他 App 降低音量，結束後恢復；不更動手機音量。只在主執行緒使用 */
class Voice : Speech {
    private companion object {
        const val STALE_MS = 6_000L
        /** 排隊超過這個時間，公尺數已不準，只報種類 */
        const val DISTANCE_STALE_MS = 1_500L
        val RATES = floatArrayOf(0.9f, 1f, 1.2f)
        val LEVELS = floatArrayOf(.35f, .7f, 1f, 1f)
        /** 在原音之上再加強多少（dB） */
        val BOOST = floatArrayOf(0f, 0f, 9f, 14f)
        /** 機車風噪較大，大與最大再提高 */
        const val MOTO_BOOST = 3f
        /** 倒數提示音維持溫和 */
        const val BEEP_BOOST = 3f
    }

    private class Item(val cue: Cue, val at: Long)

    private val session = AVAudioSession.sharedInstance()
    private val engine = AVAudioEngine()
    private val node = AVAudioPlayerNode()
    private val tempo = AVAudioUnitTimePitch()
    private var format: AVAudioFormat? = null
    private val queue = ArrayDeque<Item>()
    private val clips = ArrayDeque<String>()
    private var active = false
    private var playing = false
    /** 停止或換下一段後，舊的播完通知作廢 */
    private var ticket = 0

    init {
        engine.attachNode(node)
        engine.attachNode(tempo)
    }

    override fun play(cue: Cue, test: Boolean) {
        val wanted = when (if (test) 0 else Options.voice) {
            0 -> cue.clips
            1 -> cue.clips.filter { it.startsWith("sfx_") }.ifEmpty { if ("passed" in cue.clips) listOf("sfx_pass") else emptyList() }
            else -> return
        }.filter { file(it) != null }
        if (wanted.isEmpty() || cue.quiet && (playing || queue.isNotEmpty())) return
        // 試聽時立刻換成新的，不等上一句唸完
        if (test) stop()
        if (cue.urgent) queue.clear()
        queue += Item(cue.copy(clips = wanted), uptime())
        if (!playing) next()
    }

    override fun stop() {
        queue.clear()
        clips.clear()
        ticket++
        playing = false
        node.stop()
        rest()
    }

    private fun file(clip: String) = Sounds.file(clip, Options.speaker, Options::tone)

    private fun next() {
        playing = false
        while (true) {
            while (clips.isEmpty()) {
                val item = queue.removeFirstOrNull() ?: return rest()
                val waited = uptime() - item.at
                if (waited > STALE_MS) continue
                clips.addAll(if (waited > DISTANCE_STALE_MS) item.cue.clips.filter { !it.startsWith("dist_") } else item.cue.clips)
            }
            // 通話中拿不到音訊，這時不插話
            if (!wake()) {
                clips.clear()
                queue.clear()
                return
            }
            if (start(clips.removeFirst())) return
        }
    }

    private fun start(clip: String): Boolean {
        val path = Files.bundled(file(clip) ?: return false)
        val source = AVAudioFile(forReading = NSURL.fileURLWithPath(path), error = null)
        val buffer = AVAudioPCMBuffer(source.processingFormat, source.length.toUInt()) 
        if (!source.readIntoBuffer(buffer, null) || buffer.frameLength == 0u) return false
        amplify(buffer, clip)
        if (format != source.processingFormat) {
            engine.stop()
            engine.connect(node, tempo, source.processingFormat)
            engine.connect(tempo, engine.mainMixerNode, source.processingFormat)
            format = source.processingFormat
        }
        tempo.rate = if (clip.startsWith("sfx_")) 1f else RATES[Options.rate.coerceIn(0, 2)]
        if (!engine.running) {
            engine.prepare()
            if (!engine.startAndReturnError(null)) return false
        }
        playing = true
        val mine = ++ticket
        node.scheduleBuffer(buffer, null, 0u, AVAudioPlayerNodeCompletionDataPlayedBack) { _ -> onMain { if (mine == ticket) next() } }
        node.play()
        return true
    }

    /** 只放大播報本身的聲音；超過上限的部分平滑壓低，不會破音 */
    private fun amplify(buffer: AVAudioPCMBuffer, clip: String) {
        val level = Options.volume.coerceIn(0, 3)
        var db = BOOST[level]
        if (db > 0 && Options.moto) db += MOTO_BOOST
        if (clip.startsWith("sfx_beep")) db = minOf(db, BEEP_BOOST)
        val gain = LEVELS[level] * 10f.pow(db / 20)
        val channels = buffer.floatChannelData ?: return
        for (c in 0 until buffer.format.channelCount.toInt()) {
            val samples = channels[c] ?: continue
            for (i in 0 until buffer.frameLength.toInt()) {
                val v = samples[i] * gain
                val a = abs(v)
                // 0.7 以下照原樣，以上漸漸貼近 1
                samples[i] = if (a <= .7f) v else (if (v < 0) -1f else 1f) * (.7f + .3f * (1 - 1 / (1 + (a - .7f) / .3f)))
            }
        }
    }

    private fun wake(): Boolean {
        if (active) return true
        val options = AVAudioSessionCategoryOptionMixWithOthers or if (Options.music == 0) AVAudioSessionCategoryOptionDuckOthers else 0u
        session.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeVoicePrompt, if (Options.music == 1) 0u else options, null)
        active = session.setActive(true, null)
        return active
    }

    private fun rest() {
        if (!active) return
        active = false
        engine.stop()
        session.setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
    }
}
