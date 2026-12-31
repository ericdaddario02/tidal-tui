@file:OptIn(UnstableApi::class)

package dev.tidal

import android.content.*
import android.media.*
import android.net.Uri
import android.os.*
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.*
import com.google.common.util.concurrent.MoreExecutors
import uniffi.tidal_android.*
import java.io.File
import java.util.concurrent.Executors

object Native {
    init { System.loadLibrary("tidal_android") }
    external fun init(context: Context)
}

class PlaybackService : MediaSessionService() {
    private val io = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
    private val main = Handler(Looper.getMainLooper())
    private lateinit var player: RustPlayer
    private lateinit var session: MediaSession
    private lateinit var wake: PowerManager.WakeLock
    private lateinit var wifi: android.net.wifi.WifiManager.WifiLock
    private val audio by lazy { getSystemService(AudioManager::class.java) }

    private var resumeOnGain = false

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                // Temporary interruption: remember whether we were playing.
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    if (player.engine?.snapshot()?.playing == true) resumeOnGain = true
                    player.pause()
                }
                // Another app took over for good: stay paused.
                AudioManager.AUDIOFOCUS_LOSS -> {
                    resumeOnGain = false
                    player.pause()
                }
                AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain) {
                    resumeOnGain = false
                    player.play()
                }
            }
        }
        .build()

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            resumeOnGain = false // Don't resume out loud after unplugging.
            player.pause()
        }
    }

    private fun focused(): Boolean {
        resumeOnGain = false
        return audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    override fun onCreate() {
        super.onCreate()
        // The bundled OpenSSL can't find Android's certificates by itself.
        val pem = File(filesDir, "ca.pem")
        pem.writeText(File("/system/etc/security/cacerts").listFiles()!!.joinToString("\n") { it.readText() })
        android.system.Os.setenv("SSL_CERT_FILE", pem.path, true)
        Native.init(applicationContext)

        player = RustPlayer(io, ::focused)
        session = MediaSession.Builder(this, player).build()
        addSession(session)
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))

        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tidal:play")
        wifi = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
            .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tidal:wifi")
        wake.setReferenceCounted(false)
        wifi.setReferenceCounted(false)
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    wake.acquire()
                    wifi.acquire()
                } else {
                    wake.release()
                    wifi.release()
                }
            }
        })

        io.execute {
            runCatching {
                Engine(filesDir.path, object : uniffi.tidal_android.Listener {
                    override fun loginUrl(url: String) {
                        main.post {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                    override fun changed() { main.post { player.refresh() } }
                })
            }.onSuccess { player.engine = it }
             .onFailure { android.util.Log.e("tidal", "startup failed", it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra("track")?.let { id ->
            if (focused()) player.withEngine { playTrack(id) }.addListener({ player.refresh() }, main::post)
        }
        intent?.getStringExtra("shuffleAll")?.let { _ ->
            if (focused()) player.withEngine { shuffleAll() }.addListener({ player.refresh() }, main::post)
        }
        if (intent?.getBooleanExtra("playPause", false) == true) {
            if (player.engine?.snapshot()?.playing == true) {
                resumeOnGain = false
                player.pause()
            } else if (focused()) {
                player.play()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(info: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        unregisterReceiver(noisy)
        audio.abandonAudioFocusRequest(focus)
        player.withEngine { pause() }
        session.release()
        wake.release()
        wifi.release()
        io.shutdown()
        super.onDestroy()
    }
}
