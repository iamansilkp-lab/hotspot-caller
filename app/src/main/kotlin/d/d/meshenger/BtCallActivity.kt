/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import d.d.meshenger.call.RTCAudioManager
import java.util.Locale

/*
 * Call screen for Bluetooth calls (same look as the Wi-Fi call screen).
 */
class BtCallActivity : BaseActivity(), BtCallSession.Listener {
    override val requiresLock: Boolean
        get() = false

    private var session: BtCallSession? = null
    private var audioManager: RTCAudioManager? = null
    private var audioRouted = false

    private lateinit var status: TextView
    private lateinit var declineLabel: TextView
    private lateinit var acceptButton: View
    private lateinit var declineButton: View
    private lateinit var muteButton: View
    private lateinit var speakerButton: View
    private lateinit var secondaryRow: View

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())
    private var connectedAt = 0L
    private var finishing = false
    private var speakerOn = false

    private val timer = object : Runnable {
        override fun run() {
            val seconds = (SystemClock.elapsedRealtime() - connectedAt) / 1000
            status.text = if (seconds >= 3600) {
                String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60)
            } else {
                String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
            }
            handler.postDelayed(this, 1000)
        }
    }

    private var micPermissionCallback: (() -> Unit)? = null
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            micPermissionCallback?.invoke()
        } else {
            Toast.makeText(this, R.string.missing_microphone_permission, Toast.LENGTH_LONG).show()
            session?.hangup()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_bt_call)
        IncomingCallNotifier.cancel(this)

        status = findViewById(R.id.btStatus)
        declineLabel = findViewById(R.id.btDeclineLabel)
        acceptButton = findViewById(R.id.btAccept)
        declineButton = findViewById(R.id.btDecline)
        muteButton = findViewById(R.id.btMute)
        speakerButton = findViewById(R.id.btSpeaker)
        secondaryRow = findViewById(R.id.btSecondaryRow)

        val address = intent.getStringExtra(BtCalls.EXTRA_ADDRESS) ?: ""
        val name = intent.getStringExtra(BtCalls.EXTRA_NAME) ?: address
        findViewById<TextView>(R.id.btName).text = name
        findViewById<ImageView>(R.id.btAvatar).setImageBitmap(
            ContactAvatar.bitmap(this, address.toByteArray(), name, (140 * resources.displayMetrics.density).toInt())
        )

        acceptButton.visibility = View.GONE
        secondaryRow.visibility = View.INVISIBLE

        declineButton.setOnClickListener {
            stopRinging()
            session?.hangup()
        }

        acceptButton.setOnClickListener {
            stopRinging()
            ensureMicrophone { session?.accept() }
        }

        muteButton.setOnClickListener {
            val s = session ?: return@setOnClickListener
            s.muted = !s.muted
            muteButton.isSelected = s.muted
            (muteButton as android.widget.ImageButton).setImageResource(
                if (s.muted) R.drawable.ic_mic_off else R.drawable.ic_mic_on
            )
        }

        speakerButton.setOnClickListener {
            speakerOn = !speakerOn
            speakerButton.isSelected = speakerOn
            audioManager?.setSpeakerphoneMode(
                if (speakerOn) RTCAudioManager.SpeakerphoneMode.ON else RTCAudioManager.SpeakerphoneMode.AUTO
            )
        }

        when (intent.action) {
            BtCalls.ACTION_INCOMING -> {
                val s = BtCalls.active
                if (s == null) {
                    finish()
                    return
                }
                session = s
                declineLabel.setText(R.string.label_decline)
                s.setListener(this)
            }
            BtCalls.ACTION_OUTGOING -> {
                ensureMicrophone { startOutgoing(address) }
            }
            else -> finish()
        }
    }

    private fun ensureMicrophone(then: () -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            then()
        } else {
            micPermissionCallback = then
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startOutgoing(address: String) {
        val adapter = BtCalls.adapter(this)
        if (adapter == null || !adapter.isEnabled || !BtCalls.hasPermission(this)) {
            status.setText(R.string.bt_call_failed_off)
            finishLater()
            return
        }
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (e: Exception) {
            null
        }
        val s = if (device != null) BtCalls.dial(this, device) else null
        if (s == null) {
            status.setText(R.string.bt_call_failed)
            finishLater()
            return
        }
        session = s
        status.setText(R.string.call_connecting)
        s.setListener(this)
    }

    override fun onState(state: BtCallSession.State, reason: String?) {
        runOnUiThread {
            if (isDestroyed) {
                return@runOnUiThread
            }
            when (state) {
                BtCallSession.State.CONNECTING -> status.setText(R.string.call_connecting)
                BtCallSession.State.RINGING -> {
                    if (session?.incoming == true) {
                        status.setText(R.string.call_incoming)
                        acceptButton.visibility = View.VISIBLE
                        startRinging()
                    } else {
                        status.setText(R.string.call_ringing)
                    }
                }
                BtCallSession.State.CONNECTED -> {
                    stopRinging()
                    acceptButton.visibility = View.GONE
                    declineLabel.setText(R.string.label_end)
                    secondaryRow.visibility = View.VISIBLE
                    startAudio()
                    if (connectedAt == 0L) {
                        connectedAt = SystemClock.elapsedRealtime()
                        handler.post(timer)
                    }
                }
                BtCallSession.State.ENDED -> {
                    stopRinging()
                    handler.removeCallbacks(timer)
                    status.setText(
                        when (reason) {
                            "unreachable" -> R.string.bt_call_unreachable
                            "lost" -> R.string.bt_call_lost
                            "audio" -> R.string.bt_call_failed
                            "failed" -> R.string.bt_call_failed
                            else -> R.string.call_ended
                        }
                    )
                    finishLater()
                }
            }
        }
    }

    private fun startAudio() {
        if (audioRouted) {
            return
        }
        audioRouted = true
        // route the sound (Bluetooth headset, earpiece, speaker) first, then start recording
        val manager = RTCAudioManager(applicationContext)
        audioManager = manager
        manager.start()
        manager.setSpeakerphoneMode(RTCAudioManager.SpeakerphoneMode.AUTO)
        Thread { session?.startAudio() }.start()
    }

    private fun finishLater() {
        if (finishing) {
            return
        }
        finishing = true
        handler.postDelayed({ finish() }, 1800)
    }

    private fun startRinging() {
        try {
            val audio = getSystemService(AUDIO_SERVICE) as AudioManager
            if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT) {
                return
            }
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(VIBRATOR_SERVICE) as Vibrator
            }
            vibrator = vib
            val pattern = longArrayOf(1500, 800, 800, 800)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(pattern, 1))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, 1)
            }
            if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                ringtone = RingtoneManager.getRingtone(
                    this, RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE)
                )
                ringtone?.play()
            }
        } catch (e: Exception) {
            Log.w(this, "startRinging() $e")
        }
    }

    private fun stopRinging() {
        try {
            vibrator?.cancel()
            ringtone?.stop()
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopRinging()
        session?.setListener(null)
        val s = session
        if (s != null && s.state != BtCallSession.State.ENDED) {
            s.hangup()
        }
        if (audioRouted) {
            try {
                audioManager?.stop()
            } catch (e: Exception) {
                Log.w(this, "audio stop: $e")
            }
        }
        super.onDestroy()
    }
}
