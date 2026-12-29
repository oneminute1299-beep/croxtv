package com.engplayer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandingTests {
    @Test fun defaultBrandIsFinalName() {
        assertEquals("CROX TV", Branding().appName)
    }

    @Test fun legacyNamesAreReplaced() {
        val legacyNames = listOf("MYDRE" + "ATV", "MYDREAM" + "TV", "ENG" + "PRIME", "ENG" + "PLAYER")
        for (name in legacyNames) assertEquals("CROX TV", CroxBrand.appName(name))
        assertEquals("CROX TV", CroxBrand.appName(""))
        assertEquals("Custom Service", CroxBrand.appName("Custom Service"))
    }

    @Test fun brandingResolvesRelativeAssetPaths() {
        val branding = brandingFromJson("""{
            "app_name":"CROX TV",
            "logo_url":"/manus-storage/logo.webp",
            "background_url":"/manus-storage/background.webp",
            "panels":{"list":[{"id":"one","name":"Primary"}]}
        }""")
        assertEquals(Net.base + "/manus-storage/logo.webp", branding.logoUrl)
        assertEquals(Net.base + "/manus-storage/background.webp", branding.backgroundUrl)
        assertTrue(branding.panelsJson.contains("Primary"))
    }

    @Test fun brandingPanelArrayFeedsInboxChips() {
        val branding = Branding(panelsJson = """[{"name":"Primary","server":"https://iptv.example:8080"},
            {"name":"Backup","server":"https://backup.example:2096"}]""")
        assertEquals(2, branding.panelList().size)
        assertEquals("Primary", branding.panelList()[0].name)
        assertEquals("https://backup.example:2096", branding.panelList()[1].server)
    }

    @Test fun freeCodeResponsePreservesLabelAndPanel() {
        val details = CodeDetails().fromJson("""{"status":"ok","code":"1122","label":"Ücretsiz kanal listesi: TR Ulusal",
            "type":"xtream","needsLogin":true,"panel":"Public","server":"https://iptv.example:8080",
            "username":"alice","password":"secret","url":"https://iptv.example/list.m3u"}""")
        assertEquals("ok", details.status)
        assertEquals("1122", details.code)
        assertEquals("TR Ulusal", details.label.substringAfterLast(": "))
        assertEquals(true, details.needsLogin)
        assertEquals("Public", details.panel)
        assertEquals("https://iptv.example:8080", details.server)
        assertEquals("alice", details.username)
        assertEquals("secret", details.password)
        assertEquals("https://iptv.example/list.m3u", details.url)
    }

    @Test fun httpsAndDataAssetsRemainAbsolute() {
        assertEquals("https://cdn.example/logo.png", CroxBrand.assetUrl("https://cdn.example/logo.png"))
        assertEquals("data:image/png;base64,abc", CroxBrand.assetUrl("data:image/png;base64,abc"))
        assertEquals("", CroxBrand.assetUrl("<html>Login</html>"))
    }

    @Test fun activationParsesActiveXtreamAndPanel() {
        val a = Prefs.activationFromJson("""{
            "status":"active", "name":"Account 42", "type":"xtream", "expires":"1893456000",
            "server":"https://iptv.example", "username":"alice", "password":"secret", "panel":"Primary"
        }""")
        assertEquals("active", a.status)
        assertEquals("Account 42", a.name)
        assertEquals("xtream", a.type)
        assertEquals("Primary", a.panel)
        assertEquals("secret", a.password)
    }

    @Test fun activationParsesNestedM3uAndMessage() {
        val a = Prefs.activationFromJson("""{
            "status":"suspended", "message":"Contact support",
            "user_info":{"username":"Account 43", "type":"m3u", "m3uUrl":"https://iptv.example/list.m3u"}
        }""")
        assertEquals("suspended", a.status)
        assertEquals("Account 43", a.name)
        assertEquals("https://iptv.example/list.m3u", a.url)
        assertEquals("Contact support", a.message)
    }

    @Test fun activationQrPayloadUsesFinalApi() {
        assertEquals(Net.base + "/?mac=AA:BB:CC:DD:EE:FF",
            ActivationQrPayload.url("AA:BB:CC:DD:EE:FF"))
    }

    @Test fun m3uParserPreservesUrlsAndClassifiesItems() {
        val items = M3U.parse("""#EXTM3U
#EXTINF:-1 tvg-logo="https://cdn.example/logo.png" group-title="Canlı TV",News
https://iptv.example/live.m3u8
#EXTINF:-1 group-title="Filmler",Movie
https://iptv.example/movie.mp4
#EXTINF:-1 group-title="Diziler",Series
https://iptv.example/series.mp4
""")
        assertEquals(3, items.size)
        assertEquals(StreamKind.LIVE, items[0].kind)
        assertEquals("https://cdn.example/logo.png", items[0].icon)
        assertEquals(StreamKind.MOVIE, items[1].kind)
        assertEquals(StreamKind.SERIES, items[2].kind)
        assertEquals("https://iptv.example/series.mp4", items[2].url)
    }
}
