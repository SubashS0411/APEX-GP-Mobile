package com.example.game.effects

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Procedural real-time PCM audio engine (AudioTrack streaming) generating RPM-tracked
 * open-wheel harmonics, tyre screech, boost whoosh, collision thud, and countdown beeps.
 */
class Audio {
    private data class OneShot(val timer: Float, val gain: Float, val freq: Float = 0f, val upshift: Boolean = false)

    @Volatile var muted = false
    @Volatile var active = false
    @Volatile private var paused = false
    @Volatile private var rpmNorm = 0f
    @Volatile private var throttle = 0f
    @Volatile private var speedNorm = 0f
    @Volatile private var drift = 0f
    @Volatile private var boosting = false
    @Volatile private var running = false

    private val pendingImpact = AtomicReference<OneShot?>(null)
    private val pendingBeep = AtomicReference<OneShot?>(null)
    private val pendingBackfire = AtomicReference<OneShot?>(null)
    private val pauseLock = ReentrantLock()
    private val pauseCondition = pauseLock.newCondition()

    private var thread: Thread? = null
    private var track: AudioTrack? = null

    fun start() {
        if (running) return
        running = true
        paused = false
        val sr = 22050
        val minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(2048)
        val at = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Throwable) { running = false; return }
        track = at
        try { at.play() } catch (_: Throwable) { at.release(); track = null; running = false; return }

