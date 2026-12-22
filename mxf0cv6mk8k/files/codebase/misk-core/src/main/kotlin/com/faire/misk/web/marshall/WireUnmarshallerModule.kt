package com.faire.misk.web.marshall

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.squareup.wire.Message
import com.squareup.wire.ProtoAdapter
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
import okio.IOException
import kotlin.reflect.KType
import kotlin.reflect.jvm.javaType

private val logger = Logger.getLogger(ProductArea.AWS_INFRA)

internal object WireUnmarshallerModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        multibind<Unmarshaller.Factory>().to<WireUnmarshaller.Factory>()
    }
}

private class WireUnmarshaller(
    private val adapter: ProtoAdapter<Message<*, *>>,
    private val type: KType,
    private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
    private val settings: Settings,
) : Unmarshaller {
    override fun unmarshal(requestHeaders: Headers, source: BufferedSource): Any {
        try {
            val value = adapter.decode(source)

            actionScopedRequestHolder.get().request = value

            return value
        } catch (e: IOException) {
            logger.warn(e, "Unable to unmarshall PROTO")
            throw BadRequestException("Unable to unmarshall PROTO", e)
        }
    }

    @Singleton
    class Factory @Inject constructor(
        private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
        private val settings: Settings,
    ) : Unmarshaller.Factory {
        override fun create(mediaType: MediaType, type: KType): Unmarshaller? {
            if (mediaType.type != MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE.type ||
                mediaType.subtype != MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE.subtype
            ) {
                return null
            }

            @Suppress("UNCHECKED_CAST")
            return WireUnmarshaller(
                adapter = ProtoAdapter.get(type.javaType as Class<Message<*, *>>),
                type = type,
                actionScopedRequestHolder = actionScopedRequestHolder,
                settings = settings,
            )
        }
    }
}
