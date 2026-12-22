package com.faire.catalogs.pricing_parity.brand_appeals.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.brand_appeals.service.LatestMsrpAppealDecisionService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.brand_appeals.GetLatestBrandAppealDecisionResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/** Returns the signed-in brand's latest MSRP appeal and its decision for the pricing dashboard's appeal cards. */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class GetLatestMsrpAppealDecisionAction @Inject constructor(
    private val latestMsrpAppealDecisionService: LatestMsrpAppealDecisionService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {

    @Get("/api/catalogs/pricing-appeals/msrp/latest")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.VIEW_BRAND_PRODUCTS])
    fun getLatestMsrpAppealDecision(): GetLatestBrandAppealDecisionResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken ?: throw forbidden()
        return GetLatestBrandAppealDecisionResponse(
            appeal = latestMsrpAppealDecisionService.getLatestAppealDecision(brandToken),
        )
    }
}
