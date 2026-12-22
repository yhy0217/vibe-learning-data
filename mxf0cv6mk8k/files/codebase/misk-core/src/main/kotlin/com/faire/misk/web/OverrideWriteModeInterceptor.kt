package com.faire.misk.web

import com.faire.core.context.WriteModeHelper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.webserver.OverrideWriteMode
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import kotlin.reflect.full.findAnnotation

/**
 * Interceptor that overrides the write mode for API endpoints annotated with @OverrideWriteMode.
 *
 * This interceptor reads the @OverrideWriteMode annotation from the current endpoint's Action
 * and temporarily sets the action-scoped OverrideWriteMode for the duration of the request.
 * This allows specific endpoints to override the session's write mode without affecting other
 * API calls.
 */
@TagProductArea(ProductArea.WRITE_MODE_ENFORCEMENT)
internal class OverrideWriteModeInterceptor private constructor(
    private val overrideWriteMode: WriteMode?,
    private val writeModeHelper: WriteModeHelper,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        if (overrideWriteMode != null) {
            when (overrideWriteMode) {
                WriteMode.WRITE_MODE_RO -> writeModeHelper.runWithReadOnlyMode { chain.proceed(chain.httpCall) }
                WriteMode.WRITE_MODE_RW -> writeModeHelper.runWithReadWriteMode { chain.proceed(chain.httpCall) }
                WriteMode.WRITE_MODE_UNKNOWN -> chain.proceed(chain.httpCall)
            }
        } else {
            chain.proceed(chain.httpCall)
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val writeModeHelper: WriteModeHelper,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor {
            val annotation = action.function.findAnnotation<OverrideWriteMode>()
            return OverrideWriteModeInterceptor(annotation?.writeMode, writeModeHelper)
        }
    }
}
