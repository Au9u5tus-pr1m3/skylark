package com.prajwal.skylark.reader

import com.prajwal.skylark.reader.BlockRules.Companion.hostOf
import com.prajwal.skylark.reader.BlockRules.Companion.isYouTube
import com.prajwal.skylark.reader.BlockRules.Companion.siteOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockRulesTest {
    private val rules = BlockRules(setOf("doubleclick.net", "ads.example.com", "stats.bbc.co.uk"))
    private fun blocks(host: String, page: String = "www.techcrunch.com", referer: String? = "https://$page/story") = rules.blocks(host, page, referer)

    @Test fun `matches a listed domain and everything under it`() {
        assertTrue(blocks("doubleclick.net"))
        assertTrue(blocks("googleads.g.DoubleClick.net."))
        assertTrue(blocks("ads.example.com"))
        assertFalse(blocks("example.com"))
        assertFalse(blocks("notdoubleclick.net"))
        assertFalse(blocks("doubleclick.net.example.org"))
    }

    @Test fun `never blocks the page's own site`() {
        assertFalse(blocks("doubleclick.net", page = "www.doubleclick.net"))
        assertFalse(blocks("stats.bbc.co.uk", page = "www.bbc.co.uk"))
        assertTrue("another .co.uk is not the same site", blocks("stats.bbc.co.uk", page = "www.itv.co.uk"))
    }

    @Test fun `leaves YouTube alone`() {
        assertFalse(blocks("doubleclick.net", page = "m.youtube.com"))
        assertFalse(blocks("doubleclick.net", referer = "https://www.youtube.com/embed/abc"))
        assertFalse(blocks("doubleclick.net", referer = "https://www.youtube-nocookie.com/"))
    }

    @Test fun `look-alikes get no exemption`() {
        assertTrue(blocks("doubleclick.net", page = "notyoutube.com"))
        assertTrue(blocks("doubleclick.net", page = "youtube.com.example.org"))
        assertTrue(blocks("doubleclick.net", referer = "https://notyoutube.com/"))
        assertTrue(blocks("doubleclick.net", referer = "https://example.org/?u=https://youtube.com/"))
        assertTrue(blocks("doubleclick.net", referer = "https://youtube.com@example.org/"))
        assertTrue(blocks("doubleclick.net", referer = null))
        assertFalse(isYouTube("myyoutube.com"))
    }

    @Test fun `works out hosts and sites`() {
        assertEquals("www.example.com", hostOf("https://user@www.Example.com:8443/a?b#c"))
        assertEquals("", hostOf("about:blank"))
        assertEquals("bbc.co.uk", siteOf("ichef.bbc.co.uk"))
        assertEquals("abc.net.au", siteOf("www.abc.net.au"))
        assertEquals("example.com", siteOf("a.b.example.com"))
        assertEquals("192.168.0.1", siteOf("192.168.0.1"))
        assertEquals("localhost", siteOf("localhost"))
    }

    @Test fun `only follows safe kinds of link`() {
        assertEquals(LinkAction.LOAD, linkAction("https", mainFrame = true, tapped = false))
        assertEquals(LinkAction.OPEN_OUTSIDE, linkAction("mailto", mainFrame = true, tapped = true))
        assertEquals(LinkAction.IGNORE, linkAction("mailto", mainFrame = false, tapped = false))
        for (scheme in listOf("intent", "file", "content", "javascript", "data", null))
            assertEquals(LinkAction.IGNORE, linkAction(scheme, mainFrame = true, tapped = true))
    }
}
