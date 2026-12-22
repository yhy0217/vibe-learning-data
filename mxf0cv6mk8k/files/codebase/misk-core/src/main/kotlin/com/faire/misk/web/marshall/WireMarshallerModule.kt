package com.faire.misk.web.marshall

import com.faire.core.http.InternalServicesUtils
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.wire.WireFilterExecutor
import com.squareup.wire.Message
import com.squareup.wire.ProtoAdapter
import io.opentracing.Tracer
import io.opentracing.noop.NoopTracerFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.scope.ActionScopedProviderModule
import misk.web.ResponseBody
import misk.web.marshal.Marshaller
import misk.web.mediatype.MediaTypes
import okhttp3.MediaType
import okio.BufferedSink
import java.lang.reflect.Type
import kotlin.reflect.KType

internal object WireMarshallerModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        multibind<Marshaller.Factory>().to<WireMarshaller.Factory>()
    }
}

private class WireMarshaller<T : Message<T, *>>(
    private val adapter: ProtoAdapter<T>,
    private val actionScopedResponseHolder: ActionScoped<MarshallerResponseHolder>,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val synchronousWireFilterExecutor: WireFilterExecutor,
    private val tracer: Tracer,
) : Marshaller<T> {
    override fun contentType(): MediaType = MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE

    override fun responseBody(o: T): ResponseBody {
        actionScopedResponseHolder.get().response = o
        return object : ResponseBody {
            override fun writeTo(sink: BufferedSink) {
                val filteredMessage: T = if (isExternalRequest()) {
                    synchronousWireFilterExecutor.filterMessage(
                        message = o,
                        tracer = tracer,
                    )
                } else {
                    o
                }
                adapter.encode(sink, filteredMessage)
            }

            private fun isExternalRequest(): Boolean {
                val requestInformation = actionScopedRequestInformation.getIfInScope()
                return requestInformation == null ||
                    InternalServicesUtils.getCallingServiceName(requestInformation).isNullOrEmpty()
            }
        }
    }

    @Singleton
    class Factory @Inject constructor(
        private val actionScopedResponseHolder: ActionScoped<MarshallerResponseHolder>,
        private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
        private val synchronousWireFilterExecutor: WireFilterExecutor,
    ) : Marshaller.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun create(mediaType: MediaType, type: KType): Marshaller<Any>? {
            if (mediaType.type != MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE.type ||
                mediaType.subtype != MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE.subtype
            ) {
                return null
            }
            val responseType = Marshaller.actualResponseType(type)

            return WireMarshaller(
                adapter = responseType.getAdapter(),
                actionScopedResponseHolder = actionScopedResponseHolder,
                actionScopedRequestInformation = actionScopedRequestInformation,
                synchronousWireFilterExecutor = synchronousWireFilterExecutor,
                tracer = NoopTracerFactory.create(),
            ) as Marshaller<Any>
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun <T : Message<T, *>> Type.getAdapter(): ProtoAdapter<T> = ProtoAdapter.get(this as Class<T>)
