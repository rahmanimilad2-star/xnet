package com.milad.vpn.data

import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** Parses standard VLESS, VMess, Trojan and Shadowsocks share links into Xray outbounds. */
object ShareLinkParser {
    private val uuid = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val ssMethods = setOf(
        "aes-128-gcm", "aes-256-gcm", "chacha20-poly1305", "chacha20-ietf-poly1305",
        "xchacha20-poly1305", "xchacha20-ietf-poly1305",
        "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305",
        // "none"/"plain" Shadowsocks methods are unencrypted: never accepted.
    )
    // VMess user ciphers that actually encrypt; "none"/"zero" are plaintext.
    private val vmessCiphers = setOf("auto", "aes-128-gcm", "chacha20-poly1305")
    private fun decode(s: String): String = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    private fun fragment(s: String?): String = s?.let { runCatching { decode(it) }.getOrDefault(it) }.orEmpty()
    private fun b64(s: String): String {
        val clean = s.filterNot { it.isWhitespace() }.replace('-', '+').replace('_', '/')
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        val bytes = runCatching { Base64.getDecoder().decode(padded) }
            .getOrElse { Base64.getUrlDecoder().decode(padded) }
        return String(bytes, StandardCharsets.UTF_8)
    }
    private fun hostPort(host: String?, port: Int): Pair<String, Int> {
        val h = host?.removePrefix("[")?.removeSuffix("]")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("آدرس سرور در لینک وجود ندارد")
        require(port in 1..65535) { "پورت سرور نامعتبر است" }
        return h to port
    }
    private fun query(uri: URI): Map<String, String> = uri.rawQuery.orEmpty().split('&')
        .filter { it.isNotBlank() }.associate {
            val p = it.split('=', limit = 2)
            decode(p[0]) to decode(p.getOrElse(1) { "" })
        }
    private fun stream(q: Map<String, String>): JSONObject {
        var network = q["type"].orEmpty().ifBlank { "tcp" }.lowercase()
        if (network == "raw") network = "tcp"
        if (network == "splithttp") network = "xhttp"
        require(network in setOf("tcp", "ws", "grpc", "httpupgrade", "xhttp")) { "نوع انتقال $network پشتیبانی نمی‌شود" }
        val security = q["security"].orEmpty().ifBlank { "none" }.lowercase()
        require(security in setOf("none", "tls", "reality")) { "نوع امنیت $security پشتیبانی نمی‌شود" }
        val s = JSONObject().put("network", network).put("security", security)
        val path = q["path"].orEmpty().ifBlank { if (network == "grpc") "" else "/" }
        val host = q["host"].orEmpty()
        when (network) {
            "ws" -> {
                val ws = JSONObject().put("path", path)
                if (host.isNotBlank()) ws.put("headers", JSONObject().put("Host", host))
                s.put("wsSettings", ws)
            }
            "grpc" -> s.put("grpcSettings", JSONObject().put("serviceName", q["serviceName"] ?: path).put("multiMode", q["mode"] == "multi").putIfNotBlank("authority", q["authority"]))
            "httpupgrade" -> s.put("httpupgradeSettings", JSONObject().put("path", path).putIfNotBlank("host", host))
            "xhttp" -> s.put("xhttpSettings", JSONObject().put("path", path).putIfNotBlank("host", host).put("mode", q["mode"] ?: "auto"))
            "tcp" -> if (q["headerType"].equals("http", true) || q["headerType"].equals("http2", true)) {
                val paths = JSONArray((path.ifBlank { "/" }).split(','))
                val headers = JSONObject().putIfNotBlank("Host", host)
                s.put("tcpSettings", JSONObject().put("header", JSONObject().put("type", "http").put("request", JSONObject().put("path", paths).put("headers", headers))))
            }
        }
        if (security == "tls") {
            // Certificate verification is never disabled by a share link:
            // any allowInsecure=1 in the link is stripped, not honoured.
            val tls = JSONObject().put("serverName", q["sni"] ?: host)
                .put("allowInsecure", false)
            q["fp"]?.let { tls.put("fingerprint", it) }
            q["alpn"]?.let { a -> tls.put("alpn", JSONArray(a.split(',').map { it.trim() }.filter { it.isNotEmpty() })) }
            s.put("tlsSettings", tls)
        } else if (security == "reality") {
            val pbk = q["pbk"].orEmpty()
            require(pbk.isNotBlank()) { "کلید عمومی REALITY (pbk) در لینک وجود ندارد" }
            s.put("realitySettings", JSONObject().put("serverName", q["sni"] ?: "")
                .put("fingerprint", q["fp"] ?: "chrome").put("publicKey", pbk)
                .put("shortId", q["sid"] ?: "").put("spiderX", q["spx"] ?: ""))
        }
        return s
    }
    private fun JSONObject.putIfNotBlank(key: String, value: String?): JSONObject {
        if (!value.isNullOrBlank()) put(key, value)
        return this
    }
    private fun outbound(protocol: String, settings: JSONObject, stream: JSONObject) =
        JSONObject().put("tag", "proxy").put("protocol", protocol).put("settings", settings).put("streamSettings", stream)

