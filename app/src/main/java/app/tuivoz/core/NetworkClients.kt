package app.tuivoz.core

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class NetworkClients {
    private val base = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val standard: OkHttpClient = base
    val image: OkHttpClient = base
    val preview: OkHttpClient = base
    val updater: OkHttpClient = base.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()
}
