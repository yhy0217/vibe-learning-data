package com.faire.misk.web.marshall

import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.scope.ActionScopedProviderModule
import misk.web.Response
import misk.web.ResponseBody
import misk.web.marshal.Marshaller
import misk.web.marshal.Marshaller.Companion.actualResponseType
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okio.Buffer
import okio.BufferedSink
import kotlin.reflect.KType

internal object CsvMarshallerModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        multibind<Marshaller.Factory>().to<CsvMarshaller.Factory>()
    }
}

private class CsvMarshaller<T> private constructor(
    private val actionScopedResponseHolder: ActionScoped<MarshallerResponseHolder>,
) : Marshaller<T> {
    override fun contentType(): MediaType = ExtraMediaTypes.TEXT_CSV.toMediaType()

    override fun responseBody(o: T): ResponseBody {
        actionScopedResponseHolder.get().response = o
        return object : ResponseBody {
            override fun writeTo(sink: BufferedSink) {
                when (o) {
                    null -> return
                    is Response<*> -> sink.writeAll(o.body as Buffer)
                    is Buffer -> sink.writeAll(o)
                    else -> throw IllegalArgumentException(
                        "Unsupported response type: ${o.javaClass.name}: " +
                            "consider extending CsvMarshaller to support it",
                    )
                }
            }
        }
    }

    @Singleton
    class Factory @Inject constructor(
        private val actionScopedResponseHolder: ActionScoped<MarshallerResponseHolder>,
    ) : Marshaller.Factory {
        override fun create(mediaType: MediaType, type: KType): Marshaller<Any>? {
            if (mediaType.type != ExtraMediaTypes.TEXT_CSV.toMediaType().type ||
                mediaType.subtype != ExtraMediaTypes.TEXT_CSV.toMediaType().subtype
            ) {
                return null
            }

            val responseType = actualResponseType(type)
            val bufferType = Buffer::class.java

            // currently only implemented for okio.Buffer
            if (responseType != bufferType) {
                return null
            }

            return CsvMarshaller(actionScopedResponseHolder)
        }
    }
}
