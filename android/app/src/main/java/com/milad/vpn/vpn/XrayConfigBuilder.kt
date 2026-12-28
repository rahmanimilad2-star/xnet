package com.milad.vpn.vpn

import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds the full Xray-core JSON from the outbound the backend delivered.
 * The backend already validated & converted the share link; the app never handles raw links.
 */
object XrayConfigBuilder {
    const val TUN_MTU = 1500
    private val PRIVATE_CIDRS = listOf(
        "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8", "169.254.0.0/16", "fc00::/7", "fe80::/10", "::1/128",
    )

    /**
     * Defence in depth for outbounds from any source (backend, manual
     * subscription, stale cache): certificate verification can never be
     * switched off, and plaintext ("plain") ciphers are refused outright
     * instead of silently tunnelling unencrypted. Rejection surfaces as a
     * failed probe / failed attempt for that one config, nothing worse.
     */
    private fun sanitize(proxy: JSONObject) {
        fun stripAllowInsecure(node: Any?) {
            when (node) {
                is JSONObject -> {
                    if (node.has("allowInsecure")) node.put("allowInsecure", false)
                    node.keys().forEach { stripAllowInsecure(node.opt(it)) }
                }
                is JSONArray -> for (i in 0 until node.length()) stripAllowInsecure(node.opt(i))
            }
        }
        stripAllowInsecure(proxy)
        val settings = proxy.optJSONObject("settings")
        when (proxy.optString("protocol").lowercase()) {
            "shadowsocks" -> {
                val servers = settings?.optJSONArray("servers")
                for (i in 0 until (servers?.length() ?: 0)) {
                    val method = servers!!.optJSONObject(i)?.optString("method")?.lowercase()
                    require(method !in setOf("none", "plain")) {
                        "کانفیگ Shadowsocks بدون رمزنگاری (none/plain) پذیرفته نمی‌شود"
                    }
                }
            }
            "vmess" -> {
                val vnext = settings?.optJSONArray("vnext")
                for (i in 0 until (vnext?.length() ?: 0)) {
                    val users = vnext!!.optJSONObject(i)?.optJSONArray("users")
                    for (j in 0 until (users?.length() ?: 0)) {
                        val cipher = users!!.optJSONObject(j)?.optString("security", "auto")?.lowercase()
                        require(cipher !in setOf("none", "zero")) {
                            "کانفیگ VMess بدون رمزنگاری (none/zero) پذیرفته نمی‌شود"
                        }
                    }
                }
            }
            "trojan" -> {
                val security = proxy.optJSONObject("streamSettings")
                    ?.optString("security", "none")?.lowercase() ?: "none"
                require(security == "tls" || security == "reality") {
                    "کانفیگ Trojan بدون TLS پذیرفته نمی‌شود"
                }
            }
        }
    }

    private fun proxyOutbound(outboundJson: String): JSONObject {
        val proxy = JSONObject(outboundJson).put("tag", "proxy")
        sanitize(proxy)
        // keep connections alive across short network blips
        proxy.optJSONObject("streamSettings")?.let { ss ->
            val sockopt = ss.optJSONObject("sockopt") ?: JSONObject()
            sockopt.put("tcpKeepAliveInterval", 30)
            ss.put("sockopt", sockopt)
        }
        return proxy
    }

    /**
     * Config for a latency probe (Libv2ray.measureOutboundDelay): the SAME proxy outbound the tunnel
     * would use, no inbounds, no TUN. The probe core keeps only outbound/dispatcher/log, so the first
     * outbound ("proxy") carries the test request.
     */
    fun buildProbe(outboundJson: String): String {
        val root = JSONObject()
        root.put("log", JSONObject().put("loglevel", "warning"))
        root.put("inbounds", JSONArray())
        root.put("outbounds", JSONArray().put(proxyOutbound(outboundJson)).put(JSONObject().put("tag", "direct").put("protocol", "freedom")))
        return root.toString()
    }

    fun build(outboundJson: String, dnsServers: List<String> = listOf("1.1.1.1", "8.8.8.8")): String {
        val proxy = proxyOutbound(outboundJson)

        val root = JSONObject()
        root.put("log", JSONObject().put("loglevel", "warning"))
        root.put("stats", JSONObject())
        root.put(
            "policy", JSONObject()
                .put("levels", JSONObject().put("0", JSONObject().put("statsUserUplink", false).put("statsUserDownlink", false)))
                .put("system", JSONObject().put("statsOutboundUplink", true).put("statsOutboundDownlink", true)),
        )
        root.put("dns", JSONObject().put("servers", JSONArray(dnsServers)).put("queryStrategy", "UseIP"))

        // TUN inbound: the core reads packets from the VpnService file descriptor passed to startLoop().
        val tun = JSONObject()
            .put("tag", "tun-in")
            .put("protocol", "tun")
            .put("settings", JSONObject().put("name", "xray0").put("MTU", TUN_MTU))
            .put("sniffing", JSONObject().put("enabled", true).put("destOverride", JSONArray(listOf("http", "tls", "quic"))))
        root.put("inbounds", JSONArray().put(tun))

        root.put(
            "outbounds", JSONArray()
                .put(proxy)
                .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
                .put(JSONObject().put("tag", "block").put("protocol", "blackhole"))
                .put(JSONObject().put("tag", "dns-out").put("protocol", "dns")),
        )
        root.put(
            "routing", JSONObject().put("domainStrategy", "AsIs").put(
                "rules", JSONArray()
                    .put(JSONObject().put("type", "field").put("inboundTag", JSONArray(listOf("tun-in"))).put("port", "53").put("outboundTag", "dns-out"))
                    .put(JSONObject().put("type", "field").put("ip", JSONArray(PRIVATE_CIDRS)).put("outboundTag", "direct"))
                    .put(JSONObject().put("type", "field").put("network", "tcp,udp").put("outboundTag", "proxy")),
            ),
        )
        return root.toString()
    }
}
