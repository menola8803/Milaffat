package app.milaffat.tv

import org.w3c.dom.Element
import java.io.IOException
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

/** En TV eller högtalare som kan spela upp via DLNA/UPnP. */
data class DlnaDevice(
    val location: String,
    val name: String,
    val model: String,
    val controlUrl: String,
)

/** Hittar DLNA-mottagare och styr dem (SOAP över http). */
object Dlna {
    private const val AVT = "urn:schemas-upnp-org:service:AVTransport:1"
    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900

    /** Skickar M-SEARCH och samlar svar under [timeoutMs]. */
    fun discover(timeoutMs: Int = 3000, onFound: (DlnaDevice) -> Unit = {}): List<DlnaDevice> {
        val found = LinkedHashMap<String, DlnaDevice>()
        val msg = (
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: $SSDP_ADDR:$SSDP_PORT\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 2\r\n" +
                "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
            ).toByteArray()
        MulticastSocket(null as java.net.SocketAddress?).use { sock ->
            sock.reuseAddress = true
            sock.bind(java.net.InetSocketAddress(0))
            sock.timeToLive = 4
            sock.soTimeout = 400
            val group = InetAddress.getByName(SSDP_ADDR)
            val end = System.currentTimeMillis() + timeoutMs
            var sent = 0
            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < end) {
                if (sent < 3) {
                    runCatching { sock.send(DatagramPacket(msg, msg.size, group, SSDP_PORT)) }
                    sent++
                }
                try {
                    val p = DatagramPacket(buf, buf.size)
                    sock.receive(p)
                    val text = String(p.data, 0, p.length)
                    val loc = header(text, "LOCATION") ?: continue
                    if (loc in found) continue
                    val dev = runCatching { describe(loc) }.getOrNull() ?: continue
                    found[loc] = dev
                    onFound(dev)
                } catch (_: SocketTimeoutException) {
                }
            }
        }
        return found.values.toList()
    }

    private fun header(text: String, name: String): String? =
        text.lineSequence().firstOrNull { it.startsWith("$name:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }

    /** Läser enhetens beskrivning och hittar adressen för AVTransport. */
    fun describe(location: String): DlnaDevice = parseDescription(http(location, "GET", null, emptyMap()), location)

    fun parseDescription(xml: String, location: String): DlnaDevice {
        val doc = parse(xml)
        val root = doc.documentElement
        val device = root.child("device") ?: throw IOException("Ingen enhet i beskrivningen")
        val base = root.child("URLBase")?.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: location
        val services = doc.getElementsByTagNameNS("*", "service")
        var control: String? = null
        for (i in 0 until services.length) {
            val s = services.item(i) as Element
            if (s.child("serviceType")?.textContent?.trim()?.startsWith("urn:schemas-upnp-org:service:AVTransport:") == true) {
                control = s.child("controlURL")?.textContent?.trim()
                break
            }
        }
        control ?: throw IOException("Enheten kan inte spela upp")
        val name = device.child("friendlyName")?.textContent?.trim().orEmpty().ifEmpty { "TV" }
        val model = listOfNotNull(
            device.child("manufacturer")?.textContent?.trim(),
            device.child("modelName")?.textContent?.trim(),
        ).filter { it.isNotEmpty() }.joinToString(" ")
        return DlnaDevice(location, name, model, URL(URL(base), control).toString())
    }

    fun setUri(d: DlnaDevice, url: String, title: String, mime: String) {
        val kind = when {
            mime.startsWith("video") -> "object.item.videoItem"
            mime.startsWith("audio") -> "object.item.audioItem.musicTrack"
            else -> "object.item.imageItem.photo"
        }
        val didl = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="1" parentID="0" restricted="1"><dc:title>${esc(title)}</dc:title><upnp:class>$kind</upnp:class><res protocolInfo="http-get:*:$mime:${MediaServer.dlnaFeatures}">${esc(url)}</res></item></DIDL-Lite>"""
        soap(d, "SetAVTransportURI", "<CurrentURI>${esc(url)}</CurrentURI><CurrentURIMetaData>${esc(didl)}</CurrentURIMetaData>")
    }

    fun play(d: DlnaDevice) = soap(d, "Play", "<Speed>1</Speed>").let { }
    fun pause(d: DlnaDevice) = soap(d, "Pause", "").let { }
    fun stop(d: DlnaDevice) = soap(d, "Stop", "").let { }
    fun seek(d: DlnaDevice, seconds: Long) = soap(d, "Seek", "<Unit>REL_TIME</Unit><Target>${hms(seconds)}</Target>").let { }

    /** Position och längd i sekunder. */
    fun position(d: DlnaDevice): Pair<Long, Long> {
        val doc = parse(soap(d, "GetPositionInfo", ""))
        fun v(tag: String) = doc.getElementsByTagNameNS("*", tag).item(0)?.textContent?.trim().orEmpty()
        return parseHms(v("RelTime")) to parseHms(v("TrackDuration"))
    }

    /** "PLAYING", "PAUSED_PLAYBACK", "STOPPED" … */
    fun state(d: DlnaDevice): String {
        val doc = parse(soap(d, "GetTransportInfo", ""))
        return doc.getElementsByTagNameNS("*", "CurrentTransportState").item(0)?.textContent?.trim().orEmpty()
    }

    private fun soap(d: DlnaDevice, action: String, args: String): String {
        val body = """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="$AVT"><InstanceID>0</InstanceID>$args</u:$action></s:Body></s:Envelope>"""
        return http(
            d.controlUrl, "POST", body,
            mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"$AVT#$action\""),
        )
    }

    private fun http(url: String, method: String, body: String?, headers: Map<String, String>): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 4000
            c.readTimeout = 6000
            c.requestMethod = method
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            if (code !in 200..299) throw IOException("TV:n svarade $code")
            return text
        } finally {
            c.disconnect()
        }
    }

    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
    }.newDocumentBuilder().parse(
        xml.also { if (it.contains("<!DOCTYPE", true)) throw IOException("Ogiltigt svar") }.byteInputStream(),
    )

    private fun Element.child(local: String): Element? {
        val n = childNodes
        for (i in 0 until n.length) {
            val e = n.item(i) as? Element ?: continue
            if ((e.localName ?: e.nodeName.substringAfter(':')) == local) return e
        }
        return null
    }

    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun hms(s: Long) = "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)

    fun parseHms(t: String): Long {
        val p = t.substringBefore('.').split(':').mapNotNull { it.toLongOrNull() }
        return if (p.size == 3) p[0] * 3600 + p[1] * 60 + p[2] else 0
    }
}
