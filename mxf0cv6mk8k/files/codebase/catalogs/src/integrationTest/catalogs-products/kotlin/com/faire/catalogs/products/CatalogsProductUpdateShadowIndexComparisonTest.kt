package com.faire.catalogs.products

import com.faire.badges.BadgeTestUtils
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForTitle
import com.faire.catalogs.product_listing_quality.createProductListingQualityMetrics
import com.faire.catalogs.product_listing_quality.updateListingQualityRecommendation
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentStrategyService
import com.faire.catalogs.products.search.TestCatalogsRealElasticsearchWithRealIndexerModule
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchShadowComparisonMetric
import com.faire.catalogs.products.search.metrics.ShadowComparisonOperation
import com.faire.catalogs.products.search.metrics.ShadowComparisonResult
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB_ITEM
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent.ListingQualityIssue
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.Product
import com.faire.proto.data.ProductListingQualityIssueType.LOW_IMAGE_RESOLUTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.faire.web_bridge.createWebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJobItem
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * End-to-end parity check for Stage 1 (shadow) of the update-path indexing rework (BRA4-338): updating a product
 * that carries every accumulated-field dimension must produce a new-pipeline document (build-from-proto plus
 * augmenters) that matches the calculator document the synchronous refresh writes, recorded as a MATCH on
 * [CatalogsBrandProductSearchShadowComparisonMetric] with operation UPDATE.
 *
 * Unlike the create-path parity test, non-default augmenter outputs are reachable here: the product is seeded
 * with tags, inventory signals, an active listing-quality issue, an applied listing-quality recommendation, a
 * web-bridge import-job item, a product-based collection, a non-default fulfillment strategy, and a
 * BRAND_BESTSELLER badge before the update, so all eight index augmenters run against real data and their parity
 * with the per-product calculators is proven end-to-end.
 *
 * The comparison runs inline (sample percentage defaults to 100 in tests); [TestMetricsModule] reads the
 * recorded result.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductUpdateShadowIndexComparisonTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestMetricsModule,
        Modules.override(TestCatalogsAppModule)
            .with(TestCatalogsRealElasticsearchWithRealIndexerModule, FakeAmazonDynamoDbModule(useRealDynamo = false)),
    )

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var fulfillmentStrategyService: ProductOptionFulfillmentStrategyService

    @Inject
    private lateinit var badgeTestUtils: BadgeTestUtils

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `new pipeline document matches calculator document on update of a product with accumulated state`() {
        val created = brandUser.createProduct(
            product = productBuilderProvider.get()
                .addVariations("size", "Small", "Large")
                .getDraftProduct(brand.token.id),
        ).product!!
        seedAccumulatedState(created)

        brandUser.updateProduct(created.copy(name = "Updated Product Name"))

        assertThatMetric(CatalogsBrandProductSearchShadowComparisonMetric)
            .withLabels(
                CatalogsBrandProductSearchShadowComparisonMetric.Labels.OPERATION
                    withValue ShadowComparisonOperation.UPDATE,
                CatalogsBrandProductSearchShadowComparisonMetric.Labels.RESULT
                    withValue ShadowComparisonResult.MATCH,
            )
            .recordedAtLeastOneMetric()
    }

    private fun seedAccumulatedState(product: Product) {
        val productToken = product.token!!.toToken<PRODUCT>()
        fulfillmentStrategyService.updateFulfillmentStrategies(
            product.options.map { option ->
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = option.token,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                )
            },
        )
        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(BadgeType.BRAND_BESTSELLER)))
        brandUser.createBrandProductTag(
            productToken = productToken,
            createBrandProductTagRequest = CreateBrandProductTagRequest(tagNames = listOf("tag-1", "tag-2")),
        )
        transactor.callPrimary { session ->
            inventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                isSellingFast = true,
            )
        }
        serviceEventFixture.createProductListingQualityMetrics(
            productToken = productToken,
            issues = listOf(ListingQualityIssue(type = LOW_IMAGE_RESOLUTION, active = true)),
        )
        val recommendationToken = serviceEventFixture.createListingQualityRecommendationForTitle(
            productToken = productToken,
            brandToken = brand.token,
            token = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>(),
            recommendedTitle = "Recommended Title",
            modelVersion = ModelVersion.V1,
        ).token
        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) { event ->
            event.copy(state = ProductListingQualityRecommendationState.APPLIED)
        }
        val importJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        serviceEventFixture.createWebBridgeImportJob(
            token = importJobToken,
            brandToken = brand.token,
            status = WebBridgeImportJob.Status.COMPLETED,
        )
        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate<WEB_BRIDGE_IMPORT_JOB_ITEM>(),
            importJobToken = importJobToken,
            productToken = productToken,
            sourceItemId = "item-${productToken.id}",
        )
        serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(productToken),
        )
    }
}
