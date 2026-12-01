package com.spongycode.jamwave.data

import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.util.concurrent.TimeUnit

/**
 * OkHttp-backed Downloader implementation required by NewPipeExtractor.
 */
class OkHttpDownloader private constructor(
    val httpClient: OkHttpClient,
) : Downloader() {

    override fun execute(request: Request): Response {
        val headersBuilder = Headers.Builder()
        var hasUserAgent = false
        for ((key, values) in request.headers()) {
            if (key.equals("User-Agent", ignoreCase = true)) {
                hasUserAgent = true
            }
            for (value in values) {
                headersBuilder.add(key, value)
            }
        }
        if (!hasUserAgent) {
            headersBuilder.add("User-Agent", DEFAULT_USER_AGENT)
        }

        val dataToSend = request.dataToSend()
        val body = dataToSend?.toRequestBody(null, 0, dataToSend.size)

        val okRequest = okhttp3.Request.Builder()
            .url(request.url())
            .headers(headersBuilder.build())
            .method(request.httpMethod(), body)
            .build()

        httpClient.newCall(okRequest).execute().use { res ->
            if (res.code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested", request.url())
            }
            val bodyString = res.body?.string() ?: ""
            return Response(
                res.code,
                res.message,
                res.headers.toMultimap(),
                bodyString,
                res.request.url.toString(),
            )
        }
    }

    companion object {
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()
        }

        val instance: OkHttpDownloader by lazy {
            OkHttpDownloader(sharedHttpClient)
        }
    }
}
