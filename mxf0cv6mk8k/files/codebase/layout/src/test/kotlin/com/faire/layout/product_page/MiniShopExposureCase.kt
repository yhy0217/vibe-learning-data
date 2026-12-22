package com.faire.layout.product_page

internal enum class MiniShopExposureCase(val treatment: BuyModePdpTreatment, val exposed: Boolean) {
    INELIGIBLE(BuyModePdpTreatment.Ineligible, false),
    CONTROL(BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand), true),
    KNOWN(BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand), true),
    UNKNOWN(BuyModePdpTreatment.Treatment(BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED)), false),
}
