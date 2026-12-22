package com.faire.misk.web.marshall

import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.scope.ActionScopedProviderModule
import misk.web.marshal.Marshaller.Companion.actualResponseType
import misk.web.marshal.Unmarshaller
import okhttp3.Headers
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okio.Buffer
import okio.BufferedSource
import kotlin.reflect.KType

internal object CsvUnmarshallerModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        multibind<Unmarshaller.Factory>().to<CsvUnmarshaller.Factory>()
    }
}

private class CsvUnmarshaller(
    private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
) : Unmarshaller {
    override fun unmarshal(requestHeaders: Headers, source: BufferedSource): Any? {
        val csvBuffer = Buffer()
        source.readAll(csvBuffer)

        actionScopedRequestHolder.get().request = csvBuffer
        return csvBuffer
    }

    @Singleton
    class Factory @Inject constructor(
        private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
    ) : Unmarshaller.Factory {
        override fun create(mediaType: MediaType, type: KType): Unmarshaller? {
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

            return CsvUnmarshaller(
                actionScopedRequestHolder = actionScopedRequestHolder,
            )
        }
    }
}
