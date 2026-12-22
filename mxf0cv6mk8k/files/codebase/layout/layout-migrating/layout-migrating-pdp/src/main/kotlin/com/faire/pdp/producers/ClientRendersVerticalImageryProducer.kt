package com.faire.pdp.producers

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class ClientRendersVerticalImageryProducer @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
) : Producer {
    @Produces
    @ClientRendersVerticalImagery
    fun produces(sessionData: SessionData): Boolean = ClientVerticalImageryResolver.rendersVerticalImagery(
        requestInformation = actionScopedRequestInformation.getIfInScope(),
        sessionData = sessionData,
        settings = settings,
    )
}
