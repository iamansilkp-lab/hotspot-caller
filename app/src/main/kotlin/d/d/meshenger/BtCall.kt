/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.annotation.SuppressLint
import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.max

/*
 * Bluetooth call mode: two phones that are paired in Android's Bluetooth settings call each other
 * over a Bluetooth (RFCOMM) data connection, with no Wi-Fi and no internet. The audio is sent as
 * 16 kHz mono G.711 mu-law (128 kbit/s), which leaves room on the link for a Bluetooth headset.
 *
 * Call setup: caller connects and sends CALL, callee rings and answers with ACCEPT (or HANGUP).
 * After ACCEPT both sides send AUDIO frames until one side sends HANGUP or the link drops.
 */
object BtCalls {
    val SERVICE_UUID: UUID = UUID.fromString("5b6e3c6a-7d1c-4c1f-9d2a-4b8c0d4f1a11")

    const val ACTION_OUTGOING = "ACTION_BT_OUTGOING"
    const val ACTION_INCOMING = "ACTION_BT_INCOMING"
    const val EXTRA_ADDRESS = "EXTRA_BT_ADDRESS"
    const val EXTRA_NAME = "EXTRA_BT_NAME"

    // the call that is ringing or running (only one at a time)
    @Volatile
    var active: BtCallSession? = null

    @Volatile
    private var serverSocket: BluetoothServerSocket? = null
    private var serverThread: Thread? = null

    @Volatile
    private var serverRunning = false

    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun adapter(context: Context): BluetoothAdapter? {
        val manager = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter
    }

    // phones and other devices that can run this app (headphones, watches, keyboards are left out)
    @SuppressLint("MissingPermission")
    fun pairedPhones(context: Context): List<BluetoothDevice> {
        val adapter = adapter(context) ?: return emptyList()
        if (!hasPermission(context) || !adapter.isEnabled) {
            return emptyList()
        }
        return try {
            adapter.bondedDevices.filter {
                val major = it.bluetoothClass?.majorDeviceClass
                major != android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO
                    && major != android.bluetooth.BluetoothClass.Device.Major.PERIPHERAL
                    && major != android.bluetooth.BluetoothClass.Device.Major.WEARABLE
                    && major != android.bluetooth.BluetoothClass.Device.Major.IMAGING
            }.sortedBy { deviceName(it).lowercase() }
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun deviceName(device: BluetoothDevice): String {
        return try {
            val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                device.alias ?: device.name
            } else {
                device.name
            }
            if (name.isNullOrEmpty()) device.address else name
        } catch (e: SecurityException) {
            device.address
        }
    }

    // Wait for calls from paired phones (runs while the app service runs).
    @SuppressLint("MissingPermission")
    @Synchronized
    fun startServer(context: Context) {
        val appContext = context.applicationContext
        val adapter = adapter(appContext)
        if (serverRunning || adapter == null || !adapter.isEnabled || !hasPermission(appContext)) {
            return
        }

        val socket = try {
            adapter.listenUsingRfcommWithServiceRecord("HotspotCaller", SERVICE_UUID)
        } catch (e: Exception) {
            Log.e(this, "startServer() $e")
            return
        }

        serverSocket = socket
        serverRunning = true
        serverThread = Thread {
            Log.d(this, "Bluetooth server started")
            while (serverRunning) {
                val client = try {
                    socket.accept()
                } catch (e: Exception) {
                    break
                }
                try {
                    handleIncoming(appContext, client)
                } catch (e: Exception) {
                    Log.e(this, "handleIncoming() $e")
                    try { client.close() } catch (_: IOException) {}
                }
            }
            serverRunning = false
            Log.d(this, "Bluetooth server stopped")
        }.also { it.start() }
    }

    @Synchronized
    fun stopServer() {
        serverRunning = false
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        serverSocket = null
    }

    @SuppressLint("MissingPermission")
    private fun handleIncoming(context: Context, socket: BluetoothSocket) {
        val device = socket.remoteDevice
        if (device.bondState != BluetoothDevice.BOND_BONDED || active != null) {
            // only paired phones may call, and only one call at a time
            socket.close()
            return
        }

        val name = deviceName(device)
        val session = BtCallSession(socket, device.address, name, true)
        session.onIncomingCall = {
            val intent = Intent(context, BtCallActivity::class.java)
            intent.action = ACTION_INCOMING
            intent.putExtra(EXTRA_ADDRESS, device.address)
            intent.putExtra(EXTRA_NAME, name)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                Log.w(this, "cannot start call screen from background: $e")
            }
            IncomingCallNotifier.showIntent(context, name, device.address.toByteArray(), intent)
        }
        active = session
        session.startIncoming()
    }

