package com.faire.layout.exclusivity

import com.faire.address.AddressFixtures.UWATERLOO_ADDRESS
import com.faire.address.AddressUtils
import com.faire.address.Country.USA
import com.faire.address.FaireEncodedH3Index
import com.faire.api.NotFoundException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.exclusivity.ExclusivityAgreementEvent
import com.faire.exclusivity.ExclusivityDataLoader
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.`data`.BrandOrder
import com.faire.proto.`data`.BrandRelationship
import com.faire.proto.`data`.BrandRelationship.Reason.TRADE_SHOW
import com.faire.proto.`data`.ExclusivityAgreement
import com.faire.proto.`data`.Invoice
import com.faire.proto.`data`.Payment
import com.faire.proto.`data`.Retailer
import com.faire.retailers.RadiusCalculator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutExclusivityDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var dataLoader: LayoutExclusivityDataLoader

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `getActiveAgreementsForRetailer returns brand tokens from active and pending agreements`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        val uwaterloo = uwaterlooH3Index()

        // Create an active agreement
        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken1,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(1),
            endAt = now.plusDays(30),
            applicableGeoIndex = uwaterloo,
        )

        // Create a pending agreement (should also be returned per LayoutRadiusCalculator behavior)
        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken2,
            state = ExclusivityAgreement.State.PENDING,
            startAt = now.minusDays(60),
            endAt = now.minusDays(30),
            applicableGeoIndex = uwaterloo,
        )

        // Create a canceled agreement (should not be returned)
        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken3,
            state = ExclusivityAgreement.State.CANCELED,
            startAt = now.minusDays(1),
            endAt = now.plusDays(30),
            applicableGeoIndex = uwaterloo,
        )

        // Should return both ACTIVE and PENDING regardless of dates, matching LayoutRadiusCalculator behavior
        assertThat(dataLoader.getActiveAgreementsForRetailer(retailerToken)).containsExactlyInAnyOrder(brandToken1, brandToken2)
    }

    @Test
    fun `getActiveAgreementsForRetailerAndBrand filters to only the given brand tokens`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        val uwaterloo = uwaterlooH3Index()

        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken1,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(1),
            endAt = now.plusDays(30),
            applicableGeoIndex = uwaterloo,
        )
        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken2,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(1),
            endAt = now.plusDays(30),
            applicableGeoIndex = uwaterloo,
        )

        assertThat(dataLoader.getActiveAgreementsForRetailerAndBrand(retailerToken, setOf(brandToken1)))
            .containsExactly(brandToken1)
    }

    @Test
    fun `getZipCodeBlockedBrands returns brand tokens for active protected zip codes`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val zipCode = "90210"
        val now = clock.currentDateTime()

        // Create an active protected zip code (no expiry)
        testSetupHelper.createProtectedZipCode(
            brandToken = brandToken1,
            retailerToken = null,
            expiresAt = null,
            zipCode = zipCode,
        )

        // Create an expired protected zip code (should not be returned)
        testSetupHelper.createProtectedZipCode(
            brandToken = brandToken2,
            retailerToken = null,
            expiresAt = now.minusDays(1),
            zipCode = zipCode,
        )

        assertThat(dataLoader.getZipCodeBlockedBrands(zipCode, now)).containsExactly(brandToken1)
    }

    @Test
    fun `getActiveAgreementsForRetailer returns empty set when no agreements exist`() {
        val retailerToken = Token.generate<RETAILER>()

        assertThat(dataLoader.getActiveAgreementsForRetailer(retailerToken)).isEmpty()
    }

    @Test
    fun `getZipCodeBlockedBrands returns empty set when no protected zip codes exist`() {
        val zipCode = "12345"
        val now = clock.currentDateTime()

        assertThat(dataLoader.getZipCodeBlockedBrands(zipCode, now)).isEmpty()
    }

    @Test
    fun `getRetailerData returns retailer exclusivity info with bestAddressH3Index`() {
        val retailerToken = Token.generate<RETAILER>()
        val uwaterloo = uwaterlooH3Index()

        testSetupHelper.createRetailer(
            token = retailerToken,
            country = USA,
            isOnlineOnly = false,
            bestAddressH3Index = uwaterloo,
            bestPostalCode = UWATERLOO_ADDRESS.postalCode,
        )

        with(dataLoader.getRetailerData(retailerToken)!!) {
            assertThat(bestAddressH3Index).isEqualTo(uwaterloo.h3Index)
            assertThat(country).isEqualTo(USA)
            assertThat(isOnlineOnly).isFalse()
            assertThat(bestAddressPostalCode).isEqualTo(UWATERLOO_ADDRESS.postalCode)
        }
    }

    @Test
    fun `getRetailerData returns null when retailer does not exist`() {
        assertThat(dataLoader.getRetailerData(Token.generate<RETAILER>())).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getRetailer throws when the retailer does not exist`() {
        assertThatThrownBy { dataLoader.getRetailer(Token.generate<RETAILER>()) }
            .isInstanceOf(NotFoundException::class.java)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getRetailer builds the proto the exclusivity eligibility gate reads`() {
        val retailerToken = Token.generate<RETAILER>()
        val uwaterloo = uwaterlooH3Index()

        testSetupHelper.createRetailer(
            token = retailerToken,
            country = USA,
            businessType = "Brick and mortar retail store",
            bestAddressH3Index = uwaterloo,
            bestPostalCode = UWATERLOO_ADDRESS.postalCode,
        )

        val retailer = dataLoader.getRetailer(retailerToken)

        assertThat(retailer.token).isEqualTo(retailerToken.id)
        assertThat(retailer.businessCategory).isEqualTo(Retailer.BusinessCategory.BRICK_AND_MORTAR)
        assertThat(retailer.bankrupted).isFalse()
        assertThat(retailer.blockedFromExclusivity).isFalse()
        assertThat(AddressUtils.bestExclusivityLocation(retailer)?.h3IndexCell).isEqualTo(uwaterloo.h3Index)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getRetailer carries an admin block and a bankruptcy through to the proto`() {
        val retailerToken = Token.generate<RETAILER>()

        testSetupHelper.createRetailer(
            token = retailerToken,
            bankrupted = true,
            blockedFromExclusivity = true,
        )

        val retailer = dataLoader.getRetailer(retailerToken)

        assertThat(retailer.bankrupted).isTrue()
        assertThat(retailer.blockedFromExclusivity).isTrue()
    }

    @Test
    fun `filterFaireDirectBrands removes brands with Faire Direct relationships`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()
        val blockedBrands = setOf(brandToken1, brandToken2, brandToken3)

        // Create Faire Direct relationship with ELEVATE reason (this should be filtered out)
        testSetupHelper.createBrandRelationship(
            retailerToken = retailerToken,
            brandToken = brandToken1,
            reason = BrandRelationship.Reason.ELEVATE,
            confirmationReason = BrandRelationship.ConfirmationReason.SIGNED_UP,
        )

        // Create relationship with TRADE_SHOW reason (this will NOT be filtered per LayoutRadiusCalculator behavior)
        testSetupHelper.createBrandRelationship(
            retailerToken = retailerToken,
            brandToken = brandToken2,
            reason = TRADE_SHOW,
            confirmationReason = BrandRelationship.ConfirmationReason.SIGNED_UP,
        )

        // Should return brandToken2 and brandToken3 - only ELEVATE relationships are filtered out
        assertThat(dataLoader.filterFaireDirectBrands(retailerToken, blockedBrands)).containsExactlyInAnyOrder(brandToken2, brandToken3)
    }

    @Test
    fun `filterFaireDirectBrands returns all brands when no Faire Direct relationships exist`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val blockedBrands = setOf(brandToken1, brandToken2)

        assertThat(dataLoader.filterFaireDirectBrands(retailerToken, blockedBrands)).containsExactlyInAnyOrder(brandToken1, brandToken2)
    }

    @Test
    fun `getUnsettledAgreementBrandTokens includes an agreement with a null retailer payment state`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        val uwaterloo = uwaterlooH3Index()

        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(60),
            endAt = now.minusDays(1),
            applicableGeoIndex = uwaterloo,
            retailerPaymentState = null,
        )

        assertThat(dataLoader.getUnsettledAgreementBrandTokens(retailerToken, now = now)).containsExactly(brandToken)
    }

    @Test
    fun `getUnsettledAgreementBrandTokens excludes an agreement whose retailer payment is complete`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        val uwaterloo = uwaterlooH3Index()

        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(60),
            endAt = now.minusDays(1),
            applicableGeoIndex = uwaterloo,
            retailerPaymentState = Payment.State.COMPLETE,
        )

        assertThat(dataLoader.getUnsettledAgreementBrandTokens(retailerToken, now = now)).isEmpty()
    }

    @Test
    fun `getUnsettledAgreementBrandTokens includes an agreement whose retailer payment is not complete`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        val uwaterloo = uwaterlooH3Index()

        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(60),
            endAt = now.minusDays(1),
            applicableGeoIndex = uwaterloo,
            retailerPaymentState = Payment.State.FAILED,
        )

        assertThat(dataLoader.getUnsettledAgreementBrandTokens(retailerToken, now = now)).containsExactly(brandToken)
    }

    @Test
    fun `getUnsettledAgreementBrandTokens excludes an agreement whose endAt is in the future`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        val uwaterloo = uwaterlooH3Index()

        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(1),
            endAt = now.plusDays(30),
            applicableGeoIndex = uwaterloo,
            retailerPaymentState = null,
        )

        assertThat(dataLoader.getUnsettledAgreementBrandTokens(retailerToken, now = now)).isEmpty()
    }

    @Test
    fun `getUnsettledAgreementBrandTokens excludes concluded, canceled, and rejected agreements`() {
        val retailerToken = Token.generate<RETAILER>()
        val now = clock.currentDateTime()
        val uwaterloo = uwaterlooH3Index()
        val completedStates = listOf(
            ExclusivityAgreement.State.CONCLUDED,
            ExclusivityAgreement.State.CANCELED,
            ExclusivityAgreement.State.REJECTED,
        )

        for (state in completedStates) {
            testSetupHelper.createExclusivityAgreement(
                retailerToken = retailerToken,
                brandToken = Token.generate(),
                state = state,
                startAt = now.minusDays(60),
                endAt = now.minusDays(1),
                applicableGeoIndex = uwaterloo,
                retailerPaymentState = null,
            )
        }

        assertThat(dataLoader.getUnsettledAgreementBrandTokens(retailerToken, now = now)).isEmpty()
    }

    @Test
    fun `getUnsettledAgreementBrandTokens filters to only the given brand tokens`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        val uwaterloo = uwaterlooH3Index()

        listOf(brandToken1, brandToken2).forEach { brandToken ->
            testSetupHelper.createExclusivityAgreement(
                retailerToken = retailerToken,
                brandToken = brandToken,
                state = ExclusivityAgreement.State.ACTIVE,
                startAt = now.minusDays(60),
                endAt = now.minusDays(1),
                applicableGeoIndex = uwaterloo,
                retailerPaymentState = null,
            )
        }

        assertThat(dataLoader.getUnsettledAgreementBrandTokens(retailerToken, setOf(brandToken1), now = now))
            .containsExactly(brandToken1)
    }

    @Test
    fun `getUnsettledAgreementBrandTokens excludes other retailers' agreements`() {
        val retailerToken = Token.generate<RETAILER>()
        val otherRetailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        val uwaterloo = uwaterlooH3Index()

        testSetupHelper.createExclusivityAgreement(
            retailerToken = otherRetailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(60),
            endAt = now.minusDays(1),
            applicableGeoIndex = uwaterloo,
            retailerPaymentState = null,
        )

        assertThat(dataLoader.getUnsettledAgreementBrandTokens(retailerToken, now = now)).isEmpty()
    }

    @Test
    fun `retailerHasActiveExclusivityAgreement is true for an active agreement`() {
        val retailerToken = Token.generate<RETAILER>()
        seedAgreement(retailerToken, Token.generate(), ExclusivityAgreement.State.ACTIVE)

        assertThat(dataLoader.retailerHasActiveExclusivityAgreement(retailerToken)).isTrue()
    }

    @Test
    fun `retailerHasActiveExclusivityAgreement is false for a concluded agreement`() {
        val retailerToken = Token.generate<RETAILER>()
        seedAgreement(retailerToken, Token.generate(), ExclusivityAgreement.State.CONCLUDED)

        assertThat(dataLoader.retailerHasActiveExclusivityAgreement(retailerToken)).isFalse()
    }

    @Test
    fun `retailerHasUnsettledExclusivityAgreements ignores the end date, unlike the brand-token lookup`() {
        val retailerToken = Token.generate<RETAILER>()
        val now = clock.currentDateTime()
        seedAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.plusDays(1),
            endAt = now.plusDays(30),
        )

        assertThat(dataLoader.retailerHasUnsettledExclusivityAgreements(retailerToken)).isTrue()
        assertThat(dataLoader.getUnsettledAgreementBrandTokens(retailerToken, now = now)).isEmpty()
    }

    @Test
    fun `retailerHasUnsettledExclusivityAgreements is false once the retailer payment completes`() {
        val retailerToken = Token.generate<RETAILER>()
        seedAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.ACTIVE,
            retailerPaymentState = Payment.State.COMPLETE,
        )

        assertThat(dataLoader.retailerHasUnsettledExclusivityAgreements(retailerToken)).isFalse()
    }

    @Test
    fun `retailerHasExpiredUnpaidExclusivityAgreement is true when the retailer payment is absent`() {
        val retailerToken = Token.generate<RETAILER>()
        seedAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            retailerPaymentState = null,
        )

        assertThat(dataLoader.retailerHasExpiredUnpaidExclusivityAgreement(retailerToken)).isTrue()
    }

    @Test
    fun `retailerHasExpiredUnpaidExclusivityAgreement is true when the retailer payment failed`() {
        val retailerToken = Token.generate<RETAILER>()
        seedAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.RETAILER_PAYMENT_FAILED,
            retailerPaymentState = Payment.State.FAILED,
        )

        assertThat(dataLoader.retailerHasExpiredUnpaidExclusivityAgreement(retailerToken)).isTrue()
    }

    @Test
    fun `retailerHasExpiredUnpaidExclusivityAgreement is false for a state outside the unpaid set`() {
        val retailerToken = Token.generate<RETAILER>()
        seedAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.ACTIVE,
            retailerPaymentState = null,
        )

        assertThat(dataLoader.retailerHasExpiredUnpaidExclusivityAgreement(retailerToken)).isFalse()
    }

    @Test
    fun `retailerHasExpiredUnpaidExclusivityAgreement is false for a completed retailer payment`() {
        val retailerToken = Token.generate<RETAILER>()
        seedAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            retailerPaymentState = Payment.State.COMPLETE,
        )

        assertThat(dataLoader.retailerHasExpiredUnpaidExclusivityAgreement(retailerToken)).isFalse()
    }

    @Test
    fun `retailerHasOverdueBrandOrders is true for an overdue order in a payable state`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = BrandOrder.State.SHIPPED,
            invoiceState = Invoice.State.OVERDUE,
        )

        assertThat(dataLoader.retailerHasOverdueBrandOrders(retailerToken)).isTrue()
    }

    @Test
    fun `retailerHasOverdueBrandOrders is false when the invoice is not overdue`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = BrandOrder.State.SHIPPED,
            invoiceState = Invoice.State.PAID,
        )

        assertThat(dataLoader.retailerHasOverdueBrandOrders(retailerToken)).isFalse()
    }

    @Test
    fun `retailerHasOverdueBrandOrders ignores canceled and backordered orders`() {
        val retailerToken = Token.generate<RETAILER>()
        listOf(
            BrandOrder.State.CANCELED,
            BrandOrder.State.BACKORDERED,
            BrandOrder.State.PENDING_RETAILER_CONFIRMATION,
        ).forEach { state ->
            testSetupHelper.createBrandOrder(
                retailerToken = retailerToken,
                brandToken = Token.generate(),
                state = state,
                invoiceState = Invoice.State.OVERDUE,
            )
        }

        assertThat(dataLoader.retailerHasOverdueBrandOrders(retailerToken)).isFalse()
    }

    @Test
    fun `retailerHasOverdueBrandOrders is false when the invoice state was never replicated`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = BrandOrder.State.SHIPPED,
            invoiceState = null,
        )

        assertThat(dataLoader.retailerHasOverdueBrandOrders(retailerToken)).isFalse()
    }

    @Test
    fun `retailerHasOverdueBrandOrders scopes to the requested retailer`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            state = BrandOrder.State.SHIPPED,
            invoiceState = Invoice.State.OVERDUE,
        )

        assertThat(dataLoader.retailerHasOverdueBrandOrders(retailerToken)).isFalse()
    }

    @Test
    fun `getAgreementTokensWithoutExclusivityProtection returns only agreements in a no-protection state`() {
        val retailerToken = Token.generate<RETAILER>()

        val unprotectedAgreementTokens = ExclusivityDataLoader.NO_EXCLUSIVITY_PROTECTION_STATES.map { state ->
            seedAgreement(
                retailerToken = retailerToken,
                brandToken = Token.generate(),
                state = state,
            ).token
        }
        val pendingAgreementToken = seedAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.PENDING,
        ).token
        val activeAgreementToken = seedAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.ACTIVE,
        ).token
        val unreplicatedAgreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>()

        val result = dataLoader.getAgreementTokensWithoutExclusivityProtection(
            unprotectedAgreementTokens.toSet() + pendingAgreementToken + activeAgreementToken + unreplicatedAgreementToken,
        )

        assertThat(result).containsExactlyInAnyOrderElementsOf(unprotectedAgreementTokens)
    }

    private fun seedAgreement(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: ExclusivityAgreement.State,
        startAt: org.joda.time.DateTime = clock.currentDateTime().minusDays(60),
        endAt: org.joda.time.DateTime = clock.currentDateTime().minusDays(1),
        retailerPaymentState: Payment.State? = null,
    ): ExclusivityAgreementEvent {
        return testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            startAt = startAt,
            endAt = endAt,
            applicableGeoIndex = uwaterlooH3Index(),
            retailerPaymentState = retailerPaymentState,
        )
    }

    private fun uwaterlooH3Index(): FaireEncodedH3Index = radiusCalculator.getValidatedH3FromLatLong(
        UWATERLOO_ADDRESS.latitude,
        UWATERLOO_ADDRESS.longitude,
    )!!
}
