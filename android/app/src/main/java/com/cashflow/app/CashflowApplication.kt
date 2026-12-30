/**
 * Kelas Application dan wadah dependensi ringan (AppContainer) tanpa framework DI tambahan.
 */
package com.cashflow.app

import android.app.Application
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.notifications.ReminderManager
import com.cashflow.app.core.security.EncryptedTokenStore
import com.cashflow.app.core.security.TokenStore
import com.cashflow.app.data.remote.ApiService
import com.cashflow.app.data.remote.NetworkModule
import com.cashflow.app.data.repository.AuthRepository
import com.cashflow.app.data.repository.CashflowRepository

class AppContainer(application: Application) {
    val tokenStore: TokenStore by lazy {
        EncryptedTokenStore(application.applicationContext)
    }

    val apiService: ApiService by lazy {
        NetworkModule.provideApiService(
            baseUrl = AppConfig.API_BASE_URL,
            tokenStore = tokenStore
        )
    }

    val authRepository: AuthRepository by lazy {
        AuthRepository(apiService = apiService, tokenStore = tokenStore)
    }

    val cashflowRepository: CashflowRepository by lazy {
        CashflowRepository(apiService = apiService)
    }

    val reminderManager: ReminderManager by lazy {
        ReminderManager(application.applicationContext)
    }
}

class CashflowApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
