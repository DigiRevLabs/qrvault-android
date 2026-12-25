package com.digirevlabs.qrvault

import java.net.URI

enum class QrGeneratorType(val label: String) {
    URL("URL"),
    WIFI("Wi-Fi"),
    TEXT("Text"),
    CONTACT("Contact"),
    EMAIL("Email"),
    PHONE("Phone")
}

enum class WifiSecurity(val code: String, val label: String) {
    WPA("WPA", "WPA / WPA2"),
    WEP("WEP", "WEP"),
    NOPASS("nopass", "Open")
}

sealed interface ParsedQrPayload {
    val raw: String
    val kindLabel: String

    data class Url(override val raw: String, val host: String, val isHttps: Boolean) : ParsedQrPayload {
        override val kindLabel: String = "URL"
    }

    data class Wifi(
        override val raw: String,
        val ssid: String,
        val password: String,
        val security: String,
        val hidden: Boolean
    ) : ParsedQrPayload {
        override val kindLabel: String = "Wi-Fi"
    }

    data class Contact(
        override val raw: String,
        val fullName: String,
        val phone: String,
        val email: String,
        val org: String
    ) : ParsedQrPayload {
        override val kindLabel: String = "Contact"
    }

    data class Email(override val raw: String, val address: String, val subject: String) : ParsedQrPayload {
        override val kindLabel: String = "Email"
    }

    data class Phone(override val raw: String, val number: String) : ParsedQrPayload {
        override val kindLabel: String = "Phone"
    }

    data class Text(override val raw: String) : ParsedQrPayload {
        override val kindLabel: String = "Text"
    }
}

object QrPayloadCodec {

    fun escapeWifiField(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            if (ch == '\\' || ch == ';' || ch == ',' || ch == ':' || ch == '"') {
                sb.append('\\')
            }
            sb.append(ch)
        }
        return sb.toString()
    }

    fun unescapeWifiField(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            if (value[i] == '\\' && i + 1 < value.length) {
                sb.append(value[i + 1])
                i += 2
            } else {
                sb.append(value[i])
                i += 1
            }
        }
        return sb.toString()
    }

    fun buildWifiPayload(ssid: String, password: String, security: WifiSecurity, hidden: Boolean): String {
        val cleanSsid = escapeWifiField(ssid.trim())
        val cleanPass = if (security == WifiSecurity.NOPASS) "" else escapeWifiField(password)
        val hiddenFlag = if (hidden) "true" else "false"
        return "WIFI:T:${security.code};S:$cleanSsid;P:$cleanPass;H:$hiddenFlag;;"
    }

    fun buildUrlPayload(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun buildContactPayload(name: String, phone: String, email: String, org: String): String {
        return buildString {
            appendLine("BEGIN:VCARD")
            appendLine("VERSION:3.0")
            if (name.isNotBlank()) appendLine("FN:${name.trim()}")
            if (org.isNotBlank()) appendLine("ORG:${org.trim()}")
            if (phone.isNotBlank()) appendLine("TEL:${phone.trim()}")
            if (email.isNotBlank()) appendLine("EMAIL:${email.trim()}")
            append("END:VCARD")
        }
    }

    fun buildEmailPayload(address: String, subject: String): String {
        val addr = address.trim()
        if (addr.isEmpty()) return ""
        return if (subject.isBlank()) "mailto:$addr" else "mailto:$addr?subject=${subject.trim().replace(" ", "%20")}"
    }

    fun buildPhonePayload(phone: String): String {
        val cleaned = phone.trim()
        return if (cleaned.isEmpty()) "" else "tel:$cleaned"
    }

    fun parse(rawInput: String): ParsedQrPayload {
        val raw = rawInput.trim()
        if (raw.startsWith("WIFI:", ignoreCase = true)) {
            val fields = parseWifiFields(raw.substring(5))
            return ParsedQrPayload.Wifi(
                raw = raw,
                ssid = unescapeWifiField(fields["S"] ?: ""),
                password = unescapeWifiField(fields["P"] ?: ""),
                security = fields["T"] ?: "nopass",
                hidden = (fields["H"] ?: "").equals("true", ignoreCase = true)
            )
        }

        if (raw.startsWith("BEGIN:VCARD", ignoreCase = true)) {
            val lines = raw.lines()
            fun findField(prefix: String): String {
                val line = lines.firstOrNull { it.uppercase().startsWith(prefix) } ?: return ""
                val idx = line.indexOf(':')
                return if (idx >= 0) line.substring(idx + 1).trim() else ""
            }
            return ParsedQrPayload.Contact(
                raw = raw,
                fullName = findField("FN"),
                phone = findField("TEL"),
                email = findField("EMAIL"),
                org = findField("ORG")
            )
        }

        if (raw.startsWith("mailto:", ignoreCase = true)) {
            val body = raw.substring(7)
            val qIdx = body.indexOf('?')
            val addr = if (qIdx >= 0) body.substring(0, qIdx) else body
            val subj = if (qIdx >= 0) {
                body.substring(qIdx + 1)
                    .split('&')
                    .firstOrNull { it.startsWith("subject=", ignoreCase = true) }
                    ?.substringAfter('=')
                    ?.replace("%20", " ")
                    ?: ""
            } else ""
            return ParsedQrPayload.Email(raw = raw, address = addr, subject = subj)
        }

        if (raw.startsWith("tel:", ignoreCase = true)) {
            return ParsedQrPayload.Phone(raw = raw, number = raw.substring(4).trim())
        }

        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            val host = runCatching { URI(raw).host }.getOrNull() ?: ""
            if (host.isNotBlank()) {
                return ParsedQrPayload.Url(
                    raw = raw,
                    host = host,
                    isHttps = raw.startsWith("https://", ignoreCase = true)
                )
            }
        }

        return ParsedQrPayload.Text(raw)
    }

    private fun parseWifiFields(body: String): Map<String, String> {
        val result = HashMap<String, String>()
        var i = 0
        while (i < body.length) {
            if (body[i] == ';') {
                i++
                continue
            }
            val colonIdx = body.indexOf(':', startIndex = i)
            if (colonIdx == -1) break
            val key = body.substring(i, colonIdx).uppercase()
            val valueBuilder = StringBuilder()
            var j = colonIdx + 1
            while (j < body.length) {
                val ch = body[j]
                if (ch == '\\' && j + 1 < body.length) {
                    valueBuilder.append(ch).append(body[j + 1])
                    j += 2
                } else if (ch == ';') {
                    j++
                    break
                } else {
                    valueBuilder.append(ch)
                    j++
                }
            }
            result[key] = valueBuilder.toString()
            i = j
        }
        return result
    }
}
