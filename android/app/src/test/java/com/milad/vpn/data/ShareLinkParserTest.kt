package com.milad.vpn.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

class ShareLinkParserTest {
    @Test fun parsesVlessReality() {
        val c = ShareLinkParser.parse("vless://b3482e88-686a-4a58-8126-99c9df64b7bf@1.2.3.4:443?type=tcp&security=reality&pbk=Z84J2IelR9ch3k8VtlVhhs5ycBUlXA7wHBWcBrjqnAw&sni=www.speedtest.net&fp=chrome&sid=6ba85179e30d4fc2&flow=xtls-rprx-vision#DE-sara")
        val o = JSONObject(c.outbound)
        assertEquals("vless", o.getString("protocol"))
        assertEquals("reality", o.getJSONObject("streamSettings").getString("security"))
        assertEquals("DE-sara", c.name)
    }

    @Test fun parsesVmessGrpcTls() {
        val json = """{"v":"2","ps":"FR-vmess","add":"fr.example.com","port":"8443","id":"c3482e88-686a-4a58-8126-99c9df64b7bf","aid":"0","net":"grpc","path":"svc","type":"gun","tls":"tls","sni":"fr.example.com"}"""
        val link = "vmess://" + Base64.getEncoder().encodeToString(json.toByteArray())
        val c = ShareLinkParser.parse(link)
        val o = JSONObject(c.outbound)
        assertEquals("vmess", o.getString("protocol"))
        assertEquals("svc", o.getJSONObject("streamSettings").getJSONObject("grpcSettings").getString("serviceName"))
        assertEquals("FR-vmess", c.name)
    }

    @Test fun parsesTrojanAndShadowsocks() {
        val trojan = ShareLinkParser.parse("trojan://s3cr3t%40pw@tr.example.com:443?security=tls&type=tcp&sni=tr.example.com#TR")
        assertEquals("trojan", JSONObject(trojan.outbound).getString("protocol"))
        assertEquals("s3cr3t@pw", JSONObject(trojan.outbound).getJSONObject("settings").getJSONArray("servers").getJSONObject(0).getString("password"))

        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString("chacha20-ietf-poly1305:sspass".toByteArray())
        val ss = ShareLinkParser.parse("ss://"+encoded+"@9.9.9.9:8388#SS-1")
        assertEquals("shadowsocks", JSONObject(ss.outbound).getString("protocol"))
        assertEquals("SS-1", ss.name)
    }

    @Test fun parsesPlainAndBase64SubscriptionsWithUniqueIds() {
        val first = "vless://b3482e88-686a-4a58-8126-99c9df64b7bf@1.2.3.4:443?security=none#one"
        val second = "trojan://secret@tr.example.com:443?security=tls#two"
        val plain = ShareLinkParser.parseMany("$first\n$second")
        assertEquals(2, plain.size)
        assertEquals(2, plain.map { it.id }.distinct().size)
        assertEquals(setOf("vless", "trojan"), plain.map { it.protocol }.toSet())
        val encoded = Base64.getEncoder().encodeToString("$first\n$second".toByteArray())
        assertEquals(2, ShareLinkParser.parseMany(encoded).size)
    }

    @Test fun rejectsUnknownProtocolAndInvalidVlessUuid() {
        assertThrows(IllegalArgumentException::class.java) { ShareLinkParser.parse("https://example.com") }
        assertThrows(IllegalArgumentException::class.java) { ShareLinkParser.parse("vless://bad@1.2.3.4:443?security=none") }
    }

    @Test fun stripsAllowInsecureFromLinks() {
        val trojan = ShareLinkParser.parse("trojan://secret@tr.example.com:443?security=tls&allowInsecure=1&sni=tr.example.com#TR")
        val tls = JSONObject(trojan.outbound).getJSONObject("streamSettings").getJSONObject("tlsSettings")
        assertEquals(false, tls.getBoolean("allowInsecure"))
        val json = """{"v":"2","ps":"FR","add":"fr.example.com","port":"8443","id":"c3482e88-686a-4a58-8126-99c9df64b7bf","aid":"0","net":"tcp","type":"none","tls":"tls","sni":"fr.example.com","allowInsecure":true}"""
        val vmess = ShareLinkParser.parse("vmess://" + Base64.getEncoder().encodeToString(json.toByteArray()))
        val vtls = JSONObject(vmess.outbound).getJSONObject("streamSettings").getJSONObject("tlsSettings")
        assertEquals(false, vtls.getBoolean("allowInsecure"))
    }

    @Test fun rejectsPlaintextConfigs() {
        val plainSs = Base64.getUrlEncoder().withoutPadding().encodeToString("plain:sspass".toByteArray())
        assertThrows(IllegalArgumentException::class.java) { ShareLinkParser.parse("ss://$plainSs@9.9.9.9:8388#SS") }
        val noneSs = Base64.getUrlEncoder().withoutPadding().encodeToString("none:sspass".toByteArray())
        assertThrows(IllegalArgumentException::class.java) { ShareLinkParser.parse("ss://$noneSs@9.9.9.9:8388#SS") }
        val json = """{"v":"2","ps":"FR","add":"fr.example.com","port":"8443","id":"c3482e88-686a-4a58-8126-99c9df64b7bf","aid":"0","net":"tcp","type":"none","tls":"none","scy":"none"}"""
        val vmess = "vmess://" + Base64.getEncoder().encodeToString(json.toByteArray())
        assertThrows(IllegalArgumentException::class.java) { ShareLinkParser.parse(vmess) }
        assertThrows(IllegalArgumentException::class.java) {
            ShareLinkParser.parse("trojan://secret@tr.example.com:443?security=none#TR")
        }
    }
}
