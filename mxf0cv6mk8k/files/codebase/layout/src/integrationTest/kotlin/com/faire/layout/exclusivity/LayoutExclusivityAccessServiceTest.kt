package com.faire.layout.exclusivity

import com.faire.address.AddressFixtures.UWATERLOO_ADDRESS
import com.faire.address.FaireEncodedH3Index
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity_access.ExclusivityAccessDataLoader
import com.faire.exclusivity_access.ExclusivityAccessService
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.proto.exclusivity_agreement.client.RetailerExclusivityNotAvailableReason
import com.faire.retailers.RadiusCalculator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Covers the binding [LayoutExclusivityModule] adds for [ExclusivityAccessService], which
 * `ExclusivityAgreementStateBatchProducer` is the first Layout caller of.
 *
 * The unit test for that producer mocks this service, so this is what proves the real chain resolves in Layout's
 * injector — the service, the `ActivationBlockedDetailsService` Guice just-in-time binds behind it, and
 * [LayoutExclusivityDataLoader] underneath both — and that it answers from Layout's own replica.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class LayoutExclusivityAccessServiceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var exclusivityAccessService: ExclusivityAccessService

    @Inject
    private lateinit var exclusivityAccessDataLoader: ExclusivityAccessDataLoader

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `a replicated brick and mortar retailer is eligible for exclusivity`() {
        val retailerToken = givenRetailer(bestAddressH3Index = true)

        val eligibility = exclusivityAccessService.getRetailerExclusivityEligibility(
            retailer = exclusivityAccessDataLoader.getRetailer(retailerToken),
            hasCompletedPaymentForBrandOrder = true,
            hasUnsettledAgreement = false,
        )

        assertThat(eligibility.state).isEqualTo(State.AVAILABLE)
        assertThat(eligibility.notAvailableReason).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `a retailer blocked from exclusivity by an admin is not eligible`() {
        val retailerToken = givenRetailer(bestAddressH3Index = true, blockedFromExclusivity = true)

        val eligibility = exclusivityAccessService.getRetailerExclusivityEligibility(
            retailer = exclusivityAccessDataLoader.getRetailer(retailerToken),
            hasCompletedPaymentForBrandOrder = true,
            hasUnsettledAgreement = false,
        )

        assertThat(eligibility.state).isEqualTo(State.NOT_AVAILABLE)
        assertThat(eligibility.notAvailableReason)
            .isEqualTo(RetailerExclusivityNotAvailableReason.RETAILER_BLOCKED_BY_ADMIN)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `a retailer with no replicated h3 cell is not eligible`() {
        val retailerToken = givenRetailer(bestAddressH3Index = false)

        val eligibility = exclusivityAccessService.getRetailerExclusivityEligibility(
            retailer = exclusivityAccessDataLoader.getRetailer(retailerToken),
            hasCompletedPaymentForBrandOrder = true,
            hasUnsettledAgreement = false,
        )

        assertThat(eligibility.state).isEqualTo(State.NOT_AVAILABLE)
        assertThat(eligibility.notAvailableReason)
            .isEqualTo(RetailerExclusivityNotAvailableReason.NO_H3_INDEX_CELL)
    }

    private fun givenRetailer(
        bestAddressH3Index: Boolean,
        blockedFromExclusivity: Boolean = false,
    ): Token<RETAILER> {
        val retailerToken = Token.generate<RETAILER>()

        testSetupHelper.createRetailer(
            token = retailerToken,
            businessType = "Brick and mortar retail store",
            bestAddressH3Index = if (bestAddressH3Index) uwaterlooH3Index() else null,
            bestPostalCode = UWATERLOO_ADDRESS.postalCode,
            blockedFromExclusivity = blockedFromExclusivity,
        )

        return retailerToken
    }

    private fun uwaterlooH3Index(): FaireEncodedH3Index = radiusCalculator.getValidatedH3FromLatLong(
        UWATERLOO_ADDRESS.latitude,
        UWATERLOO_ADDRESS.longitude,
    )!!
}
