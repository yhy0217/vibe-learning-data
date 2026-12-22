package com.faire.misk

import com.faire.common.applyIfNotNull
import com.faire.core.http.InternalServicesUtils
import com.faire.core.session.SessionData
import com.faire.misk.authentication.SsoUserAuthenticator
import com.google.gson.Gson
import com.squareup.wire.GrpcClient
import jakarta.inject.Inject
import misk.web.jetty.JettyService
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import kotlin.reflect.KClass

class TestEndpointInvoker @Inject constructor() {

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    lateinit var gson: Gson

    inline fun <reified TResponse : Any> get(
        path: String,
        sessionHeaderValue: String? = SessionData.ROBOT_SESSION_ACCESS_TOKEN,
        headers: Headers = Headers.headersOf(),
        queries: Map<String, String?> = mapOf(),
        user: String? = null,
        service: String? = null,
    ): TResponse? = get(
        path = path,
        responseType = TResponse::class,
        sessionHeaderValue = sessionHeaderValue,
        headers = headers,
        queries = queries,
        user = user,
        service = service,
    )

    fun <TResponse : Any> get(
        path: String,
        responseType: KClass<TResponse>,
        sessionHeaderValue: String?,
        headers: Headers,
        queries: Map<String, String?>,
        user: String?,
        service: String?,
    ): TResponse? {
        val response = get(
            path = path,
            sessionHeaderValue = sessionHeaderValue,
            headers = headers,
            queries = queries,
            user = user,
            service = service,
        )

        if (!response.isSuccessful) {
            throw FailedRequestException(response.code)
        }

        return response.body.toObject(responseType)
    }

    fun get(
        path: String,
        sessionHeaderValue: String? = SessionData.ROBOT_SESSION_ACCESS_TOKEN,
        headers: Headers = Headers.headersOf(),
        queries: Map<String, String?> = mapOf(),
        user: String? = null,
        service: String? = null,
    ): Response {
        return invoke(
            path = path,
            method = "GET",
            sessionHeaderValue = sessionHeaderValue,
            headers = headers,
            queries = queries,
            user = user,
            service = service,
        )
    }

    inline fun <reified TResponse : Any> post(
        path: String,
        request: Any? = null,
        sessionHeaderValue: String? = SessionData.ROBOT_SESSION_ACCESS_TOKEN,
        headers: Headers = Headers.headersOf(),
        queries: Map<String, String?> = mapOf(),
        user: String? = null,
        service: String? = null,
    ): TResponse? = post(
        path = path,
        responseType = TResponse::class,
        request = request,
        sessionHeaderValue = sessionHeaderValue,
        headers = headers,
        queries = queries,
        user = user,
        service = service,
    )

    fun <TResponse : Any> post(
        path: String,
        responseType: KClass<TResponse>,
        request: Any?,
        sessionHeaderValue: String?,
        headers: Headers,
        queries: Map<String, String?>,
        user: String?,
        service: String?,
    ): TResponse? {
        val response = post(
            path = path,
            request = request,
            sessionHeaderValue = sessionHeaderValue,
            headers = headers,
            queries = queries,
            user = user,
            service = service,
        )

        if (!response.isSuccessful) {
            throw FailedRequestException(response.code)
        }

        return response.body.toObject(responseType)
    }

    fun post(
        path: String,
        request: Any? = null,
        sessionHeaderValue: String? = SessionData.ROBOT_SESSION_ACCESS_TOKEN,
        headers: Headers = Headers.headersOf(),
        queries: Map<String, String?> = mapOf(),
        user: String? = null,
        service: String? = null,
    ): Response {
        return invoke(
            path = path,
            method = "POST",
            requestBody = request?.toRequestBody(),
            sessionHeaderValue = sessionHeaderValue,
            headers = headers,
            queries = queries,
            user = user,
            service = service,
        )
    }

    inline fun<reified TResponse : Any> put(
        path: String,
        request: Any? = null,
        sessionHeaderValue: String? = SessionData.ROBOT_SESSION_ACCESS_TOKEN,
        headers: Headers = Headers.headersOf(),
        queries: Map<String, String?> = mapOf(),
        user: String? = null,
        service: String? = null,
    ): TResponse? = put(
        path = path,
        responseType = TResponse::class,
        request = request,
        sessionHeaderValue = sessionHeaderValue,
        headers = headers,
        queries = queries,
        user = user,
        service = service,
    )

    fun <TResponse : Any> put(
        path: String,
        responseType: KClass<TResponse>,
        request: Any?,
        sessionHeaderValue: String?,
        headers: Headers,
        queries: Map<String, String?>,
        user: String?,
        service: String?,
    ): TResponse? {
        val response = put(
            path = path,
            request = request,
            sessionHeaderValue = sessionHeaderValue,
            headers = headers,
            queries = queries,
            user = user,
            service = service,
        )

        if (!response.isSuccessful) {
            throw FailedRequestException(response.code)
        }

        return response.body.toObject(responseType)
    }

