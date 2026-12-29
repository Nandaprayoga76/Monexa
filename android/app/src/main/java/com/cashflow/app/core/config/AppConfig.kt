/**
 * Konfigurasi aplikasi yang bersumber dari BuildConfig (APP_NAME dan API_BASE_URL).
 */
package com.cashflow.app.core.config

import com.cashflow.app.BuildConfig

object AppConfig {
    val APP_NAME: String = BuildConfig.APP_NAME
    val API_BASE_URL: String = BuildConfig.API_BASE_URL
    val CLOUD_AI_LABEL: String = "$APP_NAME Cloud AI"
}
