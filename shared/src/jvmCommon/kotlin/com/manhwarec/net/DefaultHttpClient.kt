package com.manhwarec.net

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout

/** The HTTP client the PC and the phone use: OkHttp, non-2xx answers returned (not thrown), generous timeouts. */
fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
    expectSuccess = false
    install(HttpTimeout) { requestTimeoutMillis = 90_000; connectTimeoutMillis = 30_000 }
}
