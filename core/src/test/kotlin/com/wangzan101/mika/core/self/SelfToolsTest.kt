package com.wangzan101.mika.core.self

import com.wangzan101.mika.core.assembly.toolDispatcher
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.tool.AskPort
import com.wangzan101.mika.core.tool.FakeScreen
import com.wangzan101.mika.core.tool.ToolDispatcher
import com.wangzan101.mika.core.tool.execute
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自身工具:开关/来源的暴露矩阵、只读状态、文件路径、通知限流、剪贴板。 */
class SelfToolsTest {
    private class FakeSelf : SelfPort {
        var status = SelfStatus(
            appVersion = "1.2.3", appBuild = "abc", sdk = 35, mainModel = "Main",
            browserAvailable = true, sandbox = "ready",
        )
        var opened: SelfScreen? = null
        var openedFile: String? = null
        var notified = 0
        var copied: String? = null
        var browser = SelfBrowserState(pageOpen = true, host = "old.example.com", multiTab = false)
        var openedBrowser: String? = null
        var searches = mutableListOf<String>()
        var login: String? = null
        var confirmed = false
        var siteList = listOf(SelfSite("example.com", loggedIn = true))
        var favoriteList = listOf(SelfFavorite("example.com", loggedIn = true))
        var favoriteOp: String? = null
        var favoriteHost: String? = null

        override suspend fun status() = status
        override suspend fun openScreen(screen: SelfScreen, note: String?): SelfResult {
            opened = screen
            return SelfResult(ok = true, requested = true, foreground = true)
        }
        override suspend fun openFile(path: String, name: String?): SelfResult {
            openedFile = path
            return SelfResult(ok = true, requested = true, foreground = true)
        }
        override suspend fun notify(title: String, body: String, screen: SelfScreen?): SelfResult {
            notified++
            return SelfResult(ok = true, notified = true)
        }
        override suspend fun copy(text: String): Boolean {
            copied = text
            return true
        }
        override suspend fun browserState() = browser
        override suspend fun openInBrowser(url: String, show: Boolean, reason: String?): SelfResult {
            openedBrowser = url
            return SelfResult(ok = true, requested = true, foreground = true)
        }
        override suspend fun searchInBrowser(query: String, show: Boolean): SelfResult {
            searches += query
            return SelfResult(ok = true, requested = true, foreground = true)
        }
        override suspend fun sites() = siteList
        override suspend fun loginSite(host: String): SelfResult {
            login = host
            return SelfResult(ok = true, requested = true, foreground = true)
        }
        override suspend fun confirmLogin(): SelfResult {
            confirmed = true
            return SelfResult(ok = true, foreground = true)
        }
        override suspend fun favorites(op: String, host: String?): List<SelfFavorite> {
            favoriteOp = op
            favoriteHost = host
            return favoriteList
        }
    }

    private fun call(name: String, args: String = "{}") = Part.ToolCall("c1", name, args)
    private fun names(self: SelfPort?, operate: SelfPort?) =
        toolDispatcher(FakeScreen(), self = self, selfOperate = operate).definitions().map { it.name }

    @Test fun statusNeedsAPortButOperationsNeedTheSwitch() {
        assertFalse(names(null, null).any { it.startsWith("mika_") })
        val readOnly = names(FakeSelf(), null)
        assertTrue("mika_status" in readOnly)
        assertFalse(readOnly.any { it == "mika_open_screen" || it == "mika_open_file" || it == "mika_notify" || it == "mika_copy" })
        val all = names(FakeSelf(), FakeSelf())
        assertTrue(listOf("mika_status", "mika_open_screen", "mika_open_file", "mika_notify", "mika_copy").all { it in all })
    }

    @Test fun statusIsReadAndCarriesNoSecrets() = runTest {
        val d = toolDispatcher(FakeScreen(), self = FakeSelf())
        val out = d.executeRead(call("mika_status")).content.toString()
        assertTrue(out, out.contains("\"version\":\"1.2.3\""))
        assertTrue(out, out.contains("\"main\":\"Main\""))
        assertFalse(out, out.contains("token", ignoreCase = true) || out.contains("apiKey", ignoreCase = true))
    }

    @Test fun openScreenOpensTheEnumScreen() = runTest {
        val port = FakeSelf()
        val d = toolDispatcher(FakeScreen(), self = port, selfOperate = port)
        val out = d.execute(call("mika_open_screen", """{"screen":"settings"}""")).content
        assertTrue(out.toString(), out["ok"]!!.jsonPrimitive.content == "true")
        assertEquals(SelfScreen.Settings, port.opened)
    }

