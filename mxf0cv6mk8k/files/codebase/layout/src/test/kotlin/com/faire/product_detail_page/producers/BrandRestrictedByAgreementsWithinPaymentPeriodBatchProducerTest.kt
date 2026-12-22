package com.faire.product_detail_page.producers

import com.faire.address.FaireEncodedH3Prefix
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.exclusivity.LayoutNeighbourRestrictionCalculator
import com.faire.proto.`data`.ExclusivityAreaSource
import com.faire.retailers.RadiusCalculator.Companion.FaireExclusivityZoneData
import com.faire.retailers.RadiusCalculator.FaireProtectionZoneParameters
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RESTRICTED_BRAND = Token.generate<BRAND>()
private val UNRESTRICTED_BRAND = Token.generate<BRAND>()
private val BRAND_TOKENS = listOf(RESTRICTED_BRAND, UNRESTRICTED_BRAND)
private val NEIGHBOUR_PREFIXES = setOf(FaireEncodedH3Prefix("0252644033"))
private val ZONE_DATA = FaireExclusivityZoneData(
    faireExclusivityZoneParameters = FaireProtectionZoneParameters(resolution = 8, layers = 4),
    faireExclusivityZoneSource = ExclusivityAreaSource.RETAILER_CUSTOM_DEFINITION,
)

@TagProductArea(ProductArea.EXCLUSIVITY)
internal class BrandRestrictedByAgreementsWithinPaymentPeriodBatchProducerTest {
    private val neighbourRestrictionCalculator = mockk<LayoutNeighbourRestrictionCalculator>()

    private val producer = BrandRestrictedByAgreementsWithinPaymentPeriodBatchProducer(
        neighbourRestrictionCalculator,
    )

    @Test
    fun `reports the brands the calculator found unpaid neighbour agreements for`() {
        every {
            neighbourRestrictionCalculator.hasRetailerNeighboursWithAgreementsWithinPaymentPeriodByBrandToken(
                brandTokens = BRAND_TOKENS.toSet(),
                faireExclusivityZoneData = ZONE_DATA,
                neighboursH3IndexPrefixes = NEIGHBOUR_PREFIXES,
            )
        } returns mapOf(RESTRICTED_BRAND to true, UNRESTRICTED_BRAND to false)

        val restrictions = producer.produces(
            brandTokens = BRAND_TOKENS,
            faireExclusivityZoneData = ZONE_DATA,
            neighboursH3IndexPrefixes = NEIGHBOUR_PREFIXES,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(restrictions).isEqualTo(mapOf(RESTRICTED_BRAND to true, UNRESTRICTED_BRAND to false))
    }

    @Test
    fun `reports nothing restricted when the retailer has no exclusivity zone`() {
        val restrictions = producer.produces(
            brandTokens = BRAND_TOKENS,
            faireExclusivityZoneData = null,
            neighboursH3IndexPrefixes = NEIGHBOUR_PREFIXES,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(restrictions).isEqualTo(mapOf(RESTRICTED_BRAND to false, UNRESTRICTED_BRAND to false))
    }

    @Test
    fun `reports nothing restricted when exclusivity computation is skipped`() {
        val restrictions = producer.produces(
            brandTokens = BRAND_TOKENS,
            faireExclusivityZoneData = ZONE_DATA,
            neighboursH3IndexPrefixes = NEIGHBOUR_PREFIXES,
            shouldSkipExclusivityComputation = true,
        )

        assertThat(restrictions).isEqualTo(mapOf(RESTRICTED_BRAND to false, UNRESTRICTED_BRAND to false))
    }
}
