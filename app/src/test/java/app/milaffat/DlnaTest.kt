package app.milaffat

import app.milaffat.tv.Dlna
import org.junit.Assert.assertEquals
import org.junit.Test

class DlnaTest {
    @Test fun time() {
        assertEquals("0:04:12", Dlna.hms(252))
        assertEquals("1:00:05", Dlna.hms(3605))
        assertEquals(252L, Dlna.parseHms("0:04:12"))
        assertEquals(3605L, Dlna.parseHms("01:00:05.000"))
        assertEquals(0L, Dlna.parseHms("NOT_IMPLEMENTED"))
    }

    @Test fun escapes() {
        assertEquals("a &amp; &lt;b&gt; &quot;c&quot;", Dlna.esc("a & <b> \"c\""))
    }

    @Test fun parsesDescriptionWithRelativeControlUrl() {
        val xml = """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
 <specVersion><major>1</major><minor>0</minor></specVersion>
 <device>
  <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
  <friendlyName>Vardagsrum-TV</friendlyName>
  <manufacturer>Samsung</manufacturer>
  <modelName>QE65</modelName>
  <serviceList>
   <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/rc</controlURL></service>
   <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>upnp/control/AVTransport1</controlURL></service>
  </serviceList>
 </device>
</root>"""
        val d = Dlna.parseDescription(xml, "http://192.168.1.20:9197/dmr/desc.xml")
        assertEquals("Vardagsrum-TV", d.name)
        assertEquals("Samsung QE65", d.model)
        assertEquals("http://192.168.1.20:9197/dmr/upnp/control/AVTransport1", d.controlUrl)
    }

    @Test fun usesUrlBase() {
        val xml = """<root xmlns="urn:schemas-upnp-org:device-1-0"><URLBase>http://10.0.0.5:8000/</URLBase><device><friendlyName>Fire TV</friendlyName>
<serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:2</serviceType><controlURL>/AVTransport/control</controlURL></service></serviceList></device></root>"""
        val d = Dlna.parseDescription(xml, "http://10.0.0.5:49152/description.xml")
        assertEquals("http://10.0.0.5:8000/AVTransport/control", d.controlUrl)
        assertEquals("", d.model)
    }
}

class DirectTvTest {
    @Test fun wifiQr() {
        assertEquals("WIFI:T:WPA;S:Milaffat-TV;P:kanel-7429;;", app.milaffat.tv.DirectTv.qrText("Milaffat-TV", "kanel-7429"))
        assertEquals("""WIFI:T:WPA;S:a\;b;P:p\:w\,d\\;;""", app.milaffat.tv.DirectTv.qrText("a;b", """p:w,d\"""))
        assertEquals("WIFI:T:nopass;S:Öppet;;", app.milaffat.tv.DirectTv.qrText("Öppet", null))
    }
}
