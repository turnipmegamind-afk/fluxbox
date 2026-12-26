package com.fluxbox.app.data

import com.fluxbox.app.core.HttpCall
import com.fluxbox.app.core.HttpResponse
import com.fluxbox.app.core.HttpTransport
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

class OkHttpTransport(
    private val client: OkHttpClient = defaultClient(),
) : HttpTransport {

    override fun newCall(url: String, headers: Map<String, String>): HttpCall {
        val request = try {
            val builder = Request.Builder().url(url)
                // Tanpa gzip transparan, supaya offset byte sama dengan file asli.
                .header("Accept-Encoding", "identity")
                .header("User-Agent", DEFAULT_USER_AGENT)
            headers.forEach { (name, value) -> builder.header(name, value) }
            builder.build().let { it.newBuilder().tag(HttpUrl::class.java, it.url).build() }
        } catch (e: IllegalArgumentException) {
            return object : HttpCall {
                override fun execute(): HttpResponse = throw IOException("Tautan atau header tidak valid", e)
                override fun cancel() = Unit
            }
        }
        val call = client.newCall(request)
        return object : HttpCall {
            override fun execute(): HttpResponse {
                val response = call.execute()
                val body = response.body ?: run {
                    response.close()
                    throw IOException("Respons kosong")
                }
                return HttpResponse(
                    code = response.code,
                    finalUrl = response.request.url.toString(),
                    body = body.byteStream(),
                    headerLookup = { response.header(it) },
                    // Membatalkan dulu agar sisa isi tidak dikuras saat ditutup.
                    onClose = { call.cancel(); response.close() },
                )
            }

            override fun cancel() = call.cancel()
        }
    }

    companion object {
        const val DEFAULT_USER_AGENT = "Fluxbox/1.0"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            // HTTP/2 menumpuk semua segmen di satu koneksi TCP.
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val origin = request.tag(HttpUrl::class.java)
                // Cookie milik host asal tidak boleh bocor lewat redirect atau turun ke http.
                val insecure = origin != null && (
                    origin.host != request.url.host ||
                        (origin.scheme == "https" && request.url.scheme != "https")
                    )
                val safe = if (insecure) {
                    request.newBuilder().removeHeader("Cookie").removeHeader("Authorization").build()
                } else request
                chain.proceed(safe)
            }
            .build()
    }
}
