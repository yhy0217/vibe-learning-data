package com.faire.catalogs.web_bridge.search

import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.proto.WebBridgeRelevancePriority
import com.faire.catalogs.web_bridge.WebBridgeModule
import com.faire.catalogs.web_bridge.service.search.WebBridgeInStockLookup
import com.faire.catalogs.web_bridge.service.search.indexer.WebBridgeProductSearchIndexWriter
import com.faire.catalogs.web_bridge.service.search.schemas.IndexedWebBridgeProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.amazonsqs.InMemorySqsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeInStockLookupTest {

    @MiskTestModule
    val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
        object : KAbstractModule() {
            override fun configure() {
                install(InMemorySqsModule)
                install(WebBridgeModule)
            }
        },
    )

    @Inject
    private lateinit var lookup: WebBridgeInStockLookup

    @Inject
    private lateinit var indexWriter: WebBridgeProductSearchIndexWriter

    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()

    @Test
    fun `returns empty when input is empty`() {
        // Even if the index has in-stock matches for the brand, an empty input list returns empty
        // without an ES round-trip.
        indexOptions(option(faireOptionToken = "opt_a", inStock = true))

        val result = lookup.findInStockFaireProductOptionTokens(brandToken, listOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns only faire option tokens marked inStock=true`() {
        indexOptions(
            option(faireOptionToken = "opt_in", inStock = true),
            option(faireOptionToken = "opt_out", inStock = false),
            option(faireOptionToken = "opt_unknown", inStock = null),
        )

        val result = lookup.findInStockFaireProductOptionTokens(
            brandToken,
            listOf("opt_in", "opt_out", "opt_unknown"),
        )

        assertThat(result).containsExactly("opt_in")
    }

    @Test
    fun `filters out faire option tokens not in the input list even when inStock=true`() {
        indexOptions(
            option(faireOptionToken = "opt_requested", inStock = true),
            option(faireOptionToken = "opt_not_requested", inStock = true),
        )

        val result = lookup.findInStockFaireProductOptionTokens(brandToken, listOf("opt_requested"))

        assertThat(result).containsExactly("opt_requested")
    }

    @Test
    fun `does not return faire option tokens from a different brand`() {
        indexOptions(
            option(faireOptionToken = "opt_a", inStock = true, brandToken = brandToken),
            option(faireOptionToken = "opt_b", inStock = true, brandToken = otherBrandToken),
        )

        val result = lookup.findInStockFaireProductOptionTokens(brandToken, listOf("opt_a", "opt_b"))

        assertThat(result).containsExactly("opt_a")
    }

    @Test
    fun `de-duplicates when multiple crawled docs share the same faire option token`() {
        // A Faire option can map to multiple crawled page options (duplicate listings). Any in-stock
        // doc is sufficient, and the result is a de-duplicated set.
        indexOptions(
            option(pageToken = "page_1", faireOptionToken = "opt_dup", inStock = true),
            option(pageToken = "page_2", faireOptionToken = "opt_dup", inStock = true),
        )

        val result = lookup.findInStockFaireProductOptionTokens(brandToken, listOf("opt_dup"))

        assertThat(result).containsExactly("opt_dup")
    }

    @Test
    fun `includes skipped and non-visible documents`() {
        // false_oos detection must not be filtered out by the WebBridge crawl's visibility/skip
        // flags — those control the brand-facing review UI, not whether the option is in stock.
        indexOptions(
            option(faireOptionToken = "opt_skipped", inStock = true, isSkipped = true),
            option(faireOptionToken = "opt_not_visible", inStock = true, rtlShouldBeVisible = false),
        )

        val result = lookup.findInStockFaireProductOptionTokens(
            brandToken,
            listOf("opt_skipped", "opt_not_visible"),
        )

        assertThat(result).containsExactlyInAnyOrder("opt_skipped", "opt_not_visible")
    }

    @Test
    fun `returns empty when no documents match the requested faire option tokens`() {
        indexOptions(option(faireOptionToken = "opt_other", inStock = true))

        val result = lookup.findInStockFaireProductOptionTokens(brandToken, listOf("opt_missing"))

        assertThat(result).isEmpty()
    }

    private fun indexOptions(vararg options: IndexedWebBridgeProduct) {
        indexWriter.create(options.toList(), forceFlush = true)
        indexWriter.refreshIndex()
    }

    private fun option(
        faireOptionToken: String,
        inStock: Boolean?,
        pageToken: String = "page_$faireOptionToken",
        brandToken: Token<BRAND> = this.brandToken,
        isSkipped: Boolean = false,
        rtlShouldBeVisible: Boolean? = true,
    ): IndexedWebBridgeProduct = IndexedWebBridgeProduct(
        token = pageToken,
        brandToken = brandToken.id,
        title = "title",
        description = null,
        categories = listOf(),
        imageUrls = listOf(),
        priceAmountCents = null,
        priceCurrency = null,
        sku = null,
        inStock = inStock,
        options = listOf(),
        url = "https://example.com/$pageToken",
        pageToken = pageToken,
        canonicalCrawlToken = null,
        bestSellerOrNewProduct = null,
        heroImageUrl = null,
        productOptionOrder = 0,
        rtlShouldBeVisible = rtlShouldBeVisible,
        rtlRanking = 0,
        rtlIsInitialRtl = null,
        rtlCrawlSequenceNumber = null,
        rtlIsFinalized = true,
        rtlFreezeAt = null,
        isSkipped = isSkipped,
        hasSameProduct = true,
        faireProductToken = null,
        faireProductOptionToken = faireOptionToken,
        confidenceScore = null,
        similarityScore = null,
        edgeCaseTag = null,
        imageError = null,
        entityResolutionCreatedAt = null,
        relevancePriority = WebBridgeRelevancePriority.MEDIUM,
        relevanceCluster = null,
        runToken = null,
        firstScrapedAt = null,
        indexedAt = 0L,
    )
}