    @SuppressLint("MissingPermission")
    fun dial(context: Context, device: BluetoothDevice): BtCallSession? {
        val adapter = adapter(context) ?: return null
        val name = deviceName(device)
        val socket = try {
            device.createRfcommSocketToServiceRecord(SERVICE_UUID)
        } catch (e: Exception) {
            Log.e(this, "dial() $e")
            return null
        }
        val session = BtCallSession(socket, device.address, name, false)
        active = session
        session.startOutgoing(adapter)
        return session
    }
}

class BtCallSession(
    private val socket: BluetoothSocket,
    val address: String,
    val peerName: String,
    val incoming: Boolean
) {
    enum class State { CONNECTING, RINGING, CONNECTED, ENDED }

    interface Listener {
        fun onState(state: State, reason: String?)
    }

    companion object {
        private const val MSG_CALL = 1
        private const val MSG_ACCEPT = 2
        private const val MSG_HANGUP = 3
        private const val MSG_AUDIO = 4

        private const val SAMPLE_RATE = 16000
        private const val FRAME_SAMPLES = 320 // 20 ms
        private const val MAX_FRAME_BYTES = 2000

        // G.711 mu-law
        fun linearToMulaw(sample: Int): Byte {
            var s = sample
            val sign = if (s < 0) {
                s = -s
                0x80
            } else {
                0
            }
            if (s > 32635) {
                s = 32635
            }
            s += 0x84
            var exponent = 7
            var mask = 0x4000
            while (exponent > 0 && (s and mask) == 0) {
                exponent--
                mask = mask shr 1
            }
            val mantissa = (s shr (exponent + 3)) and 0x0F
            return (sign or (exponent shl 4) or mantissa).inv().toByte()
        }

        fun mulawToLinear(value: Byte): Short {
            val u = (value.toInt() and 0xFF).inv()
            val sign = u and 0x80
            val exponent = (u shr 4) and 0x07
            val mantissa = u and 0x0F
            val s = (((mantissa shl 3) + 0x84) shl exponent) - 0x84
            return (if (sign != 0) -s else s).toShort()
        }
    }

    @Volatile
    var state = State.CONNECTING
        private set

    @Volatile
    var endReason: String? = null
        private set

    @Volatile
    var muted = false

    // called on a background thread when the other phone starts a call
    var onIncomingCall: (() -> Unit)? = null

    private var listener: Listener? = null

    @Volatile
    private var output: DataOutputStream? = null
    private var input: DataInputStream? = null

    @Volatile
    private var record: AudioRecord? = null

    @Volatile
    private var track: AudioTrack? = null

    @Volatile
    private var audioStarted = false

    @Synchronized
    fun setListener(l: Listener?) {
        listener = l
        if (l != null) {
            l.onState(state, endReason)
        }
    }

    @Synchronized
    private fun setState(newState: State, reason: String? = null) {
        if (state == State.ENDED) {
            return
        }
        state = newState
        if (reason != null) {
            endReason = reason
        }
        listener?.onState(newState, reason)
    }

    fun startIncoming() {
        Thread {
            try {
                attach()
                readLoop()
            } catch (e: Exception) {
                Log.d(this, "incoming call ended: $e")
            } finally {
                end(null)
            }
        }.start()
    }

    @SuppressLint("MissingPermission")
    fun startOutgoing(adapter: BluetoothAdapter) {
        Thread {
            try {
                adapter.cancelDiscovery()
                socket.connect()
                attach()
                sendControl(MSG_CALL)
                setState(State.RINGING)
                readLoop()
            } catch (e: Exception) {
                Log.d(this, "outgoing call failed: $e")
                end(if (state == State.CONNECTING) "unreachable" else null)
            } finally {
                end(null)
            }
        }.start()
    }

    private fun attach() {
        output = DataOutputStream(BufferedOutputStream(socket.outputStream))
        input = DataInputStream(BufferedInputStream(socket.inputStream))
    }

    private fun readLoop() {
        val inp = input ?: return
        val buffer = ByteArray(MAX_FRAME_BYTES)
        val pcm = ShortArray(MAX_FRAME_BYTES)

        while (state != State.ENDED) {
            when (inp.readUnsignedByte()) {
                MSG_CALL -> {
                    if (incoming && state == State.CONNECTING) {
                        setState(State.RINGING)
                        onIncomingCall?.invoke()
                    }
                }
                MSG_ACCEPT -> {
                    if (!incoming && state == State.RINGING) {
                        setState(State.CONNECTED)
                    }
                }
                MSG_HANGUP -> {
                    end("ended")
                    return
                }
                MSG_AUDIO -> {
                    val length = inp.readUnsignedShort()
                    if (length > MAX_FRAME_BYTES) {
                        throw IOException("bad frame")
                    }
                    inp.readFully(buffer, 0, length)
                    val t = track
                    if (t != null && state == State.CONNECTED) {
                        for (i in 0 until length) {
                            pcm[i] = mulawToLinear(buffer[i])
                        }
                        t.write(pcm, 0, length)
                    }
                }
                else -> throw IOException("unknown message")
            }
        }
    }

    private fun sendControl(type: Int) {
        val o = output ?: return
        synchronized(o) {
            o.writeByte(type)
            o.flush()
        }
    }

    // answer the ringing call
    fun accept() {
        if (!incoming || state != State.RINGING) {
            return
        }
        Thread {
            try {
                sendControl(MSG_ACCEPT)
                setState(State.CONNECTED)
            } catch (e: IOException) {
                end("lost")
            }
        }.start()
    }

    // decline, or end a running call
    fun hangup() {
        Thread {
            try {
                sendControl(MSG_HANGUP)
            } catch (_: Exception) {
            }
            end("ended")
        }.start()
    }

    // Start microphone and speaker. Call this after the call is connected and the audio route is set.
    @SuppressLint("MissingPermission")
    @Synchronized
    fun startAudio(): Boolean {
        if (audioStarted || state != State.CONNECTED) {
            return audioStarted
        }

        try {
            val inMin = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(inMin, FRAME_SAMPLES * 2 * 4)
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                throw IllegalStateException("microphone not available")
            }

            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true
                }
                if (NoiseSuppressor.isAvailable()) {
                    NoiseSuppressor.create(rec.audioSessionId)?.enabled = true
                }
            } catch (e: Exception) {
                Log.w(this, "audio effects: $e")
            }

            val outMin = AudioTrack.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            @Suppress("DEPRECATION")
            val trk = AudioTrack(
                AudioManager.STREAM_VOICE_CALL,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(outMin, FRAME_SAMPLES * 2 * 4),
                AudioTrack.MODE_STREAM
            )

            record = rec
            track = trk
            audioStarted = true
            rec.startRecording()
            trk.play()

            Thread {
                val pcm = ShortArray(FRAME_SAMPLES)
                val encoded = ByteArray(FRAME_SAMPLES)
                while (state == State.CONNECTED) {
                    val n = try {
                        rec.read(pcm, 0, FRAME_SAMPLES)
                    } catch (e: Exception) {
                        break
                    }
                    if (n <= 0) {
                        break
                    }
                    if (muted) {
                        continue
                    }
                    for (i in 0 until n) {
                        encoded[i] = linearToMulaw(pcm[i].toInt())
                    }
                    val o = output ?: break
                    try {
                        synchronized(o) {
                            o.writeByte(MSG_AUDIO)
                            o.writeShort(n)
                            o.write(encoded, 0, n)
                            o.flush()
                        }
                    } catch (e: IOException) {
                        end("lost")
                        break
                    }
                }
            }.start()
            return true
        } catch (e: Exception) {
            Log.e(this, "startAudio() $e")
            end("audio")
            return false
        }
    }

    @Synchronized
    fun end(reason: String?) {
        if (state == State.ENDED) {
            return
        }
        val r = reason ?: if (state == State.CONNECTED) "ended" else "failed"
        setState(State.ENDED, r)

        try { record?.stop() } catch (_: Exception) {}
        try { record?.release() } catch (_: Exception) {}
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        record = null
        track = null

        try { socket.close() } catch (_: IOException) {}

        if (BtCalls.active === this) {
            BtCalls.active = null
        }
    }
}
