package com.faire.layout.users

import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.layout.actions.seo.BotCaptureAction
import com.faire.layout.seo.CaptureBotTrafficRequest
import com.faire.layout.seo.CaptureBotTrafficResponse
import com.faire.misk.testers.BaseServiceTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope

@Singleton
internal class WebProxyVisitorServiceTester @Inject constructor(
    override val actionScope: ActionScope,
    override val sessionDataProvider: TestSessionDataProvider,
    override val requestInformationProvider: TestActionScopedRequestInformationProvider,
    override val interceptorChainEmulator: InterceptorChainEmulator,
    override val webActionResponseMarshaller: WebActionResponseMarshaller,
    botCaptureAction: BotCaptureAction,
) : BaseServiceTester() {
    override val serviceName: String = "web-proxy-visitor"

    private val botCaptureAction = wrapAuthenticated(botCaptureAction)

    fun captureBotTraffic(request: CaptureBotTrafficRequest): CaptureBotTrafficResponse {
        return botCaptureAction.captureBotTraffic(request)
    }
}
