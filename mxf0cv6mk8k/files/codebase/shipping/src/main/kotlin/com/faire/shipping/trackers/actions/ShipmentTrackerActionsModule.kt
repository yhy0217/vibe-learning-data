package com.faire.shipping.trackers.actions

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.estimates.actions.GetGuaranteedShippingEstimatesRPCAction
import com.faire.shipping.estimates.actions.GetShippingEstimatesRPCAction
import com.faire.shipping.rates.actions.BuySwfRateRPCAction
import com.faire.shipping.rates.actions.GetSwfRatesForReportingRPCAction
import com.faire.shipping.rates.actions.GetSwfRatesRPCAction
import com.faire.shipping.rates.actions.GetSwfRatesUnfilteredRPCAction
import misk.web.WebActionModule

object ShipmentTrackerActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetShipmentTrackerRPCAction>())
        install(WebActionModule.create<GetOrCreateShipmentTrackerRPCAction>())
        install(WebActionModule.create<IsTestTrackingCodesRPCAction>())
        install(WebActionModule.create<CreateOrUpdateDbShipmentTrackerRPCAction>())
        install(WebActionModule.create<CreateOrUpdateShipmentTrackingValidityRPCAction>())
        install(WebActionModule.create<GetShippingEstimatesRPCAction>())
        install(WebActionModule.create<GetGuaranteedShippingEstimatesRPCAction>())
        install(WebActionModule.create<BuySwfRateRPCAction>())
        install(WebActionModule.create<GetSwfRatesRPCAction>())
        install(WebActionModule.create<GetSwfRatesUnfilteredRPCAction>())
        install(WebActionModule.create<GetSwfRatesForReportingRPCAction>())
    }
}
