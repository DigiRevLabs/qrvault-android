package com.digirevlabs.qrvault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayloadCodecTest {

    @Test
    fun buildsAndParsesWifiWithEscapedSpecialCharacters() {
        val raw = QrPayloadCodec.buildWifiPayload(
            ssid = "DigiRev;Lab:5G",
            password = "p@ss\\;word:123",
            security = WifiSecurity.WPA,
            hidden = true
        )
        val parsed = QrPayloadCodec.parse(raw)
        assertTrue(parsed is ParsedQrPayload.Wifi)
        val wifi = parsed as ParsedQrPayload.Wifi
        assertEquals("DigiRev;Lab:5G", wifi.ssid)
        assertEquals("p@ss\\;word:123", wifi.password)
        assertEquals("WPA", wifi.security)
        assertEquals(true, wifi.hidden)
    }

    @Test
    fun parsesUrlContactEmailPhoneAndPlainText() {
        val url = QrPayloadCodec.parse("https://digirevlabs.com/projects/qrvault")
        assertTrue(url is ParsedQrPayload.Url)
        assertEquals("digirevlabs.com", (url as ParsedQrPayload.Url).host)
        assertTrue(url.isHttps)

        val vcard = QrPayloadCodec.buildContactPayload("Alex Rivera", "+1-555-0199", "alex@digirevlabs.com", "DigiRevLabs")
        val parsedContact = QrPayloadCodec.parse(vcard) as ParsedQrPayload.Contact
        assertEquals("Alex Rivera", parsedContact.fullName)
        assertEquals("+1-555-0199", parsedContact.phone)
        assertEquals("alex@digirevlabs.com", parsedContact.email)
        assertEquals("DigiRevLabs", parsedContact.org)

        val email = QrPayloadCodec.parse("mailto:hello@digirevlabs.com?subject=Hello%20Lab") as ParsedQrPayload.Email
        assertEquals("hello@digirevlabs.com", email.address)
        assertEquals("Hello Lab", email.subject)

        val phone = QrPayloadCodec.parse("tel:+15550100") as ParsedQrPayload.Phone
        assertEquals("+15550100", phone.number)

        val plain = QrPayloadCodec.parse("Offline secret note")
        assertTrue(plain is ParsedQrPayload.Text)
    }
}
