package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.exclusivity.ExclusivityAreaBlockCalculator
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.layout.exclusivity.metrics.ExclusivityAreaBlockUnresolvedMetric
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val AREA_BLOCKED_BRAND = Token.generate<BRAND>()
private val ZIP_CODE_BLOCKED_BRAND = Token.generate<BRAND>()
private val UNBLOCKED_BRAND = Token.generate<BRAND>()
private val BRAND_TOKENS = listOf(AREA_BLOCKED_BRAND, ZIP_CODE_BLOCKED_BRAND, UNBLOCKED_BRAND)

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ExclusivityBlockedBrandsProducerTest {
    private val exclusivityAreaBlockCalculator = mockk<ExclusivityAreaBlockCalculator>()

    private val blockedBrandsProducer = ExclusivityBlockedBrandsProducer(exclusivityAreaBlockCalculator)
    private val areaProducer = BlockedByExclusivityAgreementsInAreaBatchProducer()
    private val zipCodeProducer = BrandRestrictedForRetailerZipcodeBatchProducer()

    @Test
    fun `an area block and a zipcode block stay on separate outputs`() {
        stubBlockedBrands(
            BlockedBrands(
                areaBlocked = setOf(AREA_BLOCKED_BRAND),
                zipCodeBlocked = setOf(ZIP_CODE_BLOCKED_BRAND),
            ),
        )

        val blockedBrands = produceBlockedBrands()

        assertThat(areaProducer.produces(BRAND_TOKENS, blockedBrands)).isEqualTo(
            mapOf(
                AREA_BLOCKED_BRAND to true,
                ZIP_CODE_BLOCKED_BRAND to false,
                UNBLOCKED_BRAND to false,
            ),
        )
        assertThat(zipCodeProducer.produces(BRAND_TOKENS, blockedBrands)).isEqualTo(
            mapOf(
                AREA_BLOCKED_BRAND to false,
                ZIP_CODE_BLOCKED_BRAND to true,
                UNBLOCKED_BRAND to false,
            ),
        )
    }

    @Test
    fun `a brand blocked by both causes reports true on both outputs`() {
        stubBlockedBrands(
            BlockedBrands(
                areaBlocked = setOf(AREA_BLOCKED_BRAND),
                zipCodeBlocked = setOf(AREA_BLOCKED_BRAND),
            ),
        )

        val blockedBrands = produceBlockedBrands()

        assertThat(areaProducer.produces(BRAND_TOKENS, blockedBrands)[AREA_BLOCKED_BRAND]).isTrue()
        assertThat(zipCodeProducer.produces(BRAND_TOKENS, blockedBrands)[AREA_BLOCKED_BRAND]).isTrue()
    }

    @Test
    fun `fails open and counts the miss when the retailer cannot be resolved`() {
        every { exclusivityAreaBlockCalculator.getBlockedBrandsForRetailer(RETAILER_TOKEN) } returns null

        val blockedBrands = produceBlockedBrands()

        assertThat(blockedBrands.areaBlocked).isEmpty()
        assertThat(blockedBrands.zipCodeBlocked).isEmpty()
        assertThat(areaProducer.produces(BRAND_TOKENS, blockedBrands).values).containsOnly(false)
        assertThat(zipCodeProducer.produces(BRAND_TOKENS, blockedBrands).values).containsOnly(false)
        assertThatMetric(ExclusivityAreaBlockUnresolvedMetric).hasCountOf(1)
    }

    @Test
    fun `reports nothing blocked when exclusivity computation is skipped`() {
        val blockedBrands = blockedBrandsProducer.produces(
            retailerToken = RETAILER_TOKEN,
            shouldSkipExclusivityComputation = true,
        )

        assertThat(blockedBrands.areaBlocked).isEmpty()
        assertThat(blockedBrands.zipCodeBlocked).isEmpty()
        assertThatMetric(ExclusivityAreaBlockUnresolvedMetric).recordedNoMetrics()
    }

    @Test
    fun `reports nothing blocked for a logged out session`() {
        val blockedBrands = blockedBrandsProducer.produces(
            retailerToken = null,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(blockedBrands.areaBlocked).isEmpty()
        assertThat(blockedBrands.zipCodeBlocked).isEmpty()
        assertThatMetric(ExclusivityAreaBlockUnresolvedMetric).recordedNoMetrics()
    }

    private fun stubBlockedBrands(blockedBrands: BlockedBrands) {
        every { exclusivityAreaBlockCalculator.getBlockedBrandsForRetailer(RETAILER_TOKEN) } returns blockedBrands
    }

    private fun produceBlockedBrands(): BlockedBrands {
        return blockedBrandsProducer.produces(
            retailerToken = RETAILER_TOKEN,
            shouldSkipExclusivityComputation = false,
        )
    }
}