    /** Parse provider subscription payloads (plain text or Base64) into configs. */
    fun parseMany(raw: String): List<VpnConfig> {
        val input = raw.trim().removePrefix("\uFEFF")
        require(input.isNotEmpty()) { "محتوای اشتراک خالی است" }
        require(input.length <= 2 * 1024 * 1024) { "حجم اشتراک بیش از ۲ مگابایت است" }
        val hasLinks = Regex("(?im)^\\s*(vless|vmess|trojan|ss)://").containsMatchIn(input)
        val decoded = if (hasLinks) input else runCatching { b64(input) }
            .getOrElse { throw IllegalArgumentException("محتوای اشتراک نه لینک متنی است و نه Base64 معتبر") }
        val links = decoded.lineSequence().map { it.trim().removePrefix("\uFEFF") }
            .filter { Regex("(?i)^(vless|vmess|trojan|ss)://").containsMatchIn(it) }
            .take(501).toList()
        require(links.isNotEmpty()) { "هیچ کانفیگ پشتیبانی‌شده‌ای در اشتراک پیدا نشد" }
        require(links.size <= 500) { "اشتراک بیش از ۵۰۰ کانفیگ دارد" }
        val baseId = 1_000_000_000_000_000L + System.currentTimeMillis() * 1000L
        val parsed = links.mapIndexedNotNull { index, link ->
            runCatching { parse(link).copy(id = baseId + index) }.getOrNull()
        }.distinctBy { it.outbound }
        require(parsed.isNotEmpty()) { "هیچ‌کدام از کانفیگ‌های اشتراک قابل‌خواندن نیستند" }
        return parsed
    }

