package com.faire.misk.testers

import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.ResponseBody
import misk.web.interceptors.ResponseBodyMarshallerFactory
import misk.web.marshal.Marshaller
import misk.web.marshal.Unmarshaller
import misk.web.mediatype.MediaTypes
import okhttp3.Headers
import okhttp3.MediaType
import okio.Buffer
import kotlin.LazyThreadSafetyMode.NONE
import kotlin.reflect.KType

@Singleton
class WebActionResponseMarshaller @Inject internal constructor(
    private val marshallers: Set<Marshaller.Factory>,
    private val unmarshallers: Set<Unmarshaller.Factory>,
    private val responseBodyMarshallerFactory: ResponseBodyMarshallerFactory,
) {
    fun <T : Any> marshalAndUnmarshal(
        o: T,
        headers: Headers,
        action: Action?,
        type: KType,
        overrideContentType: MediaType? = null,
    ): T {
        // Streaming APIs don't have a return type
        if (o is Unit) return o
        // skip marshalling and unmarshalling process if the response is already a Response<ResponseBody>
        if (Marshaller.actualResponseType(type) == ResponseBody::class.java) {
            return o
        }

        val gsonMarshaller by lazy(NONE) {
            marshallers.firstNotNullOf { it.create(MediaTypes.APPLICATION_JSON_MEDIA_TYPE, type) }
        }

        val overrideContentType = overrideContentType
            ?: action?.responseContentType?.let {
                // Force using the WireMarshaller and WireUnmarshaller on GRPC endpoints
                if (it == MediaTypes.APPLICATION_GRPC_MEDIA_TYPE) MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE else null
            }

        val marshaller = overrideContentType
            ?.let { contentType -> marshallers.firstNotNullOf { it.create(contentType, type) } }
            ?: action?.responseContentType?.let { responseBodyMarshallerFactory.create(action) }
            ?: gsonMarshaller

        val marshalled = marshaller.responseBody(o)
        val buffer = Buffer()
        marshalled.writeTo(buffer)

        val gsonUnmarshaller by lazy(NONE) {
            unmarshallers.firstNotNullOf { it.create(MediaTypes.APPLICATION_JSON_MEDIA_TYPE, type) }
        }
        val unmarshaller = overrideContentType
            ?.let { contentType -> unmarshallers.firstNotNullOf { it.create(contentType, type) } }
            ?: action?.responseContentType?.let { contentType ->
                unmarshallers.firstNotNullOf { it.create(contentType, type) }
            }
            ?: gsonUnmarshaller

        @Suppress("UNCHECKED_CAST")
        return unmarshaller.unmarshal(headers, buffer) as T
    }
}
