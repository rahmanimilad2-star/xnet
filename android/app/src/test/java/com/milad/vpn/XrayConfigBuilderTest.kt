package com.milad.vpn

import com.milad.vpn.vpn.XrayConfigBuilder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayConfigBuilderTest {
    private val outbound = """{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"1.2.3.4","port":443,"users":[{"id":"a3482e88-686a-4a58-8126-99c9df64b7bf","encryption":"none"}]}]},"streamSettings":{"network":"ws","security":"tls","wsSettings":{"path":"/ws"}}}"""

    @Test fun buildsFullConfig() {
        val j = JSONObject(XrayConfigBuilder.build(outbound))
        val inbounds = j.getJSONArray("inbounds")
        assertEquals(1, inbounds.length())
        assertEquals("tun", inbounds.getJSONObject(0).getString("protocol"))
        val outs = j.getJSONArray("outbounds")
        assertEquals("proxy", outs.getJSONObject(0).getString("tag"))
        assertEquals("vless", outs.getJSONObject(0).getString("protocol"))
        assertEquals(30, outs.getJSONObject(0).getJSONObject("streamSettings").getJSONObject("sockopt").getInt("tcpKeepAliveInterval"))
        assertTrue(j.getJSONObject("policy").getJSONObject("system").getBoolean("statsOutboundUplink"))
        val rules = j.getJSONObject("routing").getJSONArray("rules")
        assertEquals("dns-out", rules.getJSONObject(0).getString("outboundTag"))
        assertEquals("proxy", rules.getJSONObject(rules.length() - 1).getString("outboundTag"))
        assertEquals("53", rules.getJSONObject(0).getString("port"))
        val dns = j.getJSONObject("dns").getJSONArray("servers")
        assertEquals("1.1.1.1", dns.getString(0))
        assertEquals("8.8.8.8", dns.getString(1))
        assertTrue(rules.getJSONObject(1).getJSONArray("ip").toString().contains("fc00::/7"))
    }

    @Test fun stripsAllowInsecureInBuildAndProbe() {
        val insecure = """{"tag":"proxy","protocol":"trojan","settings":{"servers":[{"address":"tr.example.com","port":443,"password":"secret"}]},"streamSettings":{"network":"tcp","security":"tls","tlsSettings":{"serverName":"tr.example.com","allowInsecure":true}}}"""
        for (built in listOf(XrayConfigBuilder.build(insecure), XrayConfigBuilder.buildProbe(insecure))) {
            val proxy = JSONObject(built).getJSONArray("outbounds").getJSONObject(0)
            assertEquals(false, proxy.getJSONObject("streamSettings").getJSONObject("tlsSettings").getBoolean("allowInsecure"))
        }
    }

    @Test fun rejectsPlaintextOutbounds() {
        val plainSs = """{"protocol":"shadowsocks","settings":{"servers":[{"address":"9.9.9.9","port":8388,"method":"plain","password":"x"}]},"streamSettings":{"network":"tcp","security":"none"}}"""
        assertThrows(IllegalArgumentException::class.java) { XrayConfigBuilder.build(plainSs) }
        assertThrows(IllegalArgumentException::class.java) { XrayConfigBuilder.buildProbe(plainSs) }
        val plainVmess = """{"protocol":"vmess","settings":{"vnext":[{"address":"fr.example.com","port":8443,"users":[{"id":"c3482e88-686a-4a58-8126-99c9df64b7bf","alterId":0,"security":"zero"}]}]},"streamSettings":{"network":"tcp","security":"none"}}"""
        assertThrows(IllegalArgumentException::class.java) { XrayConfigBuilder.build(plainVmess) }
        val plainTrojan = """{"protocol":"trojan","settings":{"servers":[{"address":"tr.example.com","port":443,"password":"secret"}]},"streamSettings":{"network":"tcp","security":"none"}}"""
        assertThrows(IllegalArgumentException::class.java) { XrayConfigBuilder.build(plainTrojan) }
    }
}
