package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pricing_parity.VerifiedExternalPrice
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType
import com.faire.pricing_parity.VerifiedExternalPriceFetcher
import com.faire.pricing_parity.VerifiedExternalPriceSource
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VerifiedPriceBadgeProducerTest {
    private val verifiedExternalPriceFetcher = mockk<VerifiedExternalPriceFetcher>()
    private val producer = VerifiedPriceBadgeProducer(verifiedExternalPriceFetcher)

    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val constituentToken = Token.generate<PRODUCT_OPTION>()

    private val verifiedPrice = VerifiedExternalPrice(
        source = VerifiedExternalPriceSource.SHOPIFY_INTEGRATED,
        externalObservedAt = DateTime(0L),
        badgeType = VerifiedExternalPriceBadgeType.VERIFIED_PRICE,
    )

    private val product = Product(options = listOf(ProductOption(token = optionToken.id)))

    @Test
    fun `produces an empty map when no option has a verified price`() {
        stubFetch(setOf(optionToken), mapOf())

        val result = producer.produces(product, prepacksData())

        assertThat(result.verifiedExternalPrices).isEmpty()
    }

    @Test
    fun `produces verified prices for the product's own options`() {
        stubFetch(setOf(optionToken), mapOf(optionToken to listOf(verifiedPrice)))

        val result = producer.produces(product, prepacksData())

        assertThat(result.verifiedExternalPrices).isEqualTo(mapOf(optionToken to listOf(verifiedPrice)))
    }

    /**
     * A prepack's constituent option token is not among [Product.options], so it is only reachable through the
     * prepack collection. Without it the badge would silently vanish on prepack-only products.
     */
    @Test
    fun `produces verified prices for prepack constituents that are not product options`() {
        val prepackOnlyProduct = Product(options = listOf())
        stubFetch(setOf(constituentToken), mapOf(constituentToken to listOf(verifiedPrice)))

        val result = producer.produces(
            prepackOnlyProduct,
            prepacksData(published = listOf(prepackContaining(constituentToken))),
        )

        assertThat(result.verifiedExternalPrices).isEqualTo(mapOf(constituentToken to listOf(verifiedPrice)))
    }

    /**
     * The stub matches on the exact token set, so passing anything other than the union leaves the call unstubbed
     * and fails the test. That is the behaviour worth pinning: one fetch covers both sources.
     */
    @Test
    fun `fetches the union of product options and prepack constituents`() {
        stubFetch(
            setOf(optionToken, constituentToken),
            mapOf(optionToken to listOf(verifiedPrice), constituentToken to listOf(verifiedPrice)),
        )

        val result = producer.produces(
            product,
            prepacksData(published = listOf(prepackContaining(constituentToken))),
        )

        assertThat(result.verifiedExternalPrices).containsOnlyKeys(optionToken, constituentToken)
    }

    /**
     * Only published prepacks are fetched. The exact-set stub is what enforces it — including the draft
     * constituent would leave the call unstubbed and throw.
     */
    @Test
    fun `does not fetch constituents of draft prepacks`() {
        val draftConstituentToken = Token.generate<PRODUCT_OPTION>()
        stubFetch(setOf(optionToken), mapOf(optionToken to listOf(verifiedPrice)))

        val result = producer.produces(
            product,
            prepacksData(draft = listOf(prepackContaining(draftConstituentToken))),
        )

        assertThat(result.verifiedExternalPrices).containsOnlyKeys(optionToken)
    }

    private fun stubFetch(
        expectedTokens: Set<Token<PRODUCT_OPTION>>,
        result: Map<Token<PRODUCT_OPTION>, List<VerifiedExternalPrice>>,
    ) {
        every { verifiedExternalPriceFetcher.fetch(expectedTokens) } returns result
    }

    private fun prepacksData(
        published: List<ProductCollection> = listOf(),
        draft: List<ProductCollection> = listOf(),
    ): PrepacksProducer.PrepacksData = PrepacksProducer.PrepacksData(
        publishedPrepacks = published,
        draftPrepacks = draft,
    )

    private fun prepackContaining(optionToken: Token<PRODUCT_OPTION>): ProductCollection = ProductCollection(
        items = listOf(ProductCollectionItem(productOptionToken = optionToken.id)),
    )
}
