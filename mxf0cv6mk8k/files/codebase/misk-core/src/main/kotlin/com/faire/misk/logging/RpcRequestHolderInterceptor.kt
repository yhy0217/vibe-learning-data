package com.faire.misk.logging

import com.faire.misk.web.marshall.RequestHolder
import com.squareup.wire.MessageSink
import com.squareup.wire.MessageSource
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.scope.ActionScoped
import misk.web.DispatchMechanism
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import kotlin.reflect.jvm.javaType

/**
 * Ensures the request bodies are populated in to the [RequestHolder] for GRPC requests.
 */
internal class RpcRequestHolderInterceptor internal constructor(
    private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
) : ApplicationInterceptor {

    override fun intercept(chain: Chain): Any {
        // The first arg is the instance of the class being called, the last arg has the request body
        actionScopedRequestHolder.get().request = chain.args.last()
        return chain.proceed(chain.args)
    }

    /**
     * Factory for an RpcRequestHolderInterceptor.
     */
    @Singleton
    internal class Factory @Inject internal constructor(
        private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
    ) : ApplicationInterceptor.Factory {
        override fun create(action: Action): ApplicationInterceptor? {
            if (action.dispatchMechanism != DispatchMechanism.GRPC) return null
            // Exclude streaming RPCs — only intercept unary gRPC.
            // Server/bidi streaming has 2 parameters; client streaming has 1 stream-typed parameter.
            if (action.parameters.size != 1) return null
            val paramType = action.parameters[0].type.javaType
            if (paramType is ParameterizedType && paramType.rawType in STREAM_TYPES) return null
            return RpcRequestHolderInterceptor(actionScopedRequestHolder)
        }
    }
}

private val STREAM_TYPES: Set<Type> = setOf(
    MessageSource::class.java,
    MessageSink::class.java,
    SendChannel::class.java,
    ReceiveChannel::class.java,
)
