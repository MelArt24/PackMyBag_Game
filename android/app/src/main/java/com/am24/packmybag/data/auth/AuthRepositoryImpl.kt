package com.am24.packmybag.data.auth

import com.am24.packmybag.data.network.HttpResponse
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.AuthRepository
import com.am24.packmybag.domain.SessionStatus
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class AuthRepositoryImpl(
    private val api: AuthApi,
    private val store: RefreshTokenStore,
    private val nowMillis: () -> Long,
) : AuthRepository {
    private val mutex = Mutex()

    private val _session = MutableStateFlow(SessionStatus.Checking)
    override val session = _session.asStateFlow()

    private val _authenticatedSessionId = MutableStateFlow<String?>(null)
    val authenticatedSessionId = _authenticatedSessionId.asStateFlow()

    private var accessToken: String? = null
    private var refreshAt = 0L

    override suspend fun resumeSession() = serialized {
        if (_session.value == SessionStatus.SignedOut) return@serialized
        if (accessToken == null || nowMillis() >= refreshAt) rotate()
    }

    override suspend fun register(
        nickname: String,
        email: String,
        password: String
    ) = serialized { api.register(nickname, email, password) }

    override suspend fun signIn(email: String, password: String) = serialized {
        val startedAt = nowMillis()
        install(
            api.login(email, password),
            startedAt,
            newSession = true
        )
    }

    override suspend fun signOut() = serialized {
        if (accessToken == null) return@serialized
        if (nowMillis() >= refreshAt) rotate()
        val token = accessToken ?: return@serialized
        try {
            api.logout(token)
        } catch (failure: AuthException) {
            if (failure.problem != AuthProblem.SessionExpired) throw failure
            rotate()
            accessToken?.let(api::logout)
        }
        signedOut()
        storage { store.write(null) }
    }

    suspend fun authenticatedRequest(
        expectedSession: String,
        request: (String) -> HttpResponse,
    ): HttpResponse = withContext(Dispatchers.IO) {
        val token = accessTokenFor(expectedSession)
        val response = request(token)
        if (response.status != 401) return@withContext response

        val renewedToken = accessTokenFor(expectedSession, token)
        val retry = request(renewedToken)
        if (retry.status == 401) {
            rejectAccessToken(expectedSession, renewedToken)
            throw AuthException(AuthProblem.SessionExpired)
        }
        retry
    }

    private suspend fun accessTokenFor(expectedSession: String, rejectedToken: String? = null): String =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val current = requireSession(expectedSession)
                if (nowMillis() >= refreshAt || current == rejectedToken) rotate()
                requireSession(expectedSession)
            }
        }

    private suspend fun rejectAccessToken(expectedSession: String, token: String) = serialized {
        if (_authenticatedSessionId.value == expectedSession && accessToken == token) {
            signedOut()
            storage { store.write(null) }
        }
    }


    private fun requireSession(expectedSession: String): String {
        if (_authenticatedSessionId.value != expectedSession) throw AuthException(AuthProblem.SessionExpired)
        return accessToken ?: throw AuthException(AuthProblem.SessionExpired)
    }

    private fun rotate() {
        try {
            val refreshToken = storage { store.read() }
            if (refreshToken == null) {
                signedOut()
                return
            }
            // A lost response or a stopped process must never replay a consumed token.
            storage { store.write(null) }
            val startedAt = nowMillis()
            install(api.refresh(refreshToken), startedAt)
        } catch (failure: AuthException) {
            signedOut()
            throw failure
        }
    }

    private fun install(
        response: TokenResponse,
        startedAt: Long,
        newSession: Boolean = false,
    ) {
        storage { store.write(response.refreshToken) }
        accessToken = response.accessToken
        val lifetime = response.expiresIn * 1_000
        refreshAt = startedAt + lifetime - minOf(30_000L, lifetime / 2)
        if (newSession || _authenticatedSessionId.value == null) _authenticatedSessionId.value = UUID.randomUUID().toString()
        _session.value = SessionStatus.SignedIn
    }

    private fun signedOut() {
        _authenticatedSessionId.value = null
        accessToken = null
        refreshAt = 0
        _session.value = SessionStatus.SignedOut
    }

    private suspend fun serialized(action: () -> Unit) = withContext(Dispatchers.IO) {
        mutex.withLock { action() }
    }

    private fun <T> storage(action: () -> T): T = try {
        action()
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: Exception) {
        throw AuthException(AuthProblem.Storage)
    }
}