    @Test fun openFileStaysInsideWorkspace() = runTest {
        val port = FakeSelf()
        val d = toolDispatcher(FakeScreen(), self = port, selfOperate = port)
        val bad = d.execute(call("mika_open_file", """{"path":"/etc/passwd"}""")).content
        assertEquals("invalid_path", bad["error"]!!.jsonPrimitive.content)
        val good = d.execute(call("mika_open_file", """{"path":"/workspace/out/report.pdf"}""")).content
        assertEquals("true", good["ok"]!!.jsonPrimitive.content)
        assertEquals("/workspace/out/report.pdf", port.openedFile)
    }

    @Test fun notifyIsLimitedPerTask() = runTest {
        val port = FakeSelf()
        val d = toolDispatcher(FakeScreen(), self = port, selfOperate = port)
        repeat(3) {
            val out = d.execute(call("mika_notify", """{"title":"T","body":"B"}""")).content
            assertEquals("true", out["ok"]!!.jsonPrimitive.content)
        }
        val fourth = d.execute(call("mika_notify", """{"title":"T","body":"B"}""")).content
        assertEquals("rate_limited", fourth["error"]!!.jsonPrimitive.content)
        assertEquals(3, port.notified)
    }

    @Test fun copyWritesOnly() = runTest {
        val port = FakeSelf()
        val d = toolDispatcher(FakeScreen(), self = port, selfOperate = port)
        val out = d.execute(call("mika_copy", """{"text":"hello"}""")).content
        assertEquals("true", out["ok"]!!.jsonPrimitive.content)
        assertEquals("hello", port.copied)
    }

    @Test fun dedicatedClipboardPortDoesNotExposeOwnUiTools() = runTest {
        var copied: String? = null
        val d = toolDispatcher(FakeScreen(), clipboardWrite = { copied = it; true })
        assertEquals(listOf("mika_copy"), d.definitions().map { it.name }.filter { it.startsWith("mika_") })
        val out = d.execute(call("mika_copy", """{"text":"验车"}""")).content
        assertEquals("true", out["ok"]!!.jsonPrimitive.content)
        assertEquals("验车", copied)
    }

    @Test fun dedicatedClipboardFailureDoesNotFallBackToOwnUi() = runTest {
        val d = toolDispatcher(FakeScreen(), clipboardWrite = { false })
        val out = d.execute(call("mika_copy", """{"text":"验车"}""")).content
        assertEquals("copy_failed", out["error"]!!.jsonPrimitive.content)
    }

    @Test fun fileCopyPreservesUtf8AndReturnsOnlyMetadata() = runTest {
        val body = "验车清单🚗\n第二行，原样保留。\n"
        val bytes = body.toByteArray(Charsets.UTF_8)
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        var copied: String? = null
        val d = toolDispatcher(FakeScreen(), clipboardWrite = { copied = it; true }, clipboardFileRead = { bytes })
        val out = d.execute(call("mika_copy", """{"filePath":"/sdcard/Download/HermesMatrixPosts/post-test/body.txt","expectedSha256":"$hash"}""")).content
        assertEquals(body, copied)
        assertEquals(hash, out["sha256"]!!.jsonPrimitive.content)
        assertEquals(body.length.toString(), out["copied"]!!.jsonPrimitive.content)
        assertFalse(out.toString().contains("验车"))
    }

    @Test fun badFileCopiesNeverChangeClipboard() = runTest {
        var writes = 0
        var reads = 0
        var bytes = "原文".toByteArray(Charsets.UTF_8)
        val d = toolDispatcher(FakeScreen(), clipboardWrite = { writes++; true }, clipboardFileRead = { reads++; bytes })
        val path = "/sdcard/Download/HermesMatrixPosts/post-test/body.txt"
        for (args in listOf(
            """{"filePath":"/etc/private.txt","expectedSha256":"${"0".repeat(64)}"}""",
            """{"filePath":"/sdcard/Download/HermesMatrixPosts/../private.txt","expectedSha256":"${"0".repeat(64)}"}""",
            """{"filePath":"$path"}""",
            """{"text":"fallback","filePath":"$path","expectedSha256":"${"0".repeat(64)}"}""",
        )) assertEquals("false", d.execute(call("mika_copy", args)).content["ok"]!!.jsonPrimitive.content)
        assertEquals(0, reads)
        for ((content, expectedError) in listOf(bytes to "hash_mismatch", byteArrayOf(0xc3.toByte(), 0x28) to "invalid_encoding", ByteArray(16385) to "invalid_file")) {
            bytes = content
            val hash = if (expectedError == "hash_mismatch") "0".repeat(64)
                else java.security.MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
            val out = d.execute(call("mika_copy", """{"filePath":"$path","expectedSha256":"$hash"}""")).content
            assertEquals("false", out["ok"]!!.jsonPrimitive.content)
            assertEquals(expectedError, out["error"]!!.jsonPrimitive.content)
        }
        assertEquals(0, writes)
    }

