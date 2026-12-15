package com.am24.packmybag

import android.app.Application
import android.os.SystemClock
import com.am24.packmybag.audio.GameAudioManager
import com.am24.packmybag.data.auth.AuthApi
import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.auth.KeystoreRefreshTokenStore

class PackMyBagApplication : Application() {
    internal val gameAudio by lazy { GameAudioManager(this) }
    internal val api by lazy { AuthApi(BuildConfig.AUTH_BASE_URL, BuildConfig.DEBUG) }
    internal val authRepository by lazy {
        AuthRepositoryImpl(
            api,
            KeystoreRefreshTokenStore(this, BuildConfig.AUTH_BASE_URL),
            SystemClock::elapsedRealtime,
        )
    }
}
