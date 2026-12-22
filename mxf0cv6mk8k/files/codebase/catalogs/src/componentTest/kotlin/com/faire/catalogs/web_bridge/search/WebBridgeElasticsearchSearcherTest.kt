package com.faire.catalogs.web_bridge.search

import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest.WebBridgeProductSortBy
import com.faire.catalogs.proto.WebBridgeRelevancePriority
import com.faire.catalogs.web_bridge.WebBridgeModule
import com.faire.catalogs.web_bridge.service.search.WebBridgeElasticsearchSearcher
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
internal class WebBridgeElasticsearchSearcherTest {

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
    private lateinit var searcher: WebBridgeElasticsearchSearcher

    @Inject
    private lateinit var indexWriter: WebBridgeProductSearchIndexWriter

    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()

    @Test
    fun `search returns empty when no products indexed`() {
        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).isEmpty()
        assertThat(response.totalHits).isEqualTo(0)
    }

    @Test
    fun `search returns products grouped by pageToken`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1a", title = "Shirt", productOptionOrder = 0),
            createOption(pageToken = "page_1", token = "opt_1b", title = "Shirt", productOptionOrder = 1),
            createOption(pageToken = "page_2", token = "opt_2a", title = "Pants", productOptionOrder = 0),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(2)
        // totalHits should reflect the product count (2), not the option count (3).
        assertThat(response.totalHits).isEqualTo(2)

        val product1 = response.products.firstOrNull { it.pageToken == "page_1" }!!
        assertThat(product1.title).isEqualTo("Shirt")
        assertThat(product1.options).hasSize(2)
        assertThat(product1.options.map { it.pageOptionToken }).containsExactly("opt_1a", "opt_1b")

        val product2 = response.products.firstOrNull { it.pageToken == "page_2" }!!
        assertThat(product2.title).isEqualTo("Pants")
        assertThat(product2.options).hasSize(1)
    }

    @Test
    fun `search filters by brand token`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "My Product"),
            createOption(
                pageToken = "page_2",
                token = "opt_2",
                title = "Other Brand Product",
                brandToken = otherBrandToken,
            ),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().pageToken).isEqualTo("page_1")
    }

    @Test
    fun `search filters by text query`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Blue Shirt"),
            createOption(pageToken = "page_2", token = "opt_2", title = "Red Pants"),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id, query = "Shirt"),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().title).isEqualTo("Blue Shirt")
    }

    @Test
    fun `search paginates at product level`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1a", title = "AAA Product", productOptionOrder = 0),
            createOption(pageToken = "page_1", token = "opt_1b", title = "AAA Product", productOptionOrder = 1),
            createOption(pageToken = "page_2", token = "opt_2", title = "BBB Product"),
            createOption(pageToken = "page_3", token = "opt_3", title = "CCC Product"),
        )

        val page1 = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                pageSize = 2,
                from = 0,
                sortBy = WebBridgeProductSortBy.TITLE_ASC,
            ),
        )

        assertThat(page1.products).hasSize(2)

        val page2 = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                pageSize = 2,
                from = 2,
                sortBy = WebBridgeProductSortBy.TITLE_ASC,
            ),
        )

        assertThat(page2.products).hasSize(1)
    }

    @Test
    fun `search pagination is deterministic with tie-breaker sort`() {
        // All products share the same title, so primary sort (TITLE_ASC) produces ties.
        // The tie-breaker (pageToken ASC) ensures stable ordering across pages.
        indexOptions(
            createOption(pageToken = "page_b", token = "opt_b", title = "Same Title"),
            createOption(pageToken = "page_a", token = "opt_a", title = "Same Title"),
            createOption(pageToken = "page_c", token = "opt_c", title = "Same Title"),
        )

        val page1 = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                pageSize = 2,
                from = 0,
                sortBy = WebBridgeProductSortBy.TITLE_ASC,
            ),
        )
        val page2 = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                pageSize = 2,
                from = 2,
                sortBy = WebBridgeProductSortBy.TITLE_ASC,
            ),
        )

        // pageToken ASC tie-breaker: page_a, page_b, page_c
        assertThat(page1.products.map { it.pageToken }).containsExactly("page_a", "page_b")
        assertThat(page2.products.map { it.pageToken }).containsExactly("page_c")
    }

    @Test
    fun `search caps from to prevent exceeding ES result window`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Product"),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                from = 999_999,
            ),
        )

        // Should not throw — from is capped, just returns empty results
        assertThat(response.products).isEmpty()
    }

    @Test
    fun `search sorts by title ascending`() {
        indexOptions(
            createOption(pageToken = "page_z", token = "opt_z", title = "Zebra"),
            createOption(pageToken = "page_a", token = "opt_a", title = "Apple"),
            createOption(pageToken = "page_m", token = "opt_m", title = "Mango"),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                sortBy = WebBridgeProductSortBy.TITLE_ASC,
            ),
        )

        assertThat(response.products.map { it.title }).containsExactly("Apple", "Mango", "Zebra")
    }

    @Test
    fun `search maps all product fields`() {
        indexOptions(
            createOption(
                pageToken = "page_1",
                token = "opt_1",
                title = "Test Product",
                description = "A great product",
                categories = listOf("Clothing", "Shirts"),
                url = "https://example.com/product",
                heroImageUrl = "https://example.com/hero.jpg",
                sku = "SKU-123",
                imageUrls = listOf("https://example.com/img1.jpg"),
                inStock = true,
                confidenceScore = 0.85,
                priceAmountCents = 2500L,
                priceCurrency = "USD",
                bestSellerOrNewProduct = true,
                productOptionOrder = 1,
            ),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        val product = response.products.single()
        assertThat(product.pageToken).isEqualTo("page_1")
        assertThat(product.title).isEqualTo("Test Product")
        assertThat(product.description).isEqualTo("A great product")
        assertThat(product.categories).containsExactly("Clothing", "Shirts")
        assertThat(product.url).isEqualTo("https://example.com/product")
        assertThat(product.heroImageUrl).isEqualTo("https://example.com/hero.jpg")

        val option = product.options.single()
        assertThat(option.pageOptionToken).isEqualTo("opt_1")
        assertThat(option.sku).isEqualTo("SKU-123")
        assertThat(option.imageUrls).containsExactly("https://example.com/img1.jpg")
        assertThat(option.inStock).isTrue()
        assertThat(option.confidenceScore).isEqualTo(0.85)
        assertThat(option.bestSellerOrNewProduct).isTrue()
        assertThat(option.price?.amountCents).isEqualTo(2500L)
        assertThat(option.price?.currency).isEqualTo("USD")
        assertThat(option.productOptionOrder).isEqualTo(1)
        assertThat(option.isSkipped).isFalse()
    }

    @Test
    fun `search excludes skipped products by default`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Normal Product"),
            createOption(pageToken = "page_2", token = "opt_2", title = "Skipped Product", isSkipped = true),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().title).isEqualTo("Normal Product")
    }

    @Test
    fun `search includes skipped products when includeSkipped is true`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Normal Product"),
            createOption(pageToken = "page_2", token = "opt_2", title = "Skipped Product", isSkipped = true),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                includeSkipped = true,
            ),
        )

        assertThat(response.products).hasSize(2)
    }

    @Test
    fun `search excludes non-visible products by default`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Visible", rtlShouldBeVisible = true),
            createOption(pageToken = "page_2", token = "opt_2", title = "Not Visible", rtlShouldBeVisible = false),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().title).isEqualTo("Visible")
    }

    @Test
    fun `search includes non-visible products when includeNonVisible is true`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Visible", rtlShouldBeVisible = true),
            createOption(pageToken = "page_2", token = "opt_2", title = "Not Visible", rtlShouldBeVisible = false),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                includeNonVisible = true,
            ),
        )

        assertThat(response.products).hasSize(2)
    }

    @Test
    fun `search excludes non-finalized products by default`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Finalized", rtlIsFinalized = true),
            createOption(pageToken = "page_2", token = "opt_2", title = "Not Finalized", rtlIsFinalized = false),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().title).isEqualTo("Finalized")
    }

    @Test
    fun `search includes non-finalized products when includeNonVisible is true`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Finalized", rtlIsFinalized = true),
            createOption(pageToken = "page_2", token = "opt_2", title = "Not Finalized", rtlIsFinalized = false),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                includeNonVisible = true,
            ),
        )

        assertThat(response.products).hasSize(2)
    }

    @Test
    fun `search excludes products with null rtlShouldBeVisible by default`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Visible", rtlShouldBeVisible = true),
            createOption(pageToken = "page_2", token = "opt_2", title = "Null Visible", rtlShouldBeVisible = null),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().title).isEqualTo("Visible")
    }

    @Test
    fun `search excludes products with null rtlIsFinalized by default`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Finalized", rtlIsFinalized = true),
            createOption(pageToken = "page_2", token = "opt_2", title = "Null Finalized", rtlIsFinalized = null),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().title).isEqualTo("Finalized")
    }

    @Test
    fun `search excludes products with null rtlRanking by default`() {
        indexOptions(
            createOption(pageToken = "page_1", token = "opt_1", title = "Ranked", rtlRanking = 1),
            createOption(pageToken = "page_2", token = "opt_2", title = "Null Ranked", rtlRanking = null),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().title).isEqualTo("Ranked")
    }

    @Test
    fun `search excludes products with null relevancePriority by default`() {
        indexOptions(
            createOption(
                pageToken = "page_1",
                token = "opt_1",
                title = "Has Priority",
                relevancePriority = WebBridgeRelevancePriority.MEDIUM,
            ),
            createOption(
                pageToken = "page_2",
                token = "opt_2",
                title = "Null Priority",
                relevancePriority = null,
            ),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().title).isEqualTo("Has Priority")
    }

    @Test
    fun `search sorts by RTL ranking by default`() {
        indexOptions(
            createOption(pageToken = "page_c", token = "opt_c", title = "Low Priority", rtlRanking = 30),
            createOption(pageToken = "page_a", token = "opt_a", title = "High Priority", rtlRanking = 10),
            createOption(pageToken = "page_b", token = "opt_b", title = "Medium Priority", rtlRanking = 20),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        assertThat(response.products.map { it.title }).containsExactly(
            "High Priority",
            "Medium Priority",
            "Low Priority",
        )
    }

    @Test
    fun `search filters by onFaire when set true`() {
        indexOptions(
            createOption(pageToken = "page_a", token = "opt_a", title = "On Faire", hasSameProduct = true),
            createOption(pageToken = "page_b", token = "opt_b", title = "Not On Faire", hasSameProduct = false),
            createOption(pageToken = "page_c", token = "opt_c", title = "Unknown Match", hasSameProduct = null),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id, onFaire = true),
        )

        assertThat(response.products.map { it.pageToken }).containsExactly("page_a")
    }

    @Test
    fun `search filters by onFaire when set false`() {
        indexOptions(
            createOption(pageToken = "page_a", token = "opt_a", title = "On Faire", hasSameProduct = true),
            createOption(pageToken = "page_b", token = "opt_b", title = "Not On Faire", hasSameProduct = false),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id, onFaire = false),
        )

        assertThat(response.products.map { it.pageToken }).containsExactly("page_b")
    }

    @Test
    fun `search filters by relevancePriorities`() {
        indexOptions(
            createOption(
                pageToken = "page_a",
                token = "opt_a",
                title = "Top",
                relevancePriority = WebBridgeRelevancePriority.TOP,
            ),
            createOption(
                pageToken = "page_b",
                token = "opt_b",
                title = "Medium",
                relevancePriority = WebBridgeRelevancePriority.MEDIUM,
            ),
            createOption(
                pageToken = "page_c",
                token = "opt_c",
                title = "Low",
                relevancePriority = WebBridgeRelevancePriority.LOW,
            ),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                relevancePriorities = listOf(
                    WebBridgeRelevancePriority.TOP,
                    WebBridgeRelevancePriority.LOW,
                ),
            ),
        )

        assertThat(response.products.map { it.pageToken }).containsExactlyInAnyOrder("page_a", "page_c")
    }

    @Test
    fun `search filters by relevanceClusters`() {
        indexOptions(
            createOption(pageToken = "page_a", token = "opt_a", title = "Alpha", relevanceCluster = "cluster_alpha"),
            createOption(pageToken = "page_b", token = "opt_b", title = "Beta", relevanceCluster = "cluster_beta"),
            createOption(pageToken = "page_c", token = "opt_c", title = "Gamma", relevanceCluster = "cluster_gamma"),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                relevanceClusters = listOf("cluster_alpha", "cluster_gamma"),
            ),
        )

        assertThat(response.products.map { it.pageToken }).containsExactlyInAnyOrder("page_a", "page_c")
    }

    @Test
    fun `search filters by runToken`() {
        indexOptions(
            createOption(pageToken = "page_a", token = "opt_a", title = "Run 1", runToken = "run_1"),
            createOption(pageToken = "page_b", token = "opt_b", title = "Run 2", runToken = "run_2"),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id, runToken = "run_1"),
        )

        assertThat(response.products.map { it.pageToken }).containsExactly("page_a")
    }

    @Test
    fun `search sorts by MOST_RELEVANT puts lowest rtlRanking first`() {
        indexOptions(
            createOption(pageToken = "page_c", token = "opt_c", title = "Lowest Priority", rtlRanking = 30),
            createOption(pageToken = "page_a", token = "opt_a", title = "Highest Priority", rtlRanking = 10),
            createOption(pageToken = "page_b", token = "opt_b", title = "Middle Priority", rtlRanking = 20),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                sortBy = WebBridgeProductSortBy.MOST_RELEVANT,
            ),
        )

        assertThat(response.products.map { it.title }).containsExactly(
            "Highest Priority",
            "Middle Priority",
            "Lowest Priority",
        )
    }

    @Test
    fun `search sorts by SCRAPED_AT_DESC puts newest first`() {
        indexOptions(
            createOption(pageToken = "page_c", token = "opt_c", title = "Oldest", firstScrapedAt = 1_000L),
            createOption(pageToken = "page_a", token = "opt_a", title = "Newest", firstScrapedAt = 3_000L),
            createOption(pageToken = "page_b", token = "opt_b", title = "Middle", firstScrapedAt = 2_000L),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                sortBy = WebBridgeProductSortBy.SCRAPED_AT_DESC,
            ),
        )

        assertThat(response.products.map { it.title }).containsExactly("Newest", "Middle", "Oldest")
    }

    @Test
    fun `search sorts by SCRAPED_AT_ASC puts oldest first`() {
        indexOptions(
            createOption(pageToken = "page_c", token = "opt_c", title = "Oldest", firstScrapedAt = 1_000L),
            createOption(pageToken = "page_a", token = "opt_a", title = "Newest", firstScrapedAt = 3_000L),
            createOption(pageToken = "page_b", token = "opt_b", title = "Middle", firstScrapedAt = 2_000L),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(
                brandToken = brandToken.id,
                sortBy = WebBridgeProductSortBy.SCRAPED_AT_ASC,
            ),
        )

        assertThat(response.products.map { it.title }).containsExactly("Oldest", "Middle", "Newest")
    }

    @Test
    fun `search returns relevancePriority and relevanceCluster on response`() {
        indexOptions(
            createOption(
                pageToken = "page_1",
                token = "opt_1",
                title = "Top Match",
                relevancePriority = WebBridgeRelevancePriority.TOP,
                relevanceCluster = "cluster_alpha",
                runToken = "run_xyz",
            ),
        )

        val response = searcher.search(
            brandToken,
            SearchWebBridgeProductsRpcRequest(brandToken = brandToken.id),
        )

        val product = response.products.single()
        assertThat(product.relevancePriority).isEqualTo(WebBridgeRelevancePriority.TOP)
        assertThat(product.relevanceCluster).isEqualTo("cluster_alpha")
    }

    private fun indexOptions(vararg options: IndexedWebBridgeProduct) {
        indexWriter.create(options.toList(), forceFlush = true)
        indexWriter.refreshIndex()
    }

    private fun createOption(
        pageToken: String = "page_default",
        token: String = "opt_default",
        title: String = "Default Title",
        description: String? = null,
        categories: List<String> = listOf(),
        imageUrls: List<String> = listOf(),
        url: String = "https://example.com",
        heroImageUrl: String? = null,
        sku: String? = null,
        inStock: Boolean? = null,
        confidenceScore: Double? = null,
        faireProductToken: String? = null,
        faireProductOptionToken: String? = null,
        bestSellerOrNewProduct: Boolean? = null,
        priceAmountCents: Long? = null,
        priceCurrency: String? = null,
        productOptionOrder: Int? = null,
        brandToken: Token<BRAND> = this.brandToken,
        isSkipped: Boolean = false,
        rtlShouldBeVisible: Boolean? = true,
        rtlRanking: Int? = 0,
        rtlIsFinalized: Boolean? = true,
        hasSameProduct: Boolean? = null,
        // Default to a non-null value so visibility-by-default tests don't get filtered out by
        // buildVisibleFilter's exists(RELEVANCE_PRIORITY) check. Tests that exercise null behavior
        // pass `relevancePriority = null` explicitly.
        relevancePriority: WebBridgeRelevancePriority? = WebBridgeRelevancePriority.MEDIUM,
        relevanceCluster: String? = null,
        runToken: String? = null,
        firstScrapedAt: Long? = null,
    ): IndexedWebBridgeProduct {
        return IndexedWebBridgeProduct(
            token = token,
            brandToken = brandToken.id,
            title = title,
            description = description,
            categories = categories,
            imageUrls = imageUrls,
            priceAmountCents = priceAmountCents,
            priceCurrency = priceCurrency,
            sku = sku,
            inStock = inStock,
            options = listOf(),
            url = url,
            pageToken = pageToken,
            canonicalCrawlToken = null,
            bestSellerOrNewProduct = bestSellerOrNewProduct,
            heroImageUrl = heroImageUrl,
            productOptionOrder = productOptionOrder,
            rtlShouldBeVisible = rtlShouldBeVisible,
            rtlRanking = rtlRanking,
            rtlIsInitialRtl = null,
            rtlCrawlSequenceNumber = null,
            rtlIsFinalized = rtlIsFinalized,
            rtlFreezeAt = null,
            isSkipped = isSkipped,
            hasSameProduct = hasSameProduct,
            faireProductToken = faireProductToken,
            faireProductOptionToken = faireProductOptionToken,
            confidenceScore = confidenceScore,
            similarityScore = null,
            edgeCaseTag = null,
            imageError = null,
            entityResolutionCreatedAt = null,
            relevancePriority = relevancePriority,
            relevanceCluster = relevanceCluster,
            runToken = runToken,
            firstScrapedAt = firstScrapedAt,
            indexedAt = 0L,
        )
    }
}
