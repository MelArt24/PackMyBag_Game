package com.am24.packmybag.auth

import com.am24.packmybag.data.auth.AuthApi
import com.am24.packmybag.data.auth.RefreshTokenStore
import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.game.GameApiException
import com.am24.packmybag.data.game.GameRepository
import com.am24.packmybag.data.game.TradeRequest
import com.am24.packmybag.data.game.TradeSide
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.SessionStatus
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthRepositoryImplTest {
    private val responses = ConcurrentLinkedQueue<Pair<Int, String>>()
    private val requests = ConcurrentLinkedQueue<Request>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        val authContext = createContext("/auth/") { exchange ->
            try {
                val body = exchange.requestBody.bufferedReader().use { it.readText() }
                requests.add(Request(exchange.requestURI.path, exchange.requestMethod,
                    exchange.requestHeaders.getFirst("Authorization"), body))
                val (status, response) = responses.poll() ?: (500 to "")
                val bytes = response.toByteArray()
                exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1L else bytes.size.toLong())
                if (bytes.isNotEmpty()) exchange.responseBody.write(bytes)
            } finally {
                exchange.close()
            }
        }
        createContext("/trades", authContext.handler)
        start()
    }

    private val store = MemoryStore()
    private val api = AuthApi("http://127.0.0.1:${server.address.port}", debug = true)
    private var time = 0L
    private fun repository() = AuthRepositoryImpl(api, store) { time }

    @After
    fun stopServer() = server.stop(0)

    @Test
    fun registerThenLoginRotateAndLogout() = runBlocking {
        val first = "a".repeat(43)
        val rotated = "b".repeat(43)
        val repository = repository()
        repository.resumeSession()
        responses.add(201 to """{"id":"550e8400-e29b-41d4-a716-446655440000"}""")
        repository.register("Investor", "user@example.com", "Password123")
        assertEquals(SessionStatus.SignedOut, repository.session.value)
        assertNull(store.token)

        responses.add(200 to tokens("initial", first))
        repository.signIn("user@example.com", "Password123")
        assertEquals(first, store.token)

        val reopened = repository()
        responses.add(200 to tokens("replacement", rotated))
        List(2) { async { reopened.resumeSession() } }.awaitAll()
        assertEquals(SessionStatus.SignedIn, reopened.session.value)
        assertEquals(rotated, store.token)

        responses.add(204 to "")
        reopened.signOut()
        assertEquals(SessionStatus.SignedOut, reopened.session.value)
        assertNull(store.token)
        assertEquals(listOf("/auth/register", "/auth/login", "/auth/refresh", "/auth/logout"),
            requests.map { it.path })
        assertTrue(requests.all { it.method == "POST" })
        assertTrue(requests.first().body.contains("Investor"))
        assertEquals("""{"refreshToken":"$first"}""", requests.elementAt(2).body)
        assertEquals("Bearer replacement", requests.last().authorization)
        assertEquals("", requests.last().body)
    }

    @Test
    fun failedRefreshCannotBeRetriedOnNextLaunch() = runBlocking {
        store.token = "a".repeat(43)
        responses.add(500 to "Internal server error")
        val repository = repository()

        val failure = runCatching { repository.resumeSession() }.exceptionOrNull()
        assertEquals(AuthProblem.Service, (failure as AuthException).problem)
        assertEquals(SessionStatus.SignedOut, repository.session.value)
        assertNull(store.token)

        val reopened = repository()
        reopened.resumeSession()
        assertEquals(SessionStatus.SignedOut, reopened.session.value)
        assertEquals(listOf("/auth/refresh"), requests.map { it.path })
    }

    @Test
    fun logoutRefreshesExpiredAccessTokenAndPreservesSessionOnServerFailure() = runBlocking {
        responses.add(200 to tokens("initial", "a".repeat(43)))
        val repository = repository()
        repository.signIn("user@example.com", "Password123")
        time = 901_000L
        responses.add(200 to tokens("replacement", "b".repeat(43)))
        responses.add(500 to "Internal server error")

        val failure = runCatching { repository.signOut() }.exceptionOrNull()
        assertEquals(AuthProblem.Service, (failure as AuthException).problem)
        assertEquals(SessionStatus.SignedIn, repository.session.value)
        assertEquals("b".repeat(43), store.token)
        assertEquals("Bearer replacement", requests.last().authorization)

        responses.add(204 to "")
        repository.signOut()
        assertNull(store.token)
        assertEquals(SessionStatus.SignedOut, repository.session.value)
    }

    @Test
    fun authenticatedTradeRefreshesAndResendsSameBodyThenSignsOutOnRepeatedUnauthorized() = runBlocking {
        val repository = repository()
        responses.add(200 to tokens("initial", "a".repeat(43)))
        repository.signIn("user@example.com", "Password123")
        val sessionId = checkNotNull(repository.authenticatedSessionId.value)
        val game = GameRepository(api.http, repository)
        val request = TradeRequest(
            UUID.randomUUID().toString(), UUID.randomUUID().toString(), UUID.randomUUID().toString(),
            TradeSide.BUY, "0.125".toBigDecimal(), expectedDay = 3,
        )
        responses.add(401 to "")
        responses.add(200 to tokens("replacement", "b".repeat(43)))
        responses.add(422 to """{"code":"INSUFFICIENT_CASH"}""")
        val rejection = runCatching { game.trade(sessionId, request) }.exceptionOrNull() as GameApiException
        assertEquals(422, rejection.status)
        assertEquals("INSUFFICIENT_CASH", rejection.code)
        assertEquals(sessionId, repository.authenticatedSessionId.value)
        val trades = requests.filter { it.path == "/trades" }
        assertEquals(listOf("Bearer initial", "Bearer replacement"), trades.map { it.authorization })
        assertEquals(listOf("POST", "POST"), trades.map { it.method })
        assertEquals(trades[0].body, trades[1].body)

        responses.add(401 to "")
        responses.add(200 to tokens("second replacement", "c".repeat(43)))
        responses.add(401 to "")
        val failure = runCatching { game.trade(sessionId, request) }.exceptionOrNull()
        assertEquals(AuthProblem.SessionExpired, (failure as AuthException).problem)
        assertEquals(SessionStatus.SignedOut, repository.session.value)
        assertNull(repository.authenticatedSessionId.value)
        assertNull(store.token)
    }

    private fun tokens(access: String, refresh: String) =
        """{"accessToken":"$access","refreshToken":"$refresh","tokenType":"Bearer","expiresIn":900}"""

    private data class Request(val path: String, val method: String, val authorization: String?, val body: String)

    private class MemoryStore : RefreshTokenStore {
        var token: String? = null
        override fun read() = token
        override fun write(token: String?) {
            this.token = token
        }
    }
}
