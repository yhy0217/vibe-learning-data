package com.faire.layout.exclusivity

import com.faire.address.FaireEncodedH3Index
import com.faire.address.FaireEncodedH3Prefix
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.`data`.BrandDiscount
import com.faire.proto.`data`.ExclusivityAgreement
import com.faire.proto.`data`.ExclusivityAreaSource
import com.faire.proto.`data`.Payment
import com.faire.retailers.RadiusCalculator
import com.faire.retailers.RadiusCalculator.Companion.FaireExclusivityZoneData
import com.faire.retailers.RadiusCalculator.FaireProtectionZoneParameters
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val NEIGHBOUR_LATITUDE = 43.4723
private const val NEIGHBOUR_LONGITUDE = -80.5449
private const val FAR_LATITUDE = -33.8688
private const val FAR_LONGITUDE = 151.2093
private const val ZONE_RESOLUTION = 9
private const val ZONE_LAYERS = 2
private const val CREDIT_AMOUNT_MINOR = 1_000L

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutNeighbourRestrictionCalculatorTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var calculator: LayoutNeighbourRestrictionCalculator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    @Inject
    private lateinit var clock: TestClock

    private val zoneData = FaireExclusivityZoneData(
        faireExclusivityZoneParameters = FaireProtectionZoneParameters(ZONE_RESOLUTION, ZONE_LAYERS),
        faireExclusivityZoneSource = ExclusivityAreaSource.FAIRE_H3_BASED,
    )

    @Test
    fun `an unpaid agreement in the neighbourhood restricts the brand`() {
        val brandToken = seedAgreement(
            state = ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            retailerPaymentState = null,
        )

        assertThat(restrictionsFor(brandToken)).containsEntry(brandToken, true)
    }

    @Test
    fun `a completed retailer payment does not restrict the brand`() {
        val brandToken = seedAgreement(
            state = ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            retailerPaymentState = Payment.State.COMPLETE,
        )

        assertThat(restrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    @Test
    fun `a failed retailer payment restricts the brand`() {
        val brandToken = seedAgreement(
            state = ExclusivityAgreement.State.RETAILER_PAYMENT_FAILED,
            retailerPaymentState = Payment.State.FAILED,
        )

        assertThat(restrictionsFor(brandToken)).containsEntry(brandToken, true)
    }

    @Test
    fun `an agreement that ended before the payment period does not restrict the brand`() {
        val brandToken = seedAgreement(
            state = ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            retailerPaymentState = null,
            endAt = clock.currentDateTime().minusDays(45),
        )

        assertThat(restrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    @Test
    fun `an agreement in a settled state does not restrict the brand`() {
        val brandToken = seedAgreement(
            state = ExclusivityAgreement.State.ACTIVE,
            retailerPaymentState = null,
        )

        assertThat(restrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    @Test
    fun `an agreement outside the neighbourhood does not restrict the brand`() {
        val brandToken = seedAgreement(
            state = ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            retailerPaymentState = null,
            latitude = FAR_LATITUDE,
            longitude = FAR_LONGITUDE,
        )

        assertThat(restrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    @Test
    fun `every requested brand token is present in the result`() {
        val restrictedBrandToken = seedAgreement(
            state = ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            retailerPaymentState = null,
        )
        val brandWithoutAgreement = Token.generate<BRAND>()

        val restrictions = restrictionsFor(restrictedBrandToken, brandWithoutAgreement)

        assertThat(restrictions).containsOnlyKeys(restrictedBrandToken, brandWithoutAgreement)
        assertThat(restrictions).containsEntry(restrictedBrandToken, true)
        assertThat(restrictions).containsEntry(brandWithoutAgreement, false)
    }

    @Test
    fun `an unspent exclusivity credit in the neighbourhood restricts the brand`() {
        val brandToken = Token.generate<BRAND>()
        val brandWithoutCredit = Token.generate<BRAND>()
        seedCreditHolder(brandToken = brandToken)

        val restrictions = creditRestrictionsFor(brandToken, brandWithoutCredit)

        assertThat(restrictions).containsOnlyKeys(brandToken, brandWithoutCredit)
        assertThat(restrictions).containsEntry(brandToken, true)
        assertThat(restrictions).containsEntry(brandWithoutCredit, false)
    }

    @Test
    fun `a credit held outside the neighbourhood does not restrict the brand`() {
        val brandToken = Token.generate<BRAND>()
        seedCreditHolder(brandToken = brandToken, latitude = FAR_LATITUDE, longitude = FAR_LONGITUDE)

        assertThat(creditRestrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    @Test
    fun `a credit fully spent on order discounts does not restrict the brand`() {
        val brandToken = Token.generate<BRAND>()
        val creditToken = seedCreditHolder(brandToken = brandToken)
        spendOnOrderDiscounts(brandToken, creditToken, CREDIT_AMOUNT_MINOR)

        assertThat(creditRestrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    @Test
    fun `a credit partially spent on order discounts restricts the brand`() {
        val brandToken = Token.generate<BRAND>()
        val creditToken = seedCreditHolder(brandToken = brandToken)
        spendOnOrderDiscounts(brandToken, creditToken, CREDIT_AMOUNT_MINOR - 1)

        assertThat(creditRestrictionsFor(brandToken)).containsEntry(brandToken, true)
    }

    @Test
    fun `child credits count against the balance when the credit also has an order discount`() {
        val brandToken = Token.generate<BRAND>()
        val creditToken = seedCreditHolder(brandToken = brandToken)
        spendOnOrderDiscounts(brandToken, creditToken, 1)
        seedChildCredit(brandToken, creditToken, CREDIT_AMOUNT_MINOR - 1)

        assertThat(creditRestrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    @Test
    fun `child credits are left uncounted without an order discount, matching the monolith`() {
        val brandToken = Token.generate<BRAND>()
        val creditToken = seedCreditHolder(brandToken = brandToken)
        seedChildCredit(brandToken, creditToken, CREDIT_AMOUNT_MINOR)

        assertThat(creditRestrictionsFor(brandToken)).containsEntry(brandToken, true)
    }

    @Test
    fun `an expired credit does not restrict the brand`() {
        val brandToken = Token.generate<BRAND>()
        seedCreditHolder(brandToken = brandToken, expiresInDays = -1)

        assertThat(creditRestrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    @Test
    fun `a credit unattached to an exclusivity agreement does not restrict the brand`() {
        val brandToken = Token.generate<BRAND>()
        seedCreditHolder(brandToken = brandToken, withExclusivityAgreement = false)

        assertThat(creditRestrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    @Test
    fun `a credit holder with no replicated h3 cell does not restrict the brand`() {
        val brandToken = Token.generate<BRAND>()
        seedCreditHolder(brandToken = brandToken, withH3Index = false)

        assertThat(creditRestrictionsFor(brandToken)).containsEntry(brandToken, false)
    }

    private fun seedAgreement(
        state: ExclusivityAgreement.State,
        retailerPaymentState: Payment.State?,
        endAt: org.joda.time.DateTime = clock.currentDateTime().minusDays(1),
        latitude: Double = NEIGHBOUR_LATITUDE,
        longitude: Double = NEIGHBOUR_LONGITUDE,
    ): Token<BRAND> {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createExclusivityAgreement(
            retailerToken = Token.generate<RETAILER>(),
            brandToken = brandToken,
            state = state,
            startAt = endAt.minusDays(30),
            endAt = endAt,
            applicableGeoIndex = encodedIndexFor(latitude, longitude),
            resolution = ZONE_RESOLUTION,
            layers = ZONE_LAYERS,
            retailerPaymentState = retailerPaymentState,
        )
        return brandToken
    }

    private fun encodedIndexFor(latitude: Double, longitude: Double): FaireEncodedH3Index {
        return radiusCalculator.getValidatedH3FromLatLong(latitude, longitude)!!
    }

    private fun seedCreditHolder(
        brandToken: Token<BRAND> = Token.generate(),
        latitude: Double = NEIGHBOUR_LATITUDE,
        longitude: Double = NEIGHBOUR_LONGITUDE,
        withH3Index: Boolean = true,
        expiresInDays: Int = 30,
        withExclusivityAgreement: Boolean = true,
    ): Token<BRAND_SPECIFIC_CREDIT> {
        val holderToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(
            token = holderToken,
            bestAddressLatitude = latitude,
            bestAddressLongitude = longitude,
            bestAddressH3Index = if (withH3Index) encodedIndexFor(latitude, longitude) else null,
        )
        return testSetupHelper.createBrandSpecificCredit(
            retailerToken = holderToken,
            brandToken = brandToken,
            exclusivityAgreementToken = if (withExclusivityAgreement) Token.generate() else null,
            amountMinor = CREDIT_AMOUNT_MINOR,
            expiresAt = clock.currentDateTime().plusDays(expiresInDays),
        ).token
    }

    private fun seedChildCredit(
        brandToken: Token<BRAND>,
        parentCreditToken: Token<BRAND_SPECIFIC_CREDIT>,
        amountMinor: Long,
    ) {
        testSetupHelper.createBrandSpecificCredit(
            brandToken = brandToken,
            parentCreditToken = parentCreditToken,
            exclusivityAgreementToken = Token.generate(),
            amountMinor = amountMinor,
        )
    }

    private fun spendOnOrderDiscounts(
        brandToken: Token<BRAND>,
        creditToken: Token<BRAND_SPECIFIC_CREDIT>,
        amountMinor: Long,
    ) {
        testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.BRAND_SPECIFIC_CREDIT,
                    retailerAmount = moneyOf(amountMinor, USD),
                    appliedBrandSpecificCreditToken = creditToken,
                ),
            ),
        )
    }

    private fun creditRestrictionsFor(vararg brandTokens: Token<BRAND>): Map<Token<BRAND>, Boolean> {
        return calculator.hasRetailerNeighboursWithExclusivityCreditBalance(
            brandTokens = brandTokens.toSet(),
            faireExclusivityZoneData = zoneData,
            neighboursH3IndexPrefixes = neighbourPrefixes(),
        )
    }

    private fun neighbourPrefixes(): Set<FaireEncodedH3Prefix> = radiusCalculator.getEncodedH3IndexesBasedOnZoneData(
        RadiusCalculator.H3.h3.latLngToCell(NEIGHBOUR_LATITUDE, NEIGHBOUR_LONGITUDE, ZONE_RESOLUTION),
        zoneData.faireExclusivityZoneParameters,
    )

    private fun restrictionsFor(vararg brandTokens: Token<BRAND>): Map<Token<BRAND>, Boolean> {
        return calculator.hasRetailerNeighboursWithAgreementsWithinPaymentPeriodByBrandToken(
            brandTokens = brandTokens.toSet(),
            faireExclusivityZoneData = zoneData,
            neighboursH3IndexPrefixes = neighbourPrefixes(),
        )
    }
}
