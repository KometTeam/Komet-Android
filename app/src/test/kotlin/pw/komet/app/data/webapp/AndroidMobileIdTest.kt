package pw.komet.app.data.webapp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidMobileIdTest {
    @Test
    fun aGetReturnsBinaryDataAndNamedHeadersOnly() = runTest {
        val reply = Reply(
            body = byteArrayOf(0, -1, -2, 1),
            headers = mapOf(null to listOf("HTTP/1.1 200 OK"), "X-Test" to listOf("one", "two")),
        )
        val cellular = Cellular { reply }
        val result = client(cellular).verify(START)
        assertEquals(
            Json.parseToJsonElement("""{"statusCode":200,"headers":{"X-Test":"one, two"},"data":"AP/+AQ=="}"""),
            result,
        )
        assertEquals(listOf(START), cellular.opened)
        assertEquals("GET", reply.requestMethod)
        assertFalse(reply.instanceFollowRedirects)
        assertFalse(reply.useCaches)
        assertEquals(15_000, reply.connectTimeout)
        assertEquals(15_000, reply.readTimeout)
        assertEquals(1, reply.disconnects)
        assertEquals(1, cellular.releases)
    }

    @Test
    fun httpErrorsAreAnswersEvenWhenTheErrorStreamIsMissing() = runTest {
        val error = client(Cellular { Reply(403, "no".toByteArray()) }).verify(START)
        assertEquals(Json.parseToJsonElement("""{"statusCode":403,"headers":{},"data":"bm8="}"""), error)
        val empty = client(Cellular { Reply(500) }).verify(START)
        assertEquals(Json.parseToJsonElement("""{"statusCode":500,"headers":{},"data":""}"""), empty)
    }

    @Test
    fun fiveRedirectsShareOneCellularRequestAndCloseEachHop() = runTest {
        val hops = listOf("../a", "/b", "https://next.example/c", "d", "/end")
        val replies = listOf(301, 302, 303, 307, 308).mapIndexed { index, status ->
            Reply(status, headers = mapOf("Location" to listOf(hops[index])))
        } + Reply(204)
        var index = 0
        val cellular = Cellular { replies[index++] }
        assertEquals(JsonPrimitive(204), client(cellular).verify(START)["statusCode"])
        assertEquals(
            listOf(START, "https://id.example/a", "https://id.example/b", "https://next.example/c",
                "https://next.example/d", "https://next.example/end"),
            cellular.opened,
        )
        assertTrue(replies.all { it.disconnects == 1 && !it.instanceFollowRedirects })
        assertEquals(1, cellular.requests)
        assertEquals(1, cellular.releases)
    }

    @Test
    fun neitherADowngradeNorASixthRedirectIsOpened() = runTest {
        for ((location, opens) in listOf("http://id.example/" to 1, "/loop" to 6)) {
            val cellular = Cellular { Reply(302, headers = mapOf("Location" to listOf(location))) }
            client(cellular).fails("unknown")
            assertEquals(opens, cellular.opened.size)
            assertEquals(1, cellular.releases)
        }
    }

    @Test
    fun malformedOrNonHttpsAddressesNeverRequestANetwork() = runTest {
        val cellular = Cellular()
        val client = client(cellular)
        for (url in listOf("", "http://id.example", "file:///test", "https:///test", "https://user@id.example", "https://[bad")) {
            client.fails("json_decode_error", url)
        }
        assertEquals(0, cellular.requests)
    }

    @Test
    fun theByteLimitAppliesWithOrWithoutContentLengthAndBase64NeverWraps() = runTest {
        val bytes = ByteArray(1024 * 1024)
        val result = client(Cellular { Reply(body = bytes) }).verify(START)
        assertEquals(JsonPrimitive(java.util.Base64.getEncoder().encodeToString(bytes)), result["data"])
        for (reply in listOf(
            Reply(headers = mapOf("Content-Length" to listOf("1048577"))),
            Reply(body = bytes + 1.toByte()),
        )) {
            val cellular = Cellular { reply }
            client(cellular).fails("unknown")
            assertEquals(1, reply.disconnects)
            assertEquals(1, cellular.releases)
        }
    }

    @Test
    fun transportFailuresReleaseCellularAndDoNotRetry() = runTest {
        for ((error, reason) in listOf(IOException() to "unknown", SocketTimeoutException() to "cancelled")) {
            val cellular = Cellular { throw error }
            client(cellular).fails(reason)
            assertEquals(listOf(START), cellular.opened)
            assertEquals(1, cellular.releases)
        }
    }

    @Test
    fun refusalLossAndNoCallbackAllReportNoCellular() = runTest {
        client(MobileIdCellular { _, _ -> throw SecurityException() }).fails("no_cellular")
        val unavailable = Cellular(wait = true)
        val call = async { client(unavailable).fails("no_cellular") }
        runCurrent()
        unavailable.lost()
        call.await()
        assertEquals(1, unavailable.releases)
        val silent = Cellular(wait = true)
        client(silent).fails("no_cellular")
        assertEquals(15_000L, testScheduler.currentTime)
        assertEquals(1, silent.releases)
        assertTrue(silent.opened.isEmpty())
    }

    @Test
    fun cancellingWhileWaitingReleasesTheCallbackAndIgnoresLateAvailability() = runTest {
        val cellular = Cellular(wait = true)
        val call = async { client(cellular).verify(START) }
        runCurrent()
        call.cancelAndJoin()
        cellular.ready()
        runCurrent()
        assertTrue(call.isCancelled)
        assertEquals(1, cellular.releases)
        assertTrue(cellular.opened.isEmpty())
    }

    @Test
    fun callerCancellationAndNetworkLossDisconnectAnActiveGet() = runTest {
        for (loseNetwork in listOf(false, true)) {
            val reading = CountDownLatch(1)
            val disconnected = CountDownLatch(1)
            val reply = object : Reply() {
                override fun getResponseCode(): Int {
                    reading.countDown()
                    assertTrue(disconnected.await(5, TimeUnit.SECONDS))
                    throw IOException()
                }

                override fun disconnect() {
                    super.disconnect()
                    disconnected.countDown()
                }
            }
            val cellular = Cellular { reply }
            val client = AndroidMobileId(cellular, Dispatchers.IO)
            val call = async(Dispatchers.Default) {
                if (loseNetwork) client.fails("no_cellular") else client.verify(START)
            }
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            if (loseNetwork) {
                cellular.lost()
                call.await()
            } else {
                call.cancelAndJoin()
                assertTrue(call.isCancelled)
            }
            assertEquals(1, reply.disconnects)
            assertEquals(1, cellular.releases)
        }
    }

    private fun TestScope.client(cellular: MobileIdCellular) =
        AndroidMobileId(cellular, StandardTestDispatcher(testScheduler))

    private suspend fun AndroidMobileId.fails(reason: String, url: String = START) {
        try {
            verify(url)
            fail("Expected $reason")
        } catch (error: MobileIdFailure) {
            assertEquals(reason, error.reason)
        }
    }

    private class Cellular(
        private val wait: Boolean = false,
        private val reply: () -> Reply = { Reply() },
    ) : MobileIdCellular {
        var requests = 0
        var releases = 0
        val opened = mutableListOf<String>()
        lateinit var ready: () -> Unit
        lateinit var lost: () -> Unit

        override fun request(available: (MobileIdNetwork) -> Unit, unavailable: () -> Unit): () -> Unit {
            requests++
            val network = MobileIdNetwork { url ->
                opened.add(url.toString())
                reply()
            }
            ready = { available(network) }
            lost = unavailable
            if (!wait) ready()
            return { releases++ }
        }
    }

    private open class Reply(
        private val status: Int = 200,
        private val body: ByteArray = byteArrayOf(),
        private val headers: Map<String?, List<String>> = emptyMap(),
    ) : HttpURLConnection(URL(START)) {
        var disconnects = 0
        override fun connect() = Unit
        override fun disconnect() { disconnects++ }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getHeaderFields() = headers
        override fun getHeaderField(name: String) = headers[name]?.firstOrNull()
        override fun getInputStream(): InputStream {
            check(status < 400)
            return body.inputStream()
        }
        override fun getErrorStream(): InputStream? = body.takeIf { it.isNotEmpty() }?.inputStream()
    }

    private companion object {
        const val START = "https://id.example/path/start"
    }
}
