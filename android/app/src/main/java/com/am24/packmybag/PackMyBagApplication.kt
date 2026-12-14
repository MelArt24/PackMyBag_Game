package com.am24.packmybag

import android.app.Application
import android.os.SystemClock
import com.am24.packmybag.data.auth.AuthApi
import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.auth.KeystoreRefreshTokenStore
import com.am24.packmybag.data.market.AssetCatalogRepositoryImpl

class PackMyBagApplication : Application() {
    internal val api by lazy { AuthApi(BuildConfig.AUTH_BASE_URL, BuildConfig.DEBUG) }
    internal val authRepository by lazy {
        AuthRepositoryImpl(
            api,
            KeystoreRefreshTokenStore(this, BuildConfig.AUTH_BASE_URL),
            SystemClock::elapsedRealtime,
        )
    }
    internal val assetCatalog by lazy { AssetCatalogRepositoryImpl(api.http, authRepository) }
}
