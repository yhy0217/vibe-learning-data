package com.faire.carts.guaranteed_dtf

import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716
import com.faire.shipments.CoreShipmentSetting.GUARANTEED_DUTIES_TAXES_AND_FEES_ENABLED_251112
import com.faire.shipments.CoreUpfrontDtfSetting.ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910
import com.faire.shipments.CoreUpfrontDtfSetting.STREAMLINE_DTFS_ELIGIBLE_SHIP_TO_COUNTRIES
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.guaranteed_dtf.RetailerUpfrontDtfEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class CartsGuaranteedDtfEligibilityChecker @Inject constructor(
    private val cartRetailerLoader: CartRetailerLoader,
    private val coreInsiderMembershipStateService: CoreInsiderMembershipStateService,
    private val faireFundedGuaranteedShippingEligibilityChecker: FaireFundedGuaranteedShippingEligibilityChecker,
    private val settings: Settings,
) : RetailerUpfrontDtfEligibilityChecker {
    override fun isUpfrontDtfEnabledForRetailer(retailerToken: Token<RETAILER>): Boolean {
        return settings.get(retailerToken, GUARANTEED_DUTIES_TAXES_AND_FEES_ENABLED_251112)
    }

    override fun isRetailerEligibleForUpfrontDtf(
        retailerToken: Token<RETAILER>,
        forceUseStreamlinedRules: Boolean,
    ): Boolean {
        if (!settings.get(retailerToken, ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716)) {
            return false
        }

        if (!shouldUseStreamlinedRules(retailerToken, forceUseStreamlinedRules)) {
            val retailer = cartRetailerLoader.loadCartRetailer(retailerToken)
            val membershipState = coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(
                retailerToken = retailer.token,
                insiderMemberships = retailer.insiderMemberships,
            )

            // Retailer must not be an active Insider member
            if (membershipState == Retailer.InsiderMembershipState.ACTIVE) {
                return false
            }
        }

        return !faireFundedGuaranteedShippingEligibilityChecker.isUpmRetailer(retailerToken)
    }

    override fun isStreamlinedDtfEnabledForRetailer(retailerToken: Token<RETAILER>): Boolean {
        return settings.get(retailerToken, ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910)
    }

    override fun streamlinedEligibleShipToCountryCodes(): Set<String> {
        return settings.get(STREAMLINE_DTFS_ELIGIBLE_SHIP_TO_COUNTRIES)
    }
}
