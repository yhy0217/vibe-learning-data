package com.faire.carts.guaranteed_dtf

import com.faire.carts.CartRetailerFixture
import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Retailer.InsiderMembershipState.ACTIVE
import com.faire.proto.data.Retailer.InsiderMembershipState.NOT_ELIGIBLE
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716
import com.faire.shipments.CoreShipmentSetting.GUARANTEED_DUTIES_TAXES_AND_FEES_ENABLED_251112
import com.faire.shipments.CoreUpfrontDtfSetting.ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class CartsGuaranteedDtfEligibilityCheckerTest {
    private val cartRetailerLoader = mockk<CartRetailerLoader>()
    private val coreInsiderMembershipStateService = mockk<CoreInsiderMembershipStateService>()
    private val faireFundedGuaranteedShippingEligibilityChecker = mockk<FaireFundedGuaranteedShippingEligibilityChecker> {
        every { isUpmRetailer(any()) } returns false
    }
    private val settings = mockk<Settings>()

    private val checker = CartsGuaranteedDtfEligibilityChecker(
        cartRetailerLoader = cartRetailerLoader,
        coreInsiderMembershipStateService = coreInsiderMembershipStateService,
        faireFundedGuaranteedShippingEligibilityChecker = faireFundedGuaranteedShippingEligibilityChecker,
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = CartRetailerFixture.create(token = retailerToken)

    @Test
    fun `isUpfrontDtfEnabledForRetailer returns the retailer setting value`() {
        every { settings.get(retailerToken, GUARANTEED_DUTIES_TAXES_AND_FEES_ENABLED_251112) } returns true

        assertThat(checker.isUpfrontDtfEnabledForRetailer(retailerToken)).isTrue()
    }

    @Test
    fun `isRetailerEligibleForUpfrontDtf is false when the eligibility computation setting is off`() {
        every { settings.get(retailerToken, ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716) } returns false

        assertThat(checker.isRetailerEligibleForUpfrontDtf(retailerToken)).isFalse()
    }

    @Test
    fun `isRetailerEligibleForUpfrontDtf is false when the retailer is an active Insider member`() {
        every { settings.get(retailerToken, ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910) } returns false
        every { settings.get(retailerToken, ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716) } returns true
        every { cartRetailerLoader.loadCartRetailer(retailerToken) } returns retailer
        every {
            coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(retailerToken, retailer.insiderMemberships)
        } returns ACTIVE

        assertThat(checker.isRetailerEligibleForUpfrontDtf(retailerToken)).isFalse()
    }

    @Test
    fun `isRetailerEligibleForUpfrontDtf is false when the retailer is UPM+`() {
        every { settings.get(retailerToken, ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910) } returns false
        every { settings.get(retailerToken, ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716) } returns true
        every { cartRetailerLoader.loadCartRetailer(retailerToken) } returns retailer
        every {
            coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(retailerToken, retailer.insiderMemberships)
        } returns NOT_ELIGIBLE
        every { faireFundedGuaranteedShippingEligibilityChecker.isUpmRetailer(retailerToken) } returns true

        assertThat(checker.isRetailerEligibleForUpfrontDtf(retailerToken)).isFalse()
    }

    @Test
    fun `isRetailerEligibleForUpfrontDtf is true when the retailer has no active Insider membership`() {
        every { settings.get(retailerToken, ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910) } returns false
        every { settings.get(retailerToken, ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716) } returns true
        every { cartRetailerLoader.loadCartRetailer(retailerToken) } returns retailer
        every {
            coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(retailerToken, retailer.insiderMemberships)
        } returns NOT_ELIGIBLE

        assertThat(checker.isRetailerEligibleForUpfrontDtf(retailerToken)).isTrue()
    }

    @Test
    fun `isRetailerEligibleForUpfrontDtf is true for an active Insider member enrolled in streamlined DTFs`() {
        every { settings.get(retailerToken, ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716) } returns true
        every { settings.get(retailerToken, ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910) } returns true
        every { cartRetailerLoader.loadCartRetailer(retailerToken) } returns retailer
        every {
            coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(retailerToken, retailer.insiderMemberships)
        } returns ACTIVE

        assertThat(checker.isRetailerEligibleForUpfrontDtf(retailerToken)).isTrue()
    }

    @Test
    fun `isRetailerEligibleForUpfrontDtf is true for an active Insider member when streamlined rules are forced`() {
        every { settings.get(retailerToken, ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716) } returns true

        assertThat(checker.isRetailerEligibleForUpfrontDtf(retailerToken, forceUseStreamlinedRules = true)).isTrue()
    }

    @Test
    fun `isRetailerEligibleForUpfrontDtf is false for a UPM+ retailer enrolled in streamlined DTFs`() {
        every { settings.get(retailerToken, ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716) } returns true
        every { settings.get(retailerToken, ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910) } returns true
        every { faireFundedGuaranteedShippingEligibilityChecker.isUpmRetailer(retailerToken) } returns true

        assertThat(checker.isRetailerEligibleForUpfrontDtf(retailerToken)).isFalse()
    }

    @Test
    fun `isEnabledAndRetailerEligibleForUpfrontDtf is true for a streamlined retailer without reading the upfront experiment`() {
        every { settings.get(retailerToken, ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910) } returns true
        every { settings.get(retailerToken, ENABLE_UPFRONT_DTF_ELIGIBILITY_COMPUTATION_260716) } returns true
        every { cartRetailerLoader.loadCartRetailer(retailerToken) } returns retailer
        every {
            coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(retailerToken, retailer.insiderMemberships)
        } returns NOT_ELIGIBLE

        assertThat(checker.isEnabledAndRetailerEligibleForUpfrontDtf(retailerToken)).isTrue()
    }

    @Test
    fun `isEnabledAndRetailerEligibleForUpfrontDtf is false when neither upfront nor streamlined is enabled`() {
        every { settings.get(retailerToken, ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910) } returns false
        every { settings.get(retailerToken, GUARANTEED_DUTIES_TAXES_AND_FEES_ENABLED_251112) } returns false

        assertThat(checker.isEnabledAndRetailerEligibleForUpfrontDtf(retailerToken)).isFalse()
    }
}