        thread = Thread({
            val buf = ShortArray(512)
            var p1 = 0.0; var p2 = 0.0; var pw = 0.0; var pb = 0.0
            var lfsr = 0xACE1; var prevN = 0f
            var impactTimer = 0f; var impactGain = 0f
            var beepTimer = 0f; var beepFreq = 440f
            var backfireTimer = 0f; var backfireGain = 0f; var backfireUpshift = false
            val dt = 1f / sr; val twoPi = 2.0 * PI

            while (running) {
                if (paused) {
                    impactTimer = 0f; beepTimer = 0f; backfireTimer = 0f
                    pendingImpact.set(null); pendingBeep.set(null); pendingBackfire.set(null)
                                pauseLock.withLock {
                        while (running && paused) {
                            try { pauseCondition.await(250, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { break }
                        }
                    }
                    continue
                }

                pendingBeep.getAndSet(null)?.let {
                    beepFreq = it.freq; beepTimer = it.timer
                }
                pendingImpact.getAndSet(null)?.let {
                    impactGain = it.gain; impactTimer = it.timer
                }
                pendingBackfire.getAndSet(null)?.let {
                    backfireGain = it.gain; backfireTimer = it.timer; backfireUpshift = it.upshift
                }

                if (muted || !active) {
                    // Clear stale collision/backfire bursts so resuming doesn't replay old hits
                    impactTimer = 0f; backfireTimer = 0f
                    if (muted) beepTimer = 0f
                    for (i in buf.indices) {
                        var s = 0f
                        if (!muted && beepTimer > 0f) {
                            pb += twoPi * beepFreq * dt
                            s = (sin(pb) * 0.22 * (beepTimer * 6f).coerceAtMost(1f)).toFloat()
                            beepTimer -= dt
                        }
                        buf[i] = (s * 30000f).toInt().coerceIn(-32767, 32767).toShort()
                    }
                    try { at.write(buf, 0, buf.size) } catch (_: Throwable) { break }
                    continue
                }

                val baseF = 115.0 + rpmNorm * 430.0 + (if (boosting) 55.0 else 0.0)
                val whineF = 720.0 + speedNorm * 1150.0 + (if (boosting) 680.0 else 0.0)
                val vol = 0.09f + throttle * 0.14f + rpmNorm * 0.08f
                for (i in buf.indices) {
                    p1 += twoPi * baseF * dt; p2 += twoPi * baseF * 1.997 * dt; pw += twoPi * whineF * dt
                    if (p1 > twoPi) p1 -= twoPi; if (p2 > twoPi) p2 -= twoPi; if (pw > twoPi) pw -= twoPi
                    var s = ((sin(p1) + sin(p2) * 0.62 + sin(p1 * 3.0) * 0.26) * 0.52 * vol).toFloat()
                    s /= (1f + abs(s) * 0.8f)
                    if (boosting || speedNorm > 0.35f) s += (sin(pw) * (if (boosting) 0.06f else (speedNorm - 0.35f) * 0.025f)).toFloat()

                    val bit = ((lfsr ushr 0) xor (lfsr ushr 2) xor (lfsr ushr 3) xor (lfsr ushr 5)) and 1
                    lfsr = (lfsr ushr 1) or (bit shl 15)
                    val rn = ((lfsr and 0xFFFF) / 32768f) - 1f
                    val hp = rn - prevN * 0.65f; prevN = rn
                    if (drift > 0.05f) s += hp * drift * 0.09f
                    if (boosting) s += rn * 0.05f
                    if (impactTimer > 0f) {
                        s += (sin(impactTimer * 280.0) * 0.45 + rn * 0.35).toFloat() * (impactTimer / 0.22f).coerceIn(0f, 1f) * impactGain
                        impactTimer -= dt
                    }
                    if (backfireTimer > 0f) {
                        val env = if (backfireUpshift) {
                            (backfireTimer / 0.065f).coerceIn(0f, 1f)
                        } else {
                            (backfireTimer / 0.135f).coerceIn(0f, 1f)
                        }
                        val thump = if (backfireUpshift) sin(backfireTimer * 620.0) * 0.35 else sin(backfireTimer * 360.0) * 0.52
                        s += (thump + hp * 0.58).toFloat() * env * env * backfireGain
                        backfireTimer -= dt
                    }
                    if (beepTimer > 0f) {
                        pb += twoPi * beepFreq * dt
                        s += (sin(pb) * 0.22 * (beepTimer * 6f).coerceAtMost(1f)).toFloat()
                        beepTimer -= dt
                    }
                    buf[i] = (s * 29000f).toInt().coerceIn(-32767, 32767).toShort()
                }
                try { at.write(buf, 0, buf.size) } catch (_: Throwable) { break }
            }
        }, "ApexGpAudio").apply { isDaemon = true; start() }
    }

    fun pause() {
        paused = true
        try { track?.pause(); track?.flush() } catch (_: Throwable) {}
    }

    fun resume() {
        if (!running) return
        paused = false
        try { track?.play() } catch (_: Throwable) {}
        pauseLock.withLock { pauseCondition.signalAll() }
    }

    fun update(rpmFraction: Float, throttle: Float, speedNorm: Float, drift: Float, boosting: Boolean) {
        this.rpmNorm = rpmFraction; this.throttle = throttle; this.speedNorm = speedNorm
        this.drift = drift; this.boosting = boosting
    }

    fun playImpact(intensity: Float) {
        pendingImpact.set(OneShot(timer = 0.22f, gain = intensity.coerceIn(0.15f, 1f)))
    }

    fun playBackfire(intensity: Float, isUpshift: Boolean) {
        val gain = (if (isUpshift) 0.18f else 0.32f) * intensity.coerceIn(0.4f, 1.3f)
        val timer = if (isUpshift) 0.065f else 0.135f
        pendingBackfire.set(OneShot(timer = timer, gain = gain, upshift = isUpshift))
    }

    fun playLightBeep() { pendingBeep.set(OneShot(timer = 0.15f, gain = 0.22f, freq = 440f)) }
    fun playGoBeep() { pendingBeep.set(OneShot(timer = 0.32f, gain = 0.22f, freq = 880f)) }

    fun release() {
        running = false
        paused = false
        val at = track
        try { at?.pause(); at?.flush(); at?.stop() } catch (_: Throwable) {}
        pauseLock.withLock { pauseCondition.signalAll() }
        val t = thread
        t?.interrupt()
        try { t?.join(500) } catch (_: InterruptedException) {}
        if (t == null || !t.isAlive) {
            try { at?.release() } catch (_: Throwable) {}
        }
        thread = null; track = null
    }
}
