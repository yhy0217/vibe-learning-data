package com.faire.carts.exclusivity

import com.faire.address.AddressFixtures.UWATERLOO_ADDRESS
import com.faire.address.Country.USA
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.exclusivity.ExclusivityDataLoader
import com.faire.proto.`data`.BrandRelationship
import com.faire.proto.`data`.BrandRelationship.Reason.TRADE_SHOW
import com.faire.proto.`data`.ExclusivityAgreement
import com.faire.retailers.RadiusCalculator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsExclusivityDataLoaderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var dataLoader: CartsExclusivityDataLoader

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
        val uwaterloo = radiusCalculator.getValidatedH3FromLatLong(
            UWATERLOO_ADDRESS.latitude,
            UWATERLOO_ADDRESS.longitude,
        )!!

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
        val uwaterlooAddress = UWATERLOO_ADDRESS.copy(token = Token.generate<ADDRESS>().id)
        val uwaterloo = radiusCalculator.getValidatedH3FromLatLong(
            uwaterlooAddress.latitude,
            uwaterlooAddress.longitude,
        )!!

        testSetupHelper.createRetailer(
            token = retailerToken,
            country = USA,
            isOnlineOnly = false,
            bestAddressH3Index = uwaterloo,
            bestLocation = uwaterlooAddress,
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
    fun `getAgreementTokensWithoutExclusivityProtection returns only agreements in a no-protection state`() {
        val retailerToken = Token.generate<RETAILER>()
        val now = clock.currentDateTime()
        val uwaterloo = radiusCalculator.getValidatedH3FromLatLong(
            UWATERLOO_ADDRESS.latitude,
            UWATERLOO_ADDRESS.longitude,
        )!!

        val unprotectedAgreementTokens = ExclusivityDataLoader.NO_EXCLUSIVITY_PROTECTION_STATES.map { state ->
            testSetupHelper.createExclusivityAgreement(
                retailerToken = retailerToken,
                brandToken = Token.generate(),
                state = state,
                startAt = now.minusDays(60),
                endAt = now.minusDays(30),
                applicableGeoIndex = uwaterloo,
            ).token
        }
        val pendingAgreementToken = testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.PENDING,
            startAt = now.minusDays(1),
            endAt = now.plusDays(30),
            applicableGeoIndex = uwaterloo,
        ).token
        val activeAgreementToken = testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(1),
            endAt = now.plusDays(30),
            applicableGeoIndex = uwaterloo,
        ).token
        val unreplicatedAgreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>()

        val result = dataLoader.getAgreementTokensWithoutExclusivityProtection(
            unprotectedAgreementTokens.toSet() + pendingAgreementToken + activeAgreementToken + unreplicatedAgreementToken,
        )

        assertThat(result).containsExactlyInAnyOrderElementsOf(unprotectedAgreementTokens)
    }
}
