@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package kanlu

import kotlinx.cinterop.*
import platform.AVFAudio.*
import platform.Foundation.*
import platform.darwin.*

/** 播放內建的語音與提示音。播報時請其他 App 降低音量，結束後恢復；不更動手機音量。只在主執行緒使用 */
class Voice : Speech {
    private companion object {
        const val STALE_MS = 6_000L
        /** 排隊超過這個時間，公尺數已不準，只報種類 */
        const val DISTANCE_STALE_MS = 1_500L
        val RATES = floatArrayOf(0.9f, 1f, 1.2f)
        /** 音量由手機決定，這裡只是相對的：小聲一點、一般、大聲一點（喇叭放得乾淨的上限） */
        val LEVELS = floatArrayOf(.45f, .8f, 1f)
    }

    private class Item(val cue: Cue, val at: Long)

    private val session = AVAudioSession.sharedInstance()
    private val engine = AVAudioEngine()
    /** 語音與提示音的取樣率不同，各用一個播放器，換來換去才不必重開引擎 */
    private class Lane {
        val node = AVAudioPlayerNode()
        var format: AVAudioFormat? = null
    }

    private val talk = Lane()
    private val chime = Lane()
    private val tempo = AVAudioUnitTimePitch()
    private val queue = ArrayDeque<Item>()
    private val clips = ArrayDeque<String>()
    private var active = false
    /** 這次播報有請其他 App 讓開；倒數提示音不必 */
    private var ducking = false
    /** 正在播的這一則只是倒數提示音 */
    private var gentle = false
    private var playing = false
    /** 停止或換下一段後，舊的播完通知作廢 */
    private var ticket = 0

    init {
        engine.attachNode(talk.node)
        engine.attachNode(chime.node)
        engine.attachNode(tempo)
        val center = NSNotificationCenter.defaultCenter
        // 來電、鬧鐘：停下來，結束後等下一次播報
        center.addObserverForName(AVAudioSessionInterruptionNotification, null, NSOperationQueue.mainQueue) { n ->
            val began = (n?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedIntegerValue == AVAudioSessionInterruptionTypeBegan
            if (began) {
                Diary.note("聲音被中斷")
                stop()
            }
        }
        // 接上或拔掉耳機、車機時系統會停掉播放，換下一段
        center.addObserverForName(AVAudioEngineConfigurationChangeNotification, engine, NSOperationQueue.mainQueue) { _ -> if (playing) skip() }
    }

    /** 放棄正在播的這一段，重新接好再播下一段 */
    private fun skip() {
        ticket++
        hush()
        engine.stop()
        talk.format = null
        chime.format = null
        next()
    }

    val speaking get() = playing

    /** 檢查播放流程時設為 0，手機不會真的發出聲音 */
    var master: Float
        get() = engine.mainMixerNode.outputVolume
        set(v) { engine.mainMixerNode.outputVolume = v }

    /** 這一趟出不出聲；關掉時立刻停下 */
    var sounding = false
        set(v) {
            if (field && !v) stop()
            field = v
        }

    /** [test] 供試聽，不受靜音影響 */
    override fun play(cue: Cue, test: Boolean) {
        if (!test && !sounding) return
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
        hush()
        rest()
    }

    private fun hush() {
        talk.node.stop()
        chime.node.stop()
    }

    private fun file(clip: String) = Sounds.file(clip, Options.speaker, Options::tone)

    private fun next() {
        playing = false
        while (true) {
            while (clips.isEmpty()) {
                val item = queue.removeFirstOrNull() ?: return rest()
                val waited = uptime() - item.at
                if (waited > STALE_MS) continue
                gentle = item.cue.quiet
                if (Options.bluetoothLead == 1 && !active && !gentle) clips += "silence"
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
        val speech = !clip.startsWith("sfx_")
        tame(buffer, speech)
        val lane = if (speech) talk else chime
        if (lane.format != source.processingFormat) {
            engine.stop()
            if (speech) {
                engine.connect(lane.node, tempo, source.processingFormat)
                engine.connect(tempo, engine.mainMixerNode, source.processingFormat)
            } else engine.connect(lane.node, engine.mainMixerNode, source.processingFormat)
            lane.format = source.processingFormat
        }
        val pace = if (speech) RATES[Options.rate.coerceIn(0, 2)] else 1f
        tempo.rate = if (speech) pace else tempo.rate
        // 標準語速直接放原音，不經過變速
        tempo.bypass = tempo.rate == 1f
        if (!engine.running) {
            engine.prepare()
            if (!engine.startAndReturnError(null)) return false
        }
        playing = true
        val mine = ++ticket
        lane.node.scheduleBuffer(buffer, null, 0u, AVAudioPlayerNodeCompletionDataPlayedBack) { _ -> onMain { if (mine == ticket) next() } }
        lane.node.play()
        // 系統沒有通知播完時，過了長度還沒換下一段就自己換
        val seconds = buffer.frameLength.toDouble() / source.processingFormat.sampleRate / pace + 1.5
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (seconds * 1e9).toLong()), dispatch_get_main_queue()) {
            if (mine == ticket && playing) {
                Diary.note("播放沒有結束：$clip")
                skip()
            }
        }
        return true
    }

    /** 只調播報本身，不動手機音量 */
    private fun tame(buffer: AVAudioPCMBuffer, speech: Boolean) {
        val channels = buffer.floatChannelData ?: return
        val count = buffer.frameLength.toInt()
        for (c in 0 until buffer.format.channelCount.toInt()) {
            val samples = channels[c] ?: continue
            val x = FloatArray(count) { samples[it] }
            Loudness.tame(x, buffer.format.sampleRate, LEVELS[Options.level.coerceIn(0, 2)], speech)
            for (i in 0 until count) samples[i] = x[i]
        }
    }

    private fun wake(): Boolean {
        val duck = !gentle && Options.music != 2
        if (active && (ducking || !duck)) return true
        ducking = duck
        val mix = AVAudioSessionCategoryOptionMixWithOthers
        val lower = mix or AVAudioSessionCategoryOptionDuckOthers
        active = open(if (!duck) mix else if (Options.music == 1) 0u else lower)
        // 在背景時系統不一定准許暫停別人的音樂，改為降低音量
        if (!active && duck && Options.music == 1) active = open(lower)
        return active
    }

    private fun open(options: ULong): Boolean {
        session.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeVoicePrompt, options, null)
        return session.setActive(true, null)
    }

    private fun rest() {
        if (!active) return
        active = false
        ducking = false
        engine.stop()
        session.setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
    }
}