    fun parse(raw: String): VpnConfig {
        val link = raw.trim()
        require(link.isNotEmpty()) { "لینک کانفیگ خالی است" }
        require(link.length <= 8192) { "طول لینک بیش از حد مجاز است" }
        val scheme = link.substringBefore("://", "").lowercase()
        var name = ""
        var address: String
        var port: Int
        val out: JSONObject
        when (scheme) {
            "vless" -> {
                val u = URI(link); val q = query(u)
                val id = decode(u.rawUserInfo.orEmpty())
                require(uuid.matches(id)) { "UUID لینک VLESS نامعتبر است" }
                address = hostPort(u.host, u.port).first; port = u.port
                require(q["encryption"].isNullOrBlank() || q["encryption"] == "none") { "فقط encryption=none برای VLESS پشتیبانی می‌شود" }
                val user = JSONObject().put("id", id).put("encryption", "none")
                q["flow"]?.let { user.put("flow", it) }
                val users = JSONArray().put(user)
                val vnext = JSONArray().put(JSONObject().put("address", address).put("port", port).put("users", users))
                out = outbound("vless", JSONObject().put("vnext", vnext), stream(q)); name = fragment(u.rawFragment)
            }
            "vmess" -> {
                val j = JSONObject(b64(link.removePrefix("vmess://")))
                val id = j.optString("id")
                require(uuid.matches(id)) { "UUID لینک VMess نامعتبر است" }
                address = hostPort(j.optString("add"), j.optInt("port")).first; port = j.optInt("port")
                val q = mapOf(
                    "type" to j.optString("net", "tcp"), "security" to j.optString("tls", "none"),
                    "host" to j.optString("host"), "path" to j.optString("path"), "sni" to j.optString("sni"),
                    "alpn" to j.optString("alpn"), "fp" to j.optString("fp"),
                    "headerType" to j.optString("type"), "serviceName" to if (j.optString("net") == "grpc") j.optString("path") else "",
                    "mode" to if (j.optString("type") == "multi") "multi" else "",
                )
                val cipher = j.optString("scy", "auto").ifBlank { "auto" }.lowercase()
                require(cipher in vmessCiphers) { "رمزنگاری VMess بدون رمز (none/zero) پشتیبانی نمی‌شود" }
                val user = JSONObject().put("id", id).put("alterId", j.optInt("aid", 0)).put("security", cipher)
                val vnext = JSONArray().put(JSONObject().put("address", address).put("port", port).put("users", JSONArray().put(user)))
                out = outbound("vmess", JSONObject().put("vnext", vnext), stream(q)); name = j.optString("ps")
            }
            "trojan" -> {
                val u = URI(link); val q = query(u)
                val password = decode(u.rawUserInfo.orEmpty())
                require(password.isNotBlank()) { "رمز Trojan خالی است" }
                address = hostPort(u.host, u.port).first; port = u.port
                val srv = JSONObject().put("address", address).put("port", port).put("password", password)
                // Trojan without TLS sends its password in plaintext: reject
                // an explicit security=none instead of silently downgrading.
                require(!q["security"].equals("none", ignoreCase = true)) { "Trojan بدون TLS پشتیبانی نمی‌شود" }
                val tq = q.toMutableMap().apply { if (this["security"].isNullOrBlank()) this["security"] = "tls" }
                out = outbound("trojan", JSONObject().put("servers", JSONArray().put(srv)), stream(tq)); name = fragment(u.rawFragment)
            }
            "ss" -> {
                val hashAt = link.indexOf('#')
                name = if (hashAt >= 0) fragment(link.substring(hashAt + 1)) else ""
                var body = link.substringAfter("ss://").substringBefore('#')
                val qIndex = body.indexOf('?')
                val q = if (qIndex >= 0) body.substring(qIndex + 1) else ""
                if (q.contains("plugin=")) throw IllegalArgumentException("پلاگین‌های Shadowsocks پشتیبانی نمی‌شوند")
                if (qIndex >= 0) body = body.substring(0, qIndex)
                val at = body.lastIndexOf('@')
                val method: String; val password: String; val hp: String
                if (at >= 0) {
                    val info = decode(body.substring(0, at))
                    val plain = if (info.contains(':')) info else b64(info)
                    val cut = plain.indexOf(':')
                    require(cut > 0) { "بخش method:password در لینک Shadowsocks نامعتبر است" }
                    method = plain.substring(0, cut); password = plain.substring(cut + 1); hp = body.substring(at + 1).trimEnd('/')
                } else {
                    val plain = b64(body); val a = plain.lastIndexOf('@'); val cut = plain.indexOf(':')
                    require(a > 0 && cut in 1 until a) { "لینک Shadowsocks نامعتبر است" }
                    method = plain.substring(0, cut); password = plain.substring(cut + 1, a); hp = plain.substring(a + 1)
                }
                val m = Regex("^\\[?([^\\]]+)]?:(\\d+)$").matchEntire(hp)
                    ?: throw IllegalArgumentException("آدرس/پورت Shadowsocks نامعتبر است")
                address = hostPort(m.groupValues[1], m.groupValues[2].toInt()).first
                port = m.groupValues[2].toInt()
                require(method.lowercase() in ssMethods) { "روش رمزنگاری Shadowsocks پشتیبانی نمی‌شود" }
                require(password.isNotBlank()) { "رمز Shadowsocks خالی است" }
                out = outbound("shadowsocks", JSONObject().put("servers", JSONArray().put(
                    JSONObject().put("address", address).put("port", port).put("method", method.lowercase()).put("password", password)
                )), JSONObject().put("network", "tcp").put("security", "none"))
            }
            else -> throw IllegalArgumentException("پروتکل پشتیبانی نمی‌شود؛ VLESS، VMess، Trojan و Shadowsocks قابل قبول‌اند")
        }
        if (name.isBlank()) name = "$scheme · $address"
        val id = 1_000_000_000_000L + System.currentTimeMillis()
        return VpnConfig(id = id, name = name, country = "", protocol = scheme, priority = 0, outbound = out.toString())
    }
}
