/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.security.MessageDigest

/*
 * Finds known contacts on the local network by their public key.
 *
 * A contact's address in the QR code is fixed, but on a phone hotspot (or any DHCP network)
 * the other phone's IP address changes every time it joins. Instead of relying on that old
 * address, every phone announces a short ID of its public key over UDP on the networks it is
 * on. When we hear an ID that belongs to one of our contacts, we remember the sender's current
 * address and use it for the next call.
 *
 * Announcements go to: the subnet broadcast address, the default gateway, and the first
 * address of the subnet. The last two make the "client phone finds the hotspot phone" direction
 * work even where broadcasts are filtered. Everyone who hears an announcement answers with their
 * own, so both sides learn each other's address.
 *
 * This only helps finding the IP address. Calls are still authenticated by the existing public
 * key handshake, so a forged announcement can at worst make us try the wrong address.
 */
class Discovery(
    private val context: Context,
    private val onFound: (contact: Contact, changed: Boolean) -> Unit
) {
    @Volatile
    private var running = false

    @Volatile
    private var socket: DatagramSocket? = null

    private var multicastLock: WifiManager.MulticastLock? = null

    fun start() {
        if (running) {
            return
        }
        running = true

        try {
            // Without this, Android may drop broadcast/multicast packets to save power.
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("meshenger-discovery")?.also {
                it.setReferenceCounted(false)
                it.acquire()
            }
        } catch (e: Exception) {
            Log.d(this, "start() multicast lock failed: $e")
        }

        Thread({ listenLoop() }, "discovery-listen").also { it.isDaemon = true }.start()
        Thread({ announceLoop() }, "discovery-announce").also { it.isDaemon = true }.start()
    }

    fun stop() {
        running = false
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        try {
            multicastLock?.release()
        } catch (_: Exception) {
        }
        multicastLock = null
    }

    private fun listenLoop() {
        while (running) {
            var s: DatagramSocket? = null
            try {
                s = DatagramSocket(null)
                s.reuseAddress = true
                s.broadcast = true
                s.bind(InetSocketAddress(DISCOVERY_PORT))
                socket = s

                val buffer = ByteArray(64)
                while (running) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    s.receive(packet)
                    handle(packet)
                }
            } catch (e: Exception) {
                if (running) {
                    Log.d(this, "listenLoop() $e")
                }
            } finally {
                socket = null
                try {
                    s?.close()
                } catch (_: Exception) {
                }
            }

            if (running) {
                sleepQuietly(3000)
            }
        }
    }

    private fun announceLoop() {
        while (running) {
            try {
                val s = socket
                if (s != null && Database.isDatabaseLoaded()) {
                    val message = message(TYPE_ANNOUNCE, ownId())
                    for (target in targets()) {
                        send(s, message, target)
                    }
                }
            } catch (e: Exception) {
                Log.d(this, "announceLoop() $e")
            }
            sleepQuietly(ANNOUNCE_INTERVAL_MS)
        }
    }

    private fun handle(packet: DatagramPacket) {
        if (packet.length != MESSAGE_SIZE || !Database.isDatabaseLoaded()) {
            return
        }

        val data = packet.data
        if (data[0] != 'M'.code.toByte() || data[1] != 'D'.code.toByte() || data[2] != VERSION) {
            return
        }

        val type = data[3]
        val id = data.copyOfRange(4, MESSAGE_SIZE)
        val source = packet.address as? Inet4Address ?: return

        if (id.contentEquals(ownId())) {
            // our own broadcast
            return
        }

        val contacts = try {
            Database.getContacts().contactList.toList()
        } catch (e: Exception) {
            return
        }

        val contact = contacts.firstOrNull { keyId(it.publicKey).contentEquals(id) } ?: return
        if (contact.blocked) {
            return
        }

        val changed = contact.lastWorkingAddress?.address != source
        contact.lastWorkingAddress = InetSocketAddress(source, MainService.SERVER_PORT)
        if (changed) {
            Log.d(this, "handle() found ${contact.name} at $source")
        }

        if (type == TYPE_ANNOUNCE) {
            // let them learn our address as well
            socket?.let { send(it, message(TYPE_REPLY, ownId()), source) }
        }

        onFound(contact, changed)
    }

    private fun send(s: DatagramSocket, data: ByteArray, target: InetAddress) {
        try {
            s.send(DatagramPacket(data, data.size, target, DISCOVERY_PORT))
        } catch (e: Exception) {
            // network may have just gone away, try again next round
        }
    }

    private fun targets(): Set<InetAddress> {
        val out = LinkedHashSet<InetAddress>()

        try {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback) {
                    continue
                }

                for (ia in nif.interfaceAddresses) {
                    val address = ia.address as? Inet4Address ?: continue

                    // only private networks: hotspot, home Wi-Fi, Wi-Fi Direct. Never announce to mobile data.
                    if (!address.isSiteLocalAddress && !address.isLinkLocalAddress) {
                        continue
                    }

                    ia.broadcast?.let { out.add(it) }

                    // the phone that runs the hotspot is almost always the first address of the subnet
                    val prefix = ia.networkPrefixLength.toInt()
                    if (prefix in 8..30) {
                        val ip = ByteBuffer.wrap(address.address).int
                        val mask = -1 shl (32 - prefix)
                        val first = (ip and mask) + 1
                        if (first != ip) {
                            out.add(InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(first).array()))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(this, "targets() interfaces: $e")
        }

        try {
            @Suppress("DEPRECATION")
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            for (network in cm.allNetworks) {
                val properties = cm.getLinkProperties(network) ?: continue
                for (route in properties.routes) {
                    val gateway = route.gateway
                    if (route.isDefaultRoute && gateway is Inet4Address && gateway.isSiteLocalAddress) {
                        out.add(gateway)
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(this, "targets() gateways: $e")
        }

        return out
    }

    private fun ownId(): ByteArray = keyId(Database.getSettings().publicKey)

    private fun message(type: Byte, id: ByteArray): ByteArray {
        val out = ByteArray(MESSAGE_SIZE)
        out[0] = 'M'.code.toByte()
        out[1] = 'D'.code.toByte()
        out[2] = VERSION
        out[3] = type
        System.arraycopy(id, 0, out, 4, ID_SIZE)
        return out
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }

    companion object {
        const val DISCOVERY_PORT = MainService.SERVER_PORT + 2
        private const val ANNOUNCE_INTERVAL_MS = 3000L
        private const val ID_SIZE = 8
        private const val MESSAGE_SIZE = 4 + ID_SIZE
        private const val VERSION: Byte = 1
        private const val TYPE_ANNOUNCE: Byte = 0
        private const val TYPE_REPLY: Byte = 1

        // short, non-secret fingerprint of a public key
        private fun keyId(publicKey: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(publicKey).copyOf(ID_SIZE)
    }
}