    fun put(
        path: String,
        request: Any? = null,
        sessionHeaderValue: String? = SessionData.ROBOT_SESSION_ACCESS_TOKEN,
        headers: Headers = Headers.headersOf(),
        queries: Map<String, String?> = mapOf(),
        user: String? = null,
        service: String? = null,
    ): Response {
        return invoke(
            path = path,
            method = "PUT",
            requestBody = request?.toRequestBody(),
            sessionHeaderValue = sessionHeaderValue,
            headers = headers,
            queries = queries,
            user = user,
            service = service,
        )
    }

    inline fun<reified TResponse : Any> delete(
        path: String,
        request: Any? = null,
        sessionHeaderValue: String? = SessionData.ROBOT_SESSION_ACCESS_TOKEN,
        headers: Headers = Headers.headersOf(),
        queries: Map<String, String?> = mapOf(),
        user: String? = null,
        service: String? = null,
    ): TResponse? = delete(
        path = path,
        responseType = TResponse::class,
        request = request,
        sessionHeaderValue = sessionHeaderValue,
        headers = headers,
        queries = queries,
        user = user,
        service = service,
    )

    fun <TResponse : Any> delete(
        path: String,
        responseType: KClass<TResponse>,
        request: Any?,
        sessionHeaderValue: String?,
        headers: Headers,
        queries: Map<String, String?>,
        user: String?,
        service: String?,
    ): TResponse? {
        val response = delete(
            path = path,
            request = request,
            sessionHeaderValue = sessionHeaderValue,
            headers = headers,
            queries = queries,
            user = user,
            service = service,
        )

        if (!response.isSuccessful) {
            throw FailedRequestException(response.code)
        }

        return response.body.toObject(responseType)
    }

    fun delete(
        path: String,
        request: Any? = null,
        sessionHeaderValue: String? = SessionData.ROBOT_SESSION_ACCESS_TOKEN,
        headers: Headers = Headers.headersOf(),
        queries: Map<String, String?> = mapOf(),
        user: String? = null,
        service: String? = null,
    ): Response {
        return invoke(
            path = path,
            method = "DELETE",
            requestBody = request?.toRequestBody(),
            sessionHeaderValue = sessionHeaderValue,
            headers = headers,
            queries = queries,
            user = user,
            service = service,
        )
    }

    fun invoke(
        path: String,
        sessionHeaderValue: String? = SessionData.ROBOT_SESSION_ACCESS_TOKEN,
        headers: Headers = Headers.headersOf(),
        queries: Map<String, String?> = mapOf(),
        user: String? = null,
        service: String? = null,
        method: String = "GET",
        requestBody: RequestBody? = null,
        okHttpClient: OkHttpClient = httpClient,
        nonAsciiHeaders: Headers = Headers.headersOf(),
    ): Response {
        val url = jettyService.httpServerUrl.newBuilder().encodedPath(path)

        for ((name, value) in queries) {
            url.addQueryParameter(name, value)
        }

        val request = okhttp3.Request.Builder()
            .url(url.build())
            .method(method, requestBody)
            .applyIfNotNull(user) { addHeader(SsoUserAuthenticator.USER_HEADER, it) }
            .applyIfNotNull(user) { addHeader(SsoUserAuthenticator.EMAIL_HEADER, it) }
            .applyIfNotNull(service) { addHeader(InternalServicesUtils.SERVICE_HEADER, it) }
            .applyIfNotNull(sessionHeaderValue) { addHeader(SessionData.WEB_REQUEST_SESSION_HEADER, it) }

        for ((name, value) in headers) {
            request.addHeader(name, value)
        }

        for ((name, value) in nonAsciiHeaders) {
            request.headers(Headers.Builder().addUnsafeNonAscii(name, value).build())
        }

        return okHttpClient.newCall(request.build()).execute()
    }

    private fun Any.toRequestBody(): RequestBody {
        val json = gson.toJson(this)
        return json.toRequestBody("application/json".toMediaType())
    }

    private fun <T : Any> ResponseBody.toObject(type: KClass<T>): T? = gson.fromJson(this.string(), type.java)

    fun buildGrpcClient(): GrpcClient = GrpcClient.Builder()
        .client(httpClient)
        .baseUrl(jettyService.httpServerUrl)
        .build()

    class FailedRequestException(errorCode: Int) :
        Exception("Failed executing request. Expected 2xx response but got $errorCode instead")
}

private val httpClient = OkHttpClient()
