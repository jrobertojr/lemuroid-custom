package com.swordfish.lemuroid.app.shared.network

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared base [OkHttpClient] so all subsystems (Retrofit, Coil, Locadora, Wikipedia metadata,
 * and release updater) reuse a single ConnectionPool and Dispatcher thread pool via [newBuilder].
 */
object SharedHttpClient {
    val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(1, TimeUnit.MINUTES)
            .readTimeout(1, TimeUnit.MINUTES)
            .build()
    }

    fun newBuilder(): OkHttpClient.Builder = base.newBuilder()
}
