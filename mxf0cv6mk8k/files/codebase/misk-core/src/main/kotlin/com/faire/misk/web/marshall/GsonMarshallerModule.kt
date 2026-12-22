package com.faire.misk.web.marshall

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Redacted
import com.faire.misk.web.marshall.metrics.GsonMarshallerResponseBodySerializationMetric
import com.faire.misk.web.marshall.metrics.GsonMarshallerResponseBodySerializationMetric.Labels.PATH_PATTERN
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.scope.ActionScopedProviderModule
import misk.web.PathPattern
import misk.web.ResponseBody
import misk.web.marshal.Marshaller
import misk.web.mediatype.MediaTypes
import okhttp3.MediaType
import okio.BufferedSink
import java.io.OutputStreamWriter
import kotlin.reflect.KType

internal object GsonMarshallerModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        multibind<Marshaller.Factory>().to<GsonMarshaller.Factory>()
    }
}

@Singleton
private class GsonMarshaller<T> @Inject private constructor(
    @Redacted private val gson: Gson,
    private val actionScopedResponseHolder: ActionScoped<MarshallerResponseHolder>,
    private val actionScopedPathPattern: ActionScopedOptional<PathPattern>,
) : Marshaller<T> {
    override fun contentType(): MediaType = MediaTypes.APPLICATION_JSON_MEDIA_TYPE

    override fun responseBody(o: T): ResponseBody {
        actionScopedResponseHolder.get().response = o
        return object : ResponseBody {
            override fun writeTo(sink: BufferedSink) {
                GsonMarshallerResponseBodySerializationMetric.trackExecutionTime(
                    labels = listOf(
                        PATH_PATTERN withValue actionScopedPathPattern.getIfInScope()?.pattern,
                    ),
                ) {
                    // Wrap sink in an OutputStreamWriter but don't close it, that would close sink, the request's output stream.
                    val out = OutputStreamWriter(sink.outputStream())
                    gson.toJson(o, out)
                    out.flush()
                }
            }
        }
    }

    @Singleton
    class Factory @Inject constructor(
        private val gsonMarshaller: GsonMarshaller<Any>,
    ) : Marshaller.Factory {
        override fun create(mediaType: MediaType, type: KType): Marshaller<Any>? {
            if (mediaType.type != MediaTypes.APPLICATION_JSON_MEDIA_TYPE.type ||
                mediaType.subtype != MediaTypes.APPLICATION_JSON_MEDIA_TYPE.subtype
            ) {
                return null
            }

            return gsonMarshaller
        }
    }
}
