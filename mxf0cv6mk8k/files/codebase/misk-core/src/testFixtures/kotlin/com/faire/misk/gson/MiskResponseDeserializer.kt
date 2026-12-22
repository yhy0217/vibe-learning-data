package com.faire.misk.gson

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.reflect.TypeToken
import misk.web.Response
import okhttp3.Headers
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type

/**
 * Misk's [Response] contains a lambda that's not deserializable by Gson automatically. Since we should only
 * be deserializing [Response]s in tests, we can use this deserializer to ignore the lambda.
 */
internal object MiskResponseDeserializer : JsonDeserializer<Response<*>> {

    override fun deserialize(json: JsonElement, typeOfT: Type, context: JsonDeserializationContext): Response<*> {
        val bodyType = (typeOfT as ParameterizedType).actualTypeArguments[0]
        val type = TypeToken.getParameterized(DeserializableResponse::class.java, bodyType).type
        return context.deserialize<DeserializableResponse<*>>(json, type).toMiskResponse()
    }

    /**
     * Parts of [Response] that are deserializable by Gson.
     */
    private data class DeserializableResponse<out T>(
        val body: T,
        val headers: Headers = Headers.headersOf(),
        val statusCode: Int = 200,
    ) {
        fun toMiskResponse(): Response<T> {
            return Response(body, headers, statusCode)
        }
    }
}
