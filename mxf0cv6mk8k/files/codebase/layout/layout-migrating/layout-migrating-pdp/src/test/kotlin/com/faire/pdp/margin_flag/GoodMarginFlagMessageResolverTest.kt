package com.faire.pdp.margin_flag

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.pdp.margin_flag.GoodMarginFlagFailureMetric.Labels.REASON
import com.faire.pdp.margin_flag.GoodMarginFlagFailureMetric.Reason
import com.faire.pricing_parity.VerifiedExternalPrice
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType
import com.faire.pricing_parity.VerifiedExternalPriceSource
import com.faire.proto.data.PdpMarginFlag
import com.faire.proto.layout.shared.RichText
import com.faire.proto.layout.shared.RichTextSegment
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

private const val CATEGORY_PATH = "home_decor|candles_and_home_fragrance|candles"
private const val CATEGORY_NAME = "Candles"
private const val PARENT_CATEGORY_PATH = "home_decor|candles_and_home_fragrance"

@TagProductArea(ProductArea.PRODUCT_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class GoodMarginFlagMessageResolverTest {
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val excludedOptionsStore = FakeGoodMarginFlagExcludedOptionsStore()
    private val categoryMedianStore = FakeGoodMarginFlagCategoryMedianStore()
    private val categoryNames = FakeGoodMarginFlagCategoryNames()
    private val verifiedExternalPriceFetcher = FakeVerifiedExternalPriceFetcher()
    private val resolver = GoodMarginFlagMessageResolver(
        categoryMedianStore = categoryMedianStore,
        categoryNames = categoryNames,
        excludedOptionsStore = excludedOptionsStore,
        stringTranslator = FakeEnglishStringTranslator(),
        verifiedExternalPriceFetcher = verifiedExternalPriceFetcher,
    )

    @Test
    fun `returns a margin flag message for an option well above its category median`() {
        givenNotExcluded()
        givenMedian(peerMedianPct = 0.55, peerLevel = "C3")

        val message = resolver.resolve(request(msrpCents = 10_000L, discountedWspCents = 3_800L))

        assertThat(message).isEqualTo(
            PdpMarginFlag(
                bannerText = "62% gross margin, above category median",
                tooltipText = RichText(
                    segments = listOf(
                        RichTextSegment(
                            content = "This product’s estimated gross margin of 62% is 7 percentage points above the " +
                                "Candles category median of 55%. Excluding shipping and duties.",
                        ),
                    ),
                ),
                optionMarginPct = 62.0,
                categoryMedianMarginPct = 55.0,
                marginGapPts = 7.0,
                categoryName = CATEGORY_NAME,
                peerLevel = PdpMarginFlag.PeerLevel.C3,
            ),
        )
    }

    @Test
    fun `reports a C2 peer level when the median fell back to the parent category`() {
        givenNotExcluded()
        givenMedian(peerMedianPct = 0.55, peerLevel = "C2")

        val message = resolver.resolve(request(msrpCents = 10_000L, discountedWspCents = 3_800L))

        assertThat(message!!.peerLevel).isEqualTo(PdpMarginFlag.PeerLevel.C2)
    }

    @Test
    fun `names the category in the session locale`() {
        givenNotExcluded()
        givenMedian(peerMedianPct = 0.55, peerLevel = "C3")
        categoryNames.names[CATEGORY_PATH] = "Kerzen"

        val message = resolver.resolve(request(msrpCents = 10_000L, discountedWspCents = 3_800L))

        assertThat(message!!.tooltipText!!.segments.single().content).contains("the Kerzen category median")
        assertThat(message.categoryName).isEqualTo(CATEGORY_NAME)
    }

    @Test
    fun `names the parent category when the median fell back to it`() {
        givenNotExcluded()
        givenMedian(peerMedianPct = 0.55, peerLevel = "C2")
        categoryNames.names[CATEGORY_PATH] = "Kerzen"
        categoryNames.names[PARENT_CATEGORY_PATH] = "Kerzen und Raumdüfte"

        val message = resolver.resolve(request(msrpCents = 10_000L, discountedWspCents = 3_800L))

        assertThat(message!!.tooltipText!!.segments.single().content)
            .contains("the Kerzen und Raumdüfte category median")
    }

    @Test
    fun `returns nothing for an excluded option`() {
        excludedOptionsStore.exclusions[optionToken] = true
        givenMedian(peerMedianPct = 0.55, peerLevel = "C3")

        assertThat(resolver.resolve(request(msrpCents = 10_000L, discountedWspCents = 3_800L))).isNull()
        assertThatMetric(GoodMarginFlagFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `returns nothing and counts a failure when the excluded options store throws`() {
        givenMedian(peerMedianPct = 0.55, peerLevel = "C3")

        assertThat(resolver.resolve(request(msrpCents = 10_000L, discountedWspCents = 3_800L))).isNull()
        assertThatMetric(GoodMarginFlagFailureMetric)
            .withLabels(REASON withValue Reason.EXCLUDED_OPTIONS_UNAVAILABLE)
            .hasCountOf(1)
    }

    @Test
    fun `returns nothing without a median for the category and market`() {
        givenNotExcluded()

        assertThat(resolver.resolve(request(msrpCents = 10_000L, discountedWspCents = 3_800L))).isNull()
        assertThatMetric(GoodMarginFlagFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `does not resolve prices for an excluded option or a category without a median`() {
        excludedOptionsStore.exclusions[optionToken] = true
        val excludedRequest = request(msrpCents = 10_000L, discountedWspCents = 3_800L)
            .copy(resolvePrices = { error("prices resolved for an excluded option") })
        assertThat(resolver.resolve(excludedRequest)).isNull()

        givenNotExcluded()
        val noMedianRequest = request(msrpCents = 10_000L, discountedWspCents = 3_800L)
            .copy(resolvePrices = { error("prices resolved without a median") })
        assertThat(resolver.resolve(noMedianRequest)).isNull()
    }

    @Test
    fun `returns nothing for a margin under the threshold`() {
        givenNotExcluded()
        givenMedian(peerMedianPct = 0.6, peerLevel = "C3")

        assertThat(resolver.resolve(request(msrpCents = 10_000L, discountedWspCents = 3_800L))).isNull()
    }

    @Test
    fun `returns nothing for an incomplete price pair`() {
        givenNotExcluded()
        givenMedian(peerMedianPct = 0.1, peerLevel = "C3")

        val message = resolver.resolve(
            request(msrpCents = 10_000L, discountedWspCents = 3_800L).copy(
                resolvePrices = { GoodMarginFlagPrices(msrp = null, discountedWsp = moneyOf(3_800L, "USD")) },
            ),
        )

        assertThat(message).isNull()
    }

    @ParameterizedTest
    @MethodSource("verificationSources")
    fun `calls the margin verified only when the MSRP is externally verified`(
        badgeTypes: List<VerifiedExternalPriceBadgeType>,
        expectedMarginKind: String,
    ) {
        givenNotExcluded()
        givenMedian(peerMedianPct = 0.55, peerLevel = "C3")
        verifiedExternalPriceFetcher.verifiedExternalPrices[optionToken] = badgeTypes.map { badgeType ->
            VerifiedExternalPrice(
                source = VerifiedExternalPriceSource.PRODUCT_UNIVERSE,
                externalObservedAt = DateTime(0L),
                badgeType = badgeType,
            )
        }

        val message = resolver.resolve(request(msrpCents = 10_000L, discountedWspCents = 3_800L))

        assertThat(message!!.tooltipText!!.segments.single().content)
            .startsWith("This product’s $expectedMarginKind gross margin of 62%")
    }

    @Test
    fun `uses external verifications whatever the resolved price currency, like the PDP badge`() {
        givenNotExcluded()
        givenMedian(peerMedianPct = 0.55, peerLevel = "C3")
        verifiedExternalPriceFetcher.verifiedExternalPrices[optionToken] = listOf(
            VerifiedExternalPriceBadgeType.VERIFIED_PRICE,
            VerifiedExternalPriceBadgeType.VERIFIED_WSP_PRICE,
        ).map { badgeType ->
            VerifiedExternalPrice(
                source = VerifiedExternalPriceSource.PRODUCT_UNIVERSE,
                externalObservedAt = DateTime(0L),
                badgeType = badgeType,
            )
        }

        val message = resolver.resolve(
            request(msrpCents = 10_000L, discountedWspCents = 3_800L).copy(
                resolvePrices = {
                    GoodMarginFlagPrices(msrp = moneyOf(10_000L, "CAD"), discountedWsp = moneyOf(3_800L, "CAD"))
                },
            ),
        )

        assertThat(message!!.tooltipText!!.segments.single().content)
            .startsWith("This product’s verified gross margin of 62%")
    }

    private fun givenNotExcluded() {
        excludedOptionsStore.exclusions[optionToken] = false
    }

    private fun givenMedian(peerMedianPct: Double, peerLevel: String) {
        categoryMedianStore.medians[CATEGORY_PATH to GoodMarginFlagMarket.USA] = GoodMarginFlagCategoryMedian(
            peerMedianPct = peerMedianPct,
            peerLevel = peerLevel,
            peerCategoryName = CATEGORY_NAME,
        )
    }

    private fun request(msrpCents: Long, discountedWspCents: Long): GoodMarginFlagRequest = GoodMarginFlagRequest(
        optionToken = optionToken,
        categoryPath = CATEGORY_PATH,
        market = GoodMarginFlagMarket.USA,
        resolvePrices = {
            GoodMarginFlagPrices(msrp = moneyOf(msrpCents, "USD"), discountedWsp = moneyOf(discountedWspCents, "USD"))
        },
    )

    companion object {
        @JvmStatic
        fun verificationSources(): List<Arguments> = listOf(
            Arguments.of(listOf<VerifiedExternalPriceBadgeType>(), "estimated"),
            Arguments.of(listOf(VerifiedExternalPriceBadgeType.VERIFIED_WSP_PRICE), "estimated"),
            Arguments.of(listOf(VerifiedExternalPriceBadgeType.VERIFIED_PRICE), "verified"),
            Arguments.of(
                listOf(VerifiedExternalPriceBadgeType.VERIFIED_PRICE, VerifiedExternalPriceBadgeType.VERIFIED_WSP_PRICE),
                "verified",
            ),
        )
    }
}
