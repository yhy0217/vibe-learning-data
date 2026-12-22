package com.faire.layout.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.faire_pay.FairePaySetupCompleteLayoutFetcher
import com.faire.payments.FairePaySetting.REDUCE_FAIRE_PAY_ENROLLMENT_DEAD_ENDS_260923
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FAIRE_PAY)
@OpenForTesting
internal class GetLayoutV3FairePaySetupCompleteAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val fairePaySetupCompleteLayoutFetcher: FairePaySetupCompleteLayoutFetcher,
) : WebAction {
    @Get("/api/v3/layout/faire-pay/setup-complete")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.NORMAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    fun apiFairePaySetupCompleteSDUI(): ViewLayout {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: throw unauthorized()
        if (!settings.get(retailerSessionData.retailerToken, REDUCE_FAIRE_PAY_ENROLLMENT_DEAD_ENDS_260923)) throw notFound()

        return fairePaySetupCompleteLayoutFetcher.getPage(retailerToken = retailerSessionData.retailerToken)
    }
}
