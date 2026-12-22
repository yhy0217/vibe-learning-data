package com.faire.misk.web.marshall

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import com.google.gson.JsonParseException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.scope.ActionScoped
import misk.scope.ActionScopedProviderModule
import misk.web.marshal.Unmarshaller
import misk.web.mediatype.MediaTypes
import okhttp3.Headers
import okhttp3.MediaType
import okio.BufferedSource
import java.io.InputStreamReader
import kotlin.reflect.KType
import kotlin.reflect.jvm.javaType

private val logger = Logger.getLogger(ProductArea.AWS_INFRA)

internal object GsonUnmarshallerModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        multibind<Unmarshaller.Factory>().to<GsonUnmarshaller.Factory>()
    }
}

private class GsonUnmarshaller(
    private val gson: Gson,
    private val type: KType,
    private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
) : Unmarshaller {
    override fun unmarshal(requestHeaders: Headers, source: BufferedSource): Any? {
        try {
            val value: Any? = gson.fromJson(InputStreamReader(source.inputStream()), type.javaType)
            actionScopedRequestHolder.get().request = value
            if (!type.isMarkedNullable && value == null) {
                throw BadRequestException()
            }

            return value
        } catch (e: JsonParseException) {
            logger.warn(e, "Unable to unmarshall JSON")
            throw BadRequestException("Unable to unmarshall JSON", e)
        }
    }

    @Singleton
    class Factory @Inject constructor(
        private val gson: Gson,
        private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
    ) : Unmarshaller.Factory {
        override fun create(mediaType: MediaType, type: KType): Unmarshaller? {
            if (mediaType.type != MediaTypes.APPLICATION_JSON_MEDIA_TYPE.type ||
                mediaType.subtype != MediaTypes.APPLICATION_JSON_MEDIA_TYPE.subtype
            ) {
                return null
            }

            return GsonUnmarshaller(
                gson,
                type,
                actionScopedRequestHolder,
            )
        }
    }
}
