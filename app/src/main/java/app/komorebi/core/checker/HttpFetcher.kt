package app.komorebi.core.checker

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume

/** §10.3: json/rss resolve over plain OkHttp — no WebView involved. */
fun interface HttpFetcher {
    suspend fun fetch(url: String): String
}

class OkHttpFetcher(private val client: OkHttpClient) : HttpFetcher {

    override suspend fun fetch(url: String): String {
        val request = Request.Builder().url(url).build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: java.io.IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWith(Result.failure(e))
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use {
                            val body = it.body.string()
                            if (continuation.isActive) {
                                continuation.resume(body)
                            }
                        }
                    }
                },
            )
        }
    }
}
