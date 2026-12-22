package com.faire.shipping.fulfillment.endpoint

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.fulfillment.endpoint.shipbob.CreateShipbobFulfillmentCenterAdminAction
import misk.web.WebActionModule

internal object FulfillmentActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<CreateFulfillmentRequestRPCAction>())
        install(WebActionModule.create<CreateBatchedFulfillmentRequestRPCAction>())
        install(WebActionModule.create<CreateShipbobFulfillmentCenterAdminAction>())
        install(WebActionModule.create<FilterBrandsWithFulfillmentConfigEnabledRPCAction>())
        install(WebActionModule.create<GetInboundShipmentSummaryRPCAction>())
        install(WebActionModule.create<HasSubmittedInboundShipmentRPCAction>())
        install(WebActionModule.create<PauseInventorySyncRPCAction>())
        install(WebActionModule.create<ResumeInventorySyncRPCAction>())
        install(WebActionModule.create<ValidateFulfillmentRequestReadyRPCAction>())
        install(WebActionModule.create<DataSeederFulfillmentAction>())
        install(WebActionModule.create<FulfillmentSyncSettingsAdminAction>())
        install(WebActionModule.create<GetFaireSourceMinimumOrderAmountAction>())
        install(WebActionModule.create<GetDefaultInboundShipmentFulfillmentCenterAction>())
        install(WebActionModule.create<InboundShipmentsReadAction>())
        install(WebActionModule.create<InboundShipmentsDraftAction>())
        install(WebActionModule.create<UnlinkFulfillmentCredentialsAdminAction>())
    }
}
