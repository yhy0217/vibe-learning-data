package com.faire.carts.v2

import com.faire.core.context.SyntheticTrafficContext
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class AbandonedBrandCartNudgeTrafficChecker @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val syntheticTrafficContext: ActionScoped<SyntheticTrafficContext>,
) {
    fun isRetailerTraffic(sessionData: SessionData): Boolean {
        return !sessionData.isImpersonating &&
            actionScopedRequestInformation.getIfInScope()?.isPerfDarkReads != true &&
            syntheticTrafficContext.getIfInScope()?.value != true
    }
}
