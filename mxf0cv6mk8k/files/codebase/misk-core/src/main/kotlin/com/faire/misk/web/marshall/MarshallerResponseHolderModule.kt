package com.faire.misk.web.marshall

import com.faire.core.inject.typeLiteral
import com.faire.misk.logging.StatusCodes
import misk.scope.ActionScopedProviderModule

internal object MarshallerResponseHolderModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        bindProvider(typeLiteral<MarshallerResponseHolder>()) { MarshallerResponseHolder(null, null) }
        bindProvider(typeLiteral<RequestHolder>()) { RequestHolder(null) }
    }
}

internal data class MarshallerResponseHolder(
    var response: Any?,
    var exceptionalStatusCodes: StatusCodes?,
)

internal data class RequestHolder(
    var request: Any?,
)
