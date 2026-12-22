package com.faire.shipments.third_party_billing

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.THIRD_PARTY_BILLING_PROFILE
import com.faire.proto.shipping.ThirdPartyBillingProfile
import com.faire.proto.shipping.ThirdPartyBillingProfileState
import com.faire.shipments.ShipmentCarrier

interface ThirdPartyBillingProfileService {
    fun getThirdPartyBillingProfiles(brandToken: Token<BRAND>): List<ThirdPartyBillingProfile>

    fun createThirdPartyBillingProfile(
        brandToken: Token<BRAND>,
        shipmentCarrier: ShipmentCarrier,
        brandAccountNumber: String,
        thirdPartyBillingAccountNumber: String?,
    ): ThirdPartyBillingProfile

    fun updateThirdPartyBillingProfile(
        brandToken: Token<BRAND>,
        thirdPartyBillingProfileToken: Token<THIRD_PARTY_BILLING_PROFILE>,
        newState: ThirdPartyBillingProfileState,
    ): ThirdPartyBillingProfile

    fun deleteThirdPartyBillingProfile(
        brandToken: Token<BRAND>,
        thirdPartyBillingProfileToken: Token<THIRD_PARTY_BILLING_PROFILE>,
    )

    fun getActiveThirdPartyBillingProfiles(brandToken: Token<BRAND>): List<ThirdPartyBillingProfile>
}
