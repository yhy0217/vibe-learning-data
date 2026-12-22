package com.faire.catalogs.web_bridge.search.sync

import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcResponse
import com.faire.catalogs.web_bridge.WebBridgeModule
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeEntityResolutionData
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeEntityResolutionDataProvider
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeParserDataProvider
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeParserProductData
import com.faire.catalogs.web_bridge.createWebBridgeSkippedProduct
import com.faire.catalogs.web_bridge.service.search.WebBridgeElasticsearchSearcher
import com.faire.catalogs.web_bridge.service.search.indexer.WebBridgeProductSearchIndexWriter
import com.faire.catalogs.web_bridge.service.search.sync.WebBridgeProductSearchIndexRefresher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.amazonsqs.InMemorySqsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.proto.rfc3339.Timestamp
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeProductSearchIndexRefresherIntegrationTest {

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

    @Inject private lateinit var refresher: WebBridgeProductSearchIndexRefresher
    @Inject private lateinit var parserDataProvider: WebBridgeParserDataProvider
    @Inject private lateinit var entityResolutionDataProvider: WebBridgeEntityResolutionDataProvider
    @Inject private lateinit var dynamoDBTableFactory: DynamoDBTableFactory
    @Inject private lateinit var indexWriter: WebBridgeProductSearchIndexWriter
    @Inject private lateinit var searcher: WebBridgeElasticsearchSearcher
    @Inject private lateinit var serviceEventFixture: ServiceEventFixture
    @Inject private lateinit var clock: Clock

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.recreateTableFor(parserDataProvider)
        dynamoDBTableFactory.recreateTableFor(entityResolutionDataProvider)
    }

    @Test
    fun `indexes importable products`() {
        val pageOptionToken = "pot_1"
        val parserKey = WebBridgeParserDataProvider.ParserProductKey(brandToken, pageOptionToken)
        val entityResolutionKey = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(
            brandToken,
            pageOptionToken,
        )
        writeProduct(pageOptionToken, isMatch = false)

        refresher.refreshAllBrandProducts(brandToken)
        indexWriter.refreshIndex()

        assertThat(search(includeNonVisible = true).products.flatMap { it.options }.map { it.pageOptionToken })
            .containsExactly(pageOptionToken)
        assertThat(parserDataProvider.getIfCached(listOf(parserKey))).isEmpty()
        assertThat(entityResolutionDataProvider.getIfCached(listOf(entityResolutionKey))).isEmpty()
    }

    @Test
    fun `does not index matched products`() {
        writeProduct("pot_matched", isMatch = true)

        refresher.refreshAllBrandProducts(brandToken)
        indexWriter.refreshIndex()

        assertThat(search(includeNonVisible = true).products).isEmpty()
    }

    @Test
    fun `indexes skipped products with isSkipped flag and excludes them from default search`() {
        writeProduct("pot_skipped", isMatch = false)
        serviceEventFixture.createWebBridgeSkippedProduct(
            brandToken = brandToken,
            pageOptionToken = "pot_skipped",
        )

        refresher.refreshAllBrandProducts(brandToken)
        indexWriter.refreshIndex()

        assertThat(
            search(includeSkipped = true, includeNonVisible = true).products
                .flatMap { it.options }
                .map { it.pageOptionToken },
        ).containsExactly("pot_skipped")
        assertThat(search(includeNonVisible = true).products).isEmpty()
    }

    private fun search(
        includeSkipped: Boolean = false,
        includeNonVisible: Boolean = false,
    ): SearchWebBridgeProductsRpcResponse = searcher.search(
        brandToken,
        SearchWebBridgeProductsRpcRequest(
            brandToken = brandToken.id,
            includeSkipped = includeSkipped,
            includeNonVisible = includeNonVisible,
        ),
    )

    private fun writeProduct(pageOptionToken: String, isMatch: Boolean) {
        parserDataProvider.putItem(
            WebBridgeParserDataProvider.ParserProductKey(brandToken, pageOptionToken),
            WebBridgeParserProductData(
                pageUrl = "page_$pageOptionToken",
                url = "https://example.com/$pageOptionToken",
                title = "Test Product",
                description = null,
                categories = listOf(),
                imageUrls = listOf(),
                price = null,
                inStock = null,
                sku = null,
                options = listOf(),
                sortKey = pageOptionToken,
                canonicalCrawlToken = "crawl_token",
                isCanonical = true,
                bestSellerOrNewProduct = null,
            ),
        )
        entityResolutionDataProvider.putItem(
            WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, pageOptionToken),
            WebBridgeEntityResolutionData(
                brandToken = brandToken,
                pageOptionToken = pageOptionToken,
                pageToken = "page_$pageOptionToken",
                hasSameProduct = isMatch,
                isMatch = isMatch,
                faireProductToken = null,
                faireProductOptionToken = null,
                edgeCaseTag = null,
                imageError = null,
                createdAt = Timestamp(seconds = clock.currentTimeMillis() / 1000),
                similarityScore = null,
                confidenceScore = 0.0,
                canonicalCrawlToken = "crawl_token",
            ),
        )
    }
}