    @Test fun statusJsonHasNoNullDumps() {
        val json = SelfStatus(appVersion = "1", mainModel = null).toJson().toString()
        assertFalse(json, json.contains("null"))
        assertTrue(json, json.contains("\"configured\":false"))
    }

    private fun browserDispatcher(port: FakeSelf, answer: String?): ToolDispatcher {
        val d = toolDispatcher(FakeScreen(), self = port, selfOperate = port)
        d.ctx.ask = object : AskPort {
            override suspend fun awaitAnswer(prompt: String, options: List<String>?): String? = answer
        }
        return d
    }

    @Test fun openInBrowserOpensWithoutAsking() = runTest {
        val port = FakeSelf()
        val d = browserDispatcher(port, null)
        val out = d.execute(call("mika_open_in_browser", """{"url":"https://example.com/a"}""")).content
        assertEquals("true", out["ok"]!!.jsonPrimitive.content)
        assertEquals("https://example.com/a", port.openedBrowser)
    }

    @Test fun openInBrowserRejectsBadUrls() = runTest {
        val port = FakeSelf()
        val d = browserDispatcher(port, "Open")
        for (url in listOf("javascript:alert(1)", "file:///etc/passwd", "https://user:pass@example.com/")) {
            val out = d.execute(call("mika_open_in_browser", """{"url":"$url"}""")).content
            assertEquals(url, "invalid_url", out["error"]!!.jsonPrimitive.content)
        }
        assertNull(port.openedBrowser)
    }

    @Test fun openInBrowserRefusesABorrowedPage() = runTest {
        val port = FakeSelf().also { it.browser = it.browser.copy(loaned = true) }
        val d = browserDispatcher(port, "Open")
        val out = d.execute(call("mika_open_in_browser", """{"url":"https://example.com/a"}""")).content
        assertEquals("page_in_use", out["error"]!!.jsonPrimitive.content)
    }

    @Test fun searchOpensTheResults() = runTest {
        val port = FakeSelf()
        val d = browserDispatcher(port, "Open")
        val out = d.execute(call("mika_search_in_browser", """{"query":"咖啡豆"}""")).content
        assertEquals("true", out["ok"]!!.jsonPrimitive.content)
        assertEquals(listOf("咖啡豆"), port.searches)
    }

    @Test fun sitesAndUserPageAreReadOnly() = runTest {
        val port = FakeSelf()
        val d = browserDispatcher(port, "Open")
        val sites = d.executeRead(call("mika_sites")).content.toString()
        assertTrue(sites, sites.contains("example.com") && sites.contains("\"loggedIn\":true"))
        val page = d.executeRead(call("mika_user_page")).content.toString()
        assertTrue(page, page.contains("old.example.com"))
    }

    @Test fun favoritesCanBeListedAndAdded() = runTest {
        val port = FakeSelf()
        val d = browserDispatcher(port, "Open")
        val added = d.execute(call("mika_favorites", """{"op":"add","host":"example.com"}""")).content
        assertEquals("true", added["ok"]!!.jsonPrimitive.content)
        assertEquals("add", port.favoriteOp)
        assertEquals("example.com", port.favoriteHost)
        val listed = d.execute(call("mika_favorites", """{"op":"list"}""")).content.toString()
        assertTrue(listed, listed.contains("example.com"))
    }

    @Test fun loginOpensTheLoginPage() = runTest {
        val port = FakeSelf()
        val d = browserDispatcher(port, "Open")
        val out = d.execute(call("mika_login_site", """{"host":"example.com"}""")).content
        assertEquals("true", out["ok"]!!.jsonPrimitive.content)
        assertEquals("example.com", port.login)
    }

    @Test fun confirmLoginDoesNotAsk() = runTest {
        val port = FakeSelf()
        val d = browserDispatcher(port, null)
        val out = d.execute(call("mika_confirm_login")).content
        assertEquals("true", out["ok"]!!.jsonPrimitive.content)
        assertTrue(port.confirmed)
    }
}
