package com.faire.misk.web

import com.faire.api.ApiException.Companion.preconditionFailed
import com.faire.common.applyIfNotNull
import com.faire.core.misk.inject.KAbstractModule
import com.faire.webserver.url_mapping.UrlBinding
import com.squareup.wire.GrpcCall
import com.squareup.wire.GrpcClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.DispatchMechanism
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.jetty.JettyService
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.lang.reflect.Method
import java.time.Duration
import java.util.Optional
import javax.ws.rs.core.MediaType
import kotlin.reflect.full.createInstance

/**
 * Allows service tests to validate that misk WebAction handlers are correctly set up and installed.
 *
 * You must set up your test by installing [WebActionHandlerTester.Module] in order to use.
 */
@Singleton
class WebActionHandlerTester @Inject internal constructor(
    private val jettyService: JettyService,
    private val webActionCallTracker: WebActionCallTracker,
) {
    private val httpClient: OkHttpClient by lazy {
        check(Module.installed) { "Need to install WebActionHandlerTester.Module" }
        // The default 10s read timeout is occasionally too short when the CI host is under heavy
        // load and the in-process JettyService's threads get starved, causing a flaky
        // SocketTimeoutException even though the loopback request itself is trivial.
        OkHttpClient().newBuilder()
            .callTimeout(Duration.ofMinutes(2))
            .readTimeout(Duration.ofMinutes(2))
            .build()
    }

    fun handlerFor(
        method: String,
        path: String,
        headers: Headers? = null,
        mediaType: String? = null,
    ): Method {
        val url = jettyService.httpServerUrl.newBuilder().encodedPath(path)

        val body = if (method in setOf("POST", "PUT", "PATCH")) {
            when (mediaType) {
                MediaType.MULTIPART_FORM_DATA -> {
                    MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("empty", "")
                        .build()
                }
                else -> "{}".toRequestBody("application/json".toMediaType())
            }
        } else {
            null
        }

        val request = Request.Builder()
            .url(url.build())
            .applyIfNotNull(headers) { headers(it) }
            .method(method, body)

        val response = httpClient.newCall(request.build()).execute()
        response.close()
        assertThat(response.code).isEqualTo(412) // "Preconditions failed" from our interceptor.

        val lastCall = webActionCallTracker.lastCall()
        assertThat(lastCall.dispatchMechanism.method).isEqualTo(method)
        return lastCall.handler
    }

    fun buildGrpcClient(): GrpcClient {
        return GrpcClient.Builder()
            .client(httpClient)
            .baseUrl(jettyService.httpServerUrl)
            .build()
    }

    inline fun <reified S : Any, T : Any> handlerFor(grpcCall: GrpcCall<S, T>): Method {
        val request = S::class.createInstance()
        return handlerFor(grpcCall, request)
    }

    fun <S : Any, T : Any> handlerFor(grpcCall: GrpcCall<S, T>, request: S): Method {
        assertThrows<IOException> {
            grpcCall.executeBlocking(request)
        }

        val lastCall = webActionCallTracker.lastCall()
        assertThat(lastCall.dispatchMechanism).isEqualTo(DispatchMechanism.GRPC)
        return lastCall.handler
    }

    @Singleton
    private class InterceptorFactory @Inject constructor(
        private val webActionCallTracker: WebActionCallTracker,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor {
            return object : NetworkInterceptor {
                override fun intercept(chain: NetworkChain) {
                    webActionCallTracker.add(chain)
                    throw preconditionFailed("stop propagation")
                }
            }
        }
    }

    object Module : KAbstractModule() {
        internal var installed = false
            private set

        override fun configure() {
            installed = true
            multibind<NetworkInterceptor.Factory>().to<InterceptorFactory>()
        }
    }

    @Singleton
    internal class WebActionCallTracker @Inject constructor(
        private val optionalUrlBinding: ActionScoped<Optional<UrlBinding>>,
    ) {
        private val webActionCalls = mutableListOf<WebActionCall>()

        fun add(chain: NetworkChain) {
            webActionCalls.add(
                WebActionCall(
                    handler = optionalUrlBinding.get().get().method,
                    dispatchMechanism = chain.action.dispatchMechanism,
                ),
            )
        }

        fun lastCall(): WebActionCall {
            if (webActionCalls.isEmpty()) {
                throw AssertionError("No WebAction calls were made")
            }

            return webActionCalls.last()
        }

        data class WebActionCall(
            val handler: Method,
            val dispatchMechanism: DispatchMechanism,
        )
    }
}
