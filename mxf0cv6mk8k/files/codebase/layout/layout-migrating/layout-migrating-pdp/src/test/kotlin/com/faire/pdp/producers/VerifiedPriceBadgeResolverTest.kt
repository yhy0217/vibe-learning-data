package com.faire.pdp.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.producers.VerifiedPriceBadgeResolver.resolve
import com.faire.pricing_parity.VerifiedExternalPrice
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType.VERIFIED_PRICE
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType.VERIFIED_WSP_PRICE
import com.faire.pricing_parity.VerifiedExternalPriceSource.PRODUCT_UNIVERSE
import com.faire.pricing_parity.VerifiedExternalPriceSource.SHOPIFY_INTEGRATED
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VerifiedPriceBadgeResolverTest {
    private val olderTimestamp = DateTime(1_700_000_000_000L)
    private val newerTimestamp = DateTime(1_800_000_000_000L)

    @Test
    fun `resolves MSRP-only verification`() {
        val msrpVerification = VerifiedExternalPrice(
            source = PRODUCT_UNIVERSE,
            externalObservedAt = olderTimestamp,
            badgeType = VERIFIED_PRICE,
        )

        val result = resolve(listOf(msrpVerification))!!

        with(result) {
            assertThat(isMsrpVerified).isTrue()
            assertThat(isWspVerified).isFalse()
            assertThat(verifiedAt).isEqualTo(olderTimestamp)
            assertThat(source).isEqualTo(PRODUCT_UNIVERSE)
        }
    }

    @Test
    fun `resolves WSP-only verification`() {
        val wspVerification = VerifiedExternalPrice(
            source = SHOPIFY_INTEGRATED,
            externalObservedAt = olderTimestamp,
            badgeType = VERIFIED_WSP_PRICE,
        )

        val result = resolve(listOf(wspVerification))!!

        with(result) {
            assertThat(isMsrpVerified).isFalse()
            assertThat(isWspVerified).isTrue()
            assertThat(verifiedAt).isEqualTo(olderTimestamp)
            assertThat(source).isEqualTo(SHOPIFY_INTEGRATED)
        }
    }

    @Test
    fun `resolves both MSRP and WSP verification, using the older timestamp and MSRP source`() {
        val msrpVerification = VerifiedExternalPrice(
            source = PRODUCT_UNIVERSE,
            externalObservedAt = newerTimestamp,
            badgeType = VERIFIED_PRICE,
        )
        val wspVerification = VerifiedExternalPrice(
            source = SHOPIFY_INTEGRATED,
            externalObservedAt = olderTimestamp,
            badgeType = VERIFIED_WSP_PRICE,
        )

        val result = resolve(listOf(msrpVerification, wspVerification))!!

        with(result) {
            assertThat(isMsrpVerified).isTrue()
            assertThat(isWspVerified).isTrue()
            assertThat(verifiedAt).isEqualTo(olderTimestamp)
            assertThat(source).isEqualTo(PRODUCT_UNIVERSE)
        }
    }

    @Test
    fun `returns null for an empty list`() {
        assertThat(resolve(listOf())).isNull()
    }
}
