package com.faire.catalogs.products.search.indexer

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForTitle
import com.faire.catalogs.product_listing_quality.createProductListingQualityMetrics
import com.faire.catalogs.product_listing_quality.updateListingQualityRecommendation
import com.faire.catalogs.products.createBrandProductTag
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.BESTSELLER
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.CORE_DATA
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.DORMANT_STATUS
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.FULL
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.INVENTORY_SIGNALS
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.INVENTORY_UNITS
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.LISTING_QUALITY_ISSUES
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.LISTING_QUALITY_RECOMMENDATIONS
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.PRODUCT_COLLECTIONS
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.PRODUCT_TAGS
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.PUBLISH_READINESS
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.RELATIVE_POSITION
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.WEB_BRIDGE
import com.faire.catalogs.products.search.indexer.service.CatalogsBrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.service.IndexedProductAugmenterCollection
import com.faire.catalogs.products.search.indexer.service.IndexedProductBuilder
import com.faire.catalogs.products.search.indexer.service.IndexedProductShadowComparator
import com.faire.catalogs.products.search.indexer.service.SyncIndexRefreshResult
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProductOption
import com.faire.catalogs.products.service.ProductManager
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent.ListingQualityIssue
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.products.createAdminDelistedProduct
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.vendor.elastic.elasticsearch.BypassElasticsearchQueryCountCheck
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.concurrent.TimeUnit

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexRefresherComponentTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
    )

    @Inject
    private lateinit var catalogsBrandProductSearchIndexRefresher: CatalogsBrandProductSearchIndexRefresher

    @Inject
    private lateinit var catalogsElasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandTestScenarioFactory: BrandProductSearchIndexRefresherScenario.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productManager: ProductManager

    @Inject
    private lateinit var indexedProductBuilder: IndexedProductBuilder

    @Inject
    private lateinit var indexedProductAugmenterCollection: IndexedProductAugmenterCollection

    @Inject
    private lateinit var indexedProductShadowComparator: IndexedProductShadowComparator

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var baseProduct: Product
    private lateinit var secondaryProduct: Product
    private lateinit var perStyleMinOrderQuantityProduct: Product
    private lateinit var productWithVariations: Product

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(brandTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        baseProduct = testScenario.baseProduct
        secondaryProduct = testScenario.secondaryProduct
        perStyleMinOrderQuantityProduct = testScenario.perStyleMinOrderQuantityProduct
        productWithVariations = testScenario.productWithVariations
    }

    @Test
    fun `refresh index removes non-searchable product during full update`() {
        val productToken = createAndIndexProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
        brandUser.deleteProduct(productToken)
        refreshIndex(productToken, FULL)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `refresh index removes non-searchable product during is_searchable update`() {
        val productToken = createAndIndexProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
        brandUser.deleteProduct(productToken)
        refreshIndex(productToken, UpdateScope.IS_SEARCHABLE)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `refresh index removes non-searchable product during core update`() {
        val productToken = createAndIndexProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
        brandUser.deleteProduct(productToken)
        refreshIndex(productToken, CORE_DATA)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `refresh index removes non-searchable product during product tags update`() {
        val productToken = createAndIndexProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
        brandUser.deleteProduct(productToken)
        refreshIndex(productToken, PRODUCT_TAGS)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `refresh index removes non-searchable product during inventory units update`() {
        val productToken = createAndIndexProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
        brandUser.deleteProduct(productToken)
        refreshIndex(productToken, INVENTORY_UNITS)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `refresh index removes non-searchable product during listing quality issues update`() {
        val productToken = createAndIndexProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
        brandUser.deleteProduct(productToken)
        refreshIndex(productToken, LISTING_QUALITY_ISSUES)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `refresh index removes non-searchable product during listing quality recommendations update`() {
        val productToken = createAndIndexProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
        brandUser.deleteProduct(productToken)
        refreshIndex(productToken, LISTING_QUALITY_RECOMMENDATIONS)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `refresh index removes non-searchable product during core data update`() {
        val productToken = createAndIndexProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
        brandUser.deleteProduct(productToken)
        refreshIndex(productToken, CORE_DATA)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `refresh index removes non-searchable product during product collections update`() {
        val productToken = createAndIndexProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
        brandUser.deleteProduct(productToken)
        refreshIndex(productToken, PRODUCT_COLLECTIONS)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `refresh index full indexes new product with all fields`() {
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
        val product = baseProduct
        refreshIndex(product.token!!, FULL)
        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = product.toIndexedProduct(),
        )
    }

    @Test
    fun `refresh index multiple products together`() {
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
        val product1 = baseProduct
        val product2 = secondaryProduct

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
        val currentTime = clock.currentTimeMillis()
        catalogsBrandProductSearchIndexRefresher.refreshIndexes(
            requests = listOf(
                IndexUpdateRequest.of(
                    productToken = product1.token!!.toToken(),
                    eventTimestampMillis = currentTime,
                    FULL,
                ),
                IndexUpdateRequest.of(
                    productToken = product2.token!!.toToken(),
                    eventTimestampMillis = currentTime,
                    FULL,
                ),
            ),
            eventTimestampMillis = currentTime,
            jobProcessingStartTimeMillis = currentTime,
            mode = IndexRefreshMode.ASYNC,
        )
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(2)
    }

    @Test
    fun `refresh index core indexes an existing product`() {
        val product = baseProduct
        refreshIndex(product.token!!, FULL)

        val taxonomyTypeToken = taxonomyTypeTestUtils.createTaxonomyTypeWithName("Mug")
        clock.advance(1, TimeUnit.DAYS) // for new updated at time

        brandUser.createBrandProductTag(
            productToken = product.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("updated-tag"),
            ),
        ).brandProductTags.map { it.token!! }.single()

        val updatedProduct = brandUser.updateProduct(
            product = product.toBrandProductUpdate().copy(
                // lifecycleState and state need to remain "published" to keep product searchable
                // brand token cannot be changed
                // created at cannot be changed
                expectedShipDate = DateTime(2020, 1, 1, 0, 0).millis,
                name = "Updated Name",
                taxonomyType = TaxonomyType(token = taxonomyTypeToken.id),
                backorderedUntilDate = DateTime(2021, 1, 1, 0, 0).millis,
                preorderable = true,
                variationMap = ProductVariationMap(listOf(ProductVariationMap.Entry("Color", listOf("red")))),
                options = listOf(
                    product.options.first().toBrandProductOptionUpdate().copy(
                        variations = listOf(ProductVariation("Color", "red")),
                    ),
                ),
            ),
        ).product!!

        refreshIndex(product.token!!, CORE_DATA)

        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = updatedProduct.toIndexedProduct(
                overrideUpdatedAt = clock.currentTimeMillis(),
                overrideBrandProductTags = listOf(), // not part of CORE_DATA update
            ),
        )
    }

    @Test
    fun `refresh index brand product tags indexes an existing product`() {
        val product = baseProduct
        refreshIndex(product.token!!, FULL)

        // name and new updated at will be ignored as it's not part of PRODUCT_TAGS scope
        clock.advance(1, TimeUnit.DAYS)
        brandUser.updateProduct(product = product.toBrandProductUpdate().copy(name = "Updated Name"))

        val updatedBrandTag = brandUser.createBrandProductTag(
            productToken = product.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("updated-tag"),
            ),
        ).brandProductTags.map { it.token!! }.single()

        refreshIndex(product.token!!, PRODUCT_TAGS)

        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = product.toIndexedProduct(
                overrideBrandProductTags = listOf(updatedBrandTag),
            ),
        )
    }

    @Test
    fun `refresh index inventory units indexes an existing product`() {
        val product = baseProduct
        refreshIndex(product.token!!, FULL)

        // name and new updated at will be ignored as it's not part of INVENTORY_UNITS scope
        clock.advance(1, TimeUnit.DAYS)
        brandUser.updateProduct(
            product = product.toBrandProductUpdate().copy(
                name = "Updated Name",
                options = listOf(
                    product.options.first().toBrandProductOptionUpdate().copy(
                        availableUnits = 100L,
                    ),
                ),
            ),
        )

        refreshIndex(product.token!!, INVENTORY_UNITS)

        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = product.toIndexedProduct(
                overrideTotalOnHandQuantity = 100L,
                overrideTotalAvailableQuantity = 100L,
            ),
        )
    }

    @Test
    fun `refresh index listing quality issues indexes an existing product`() {
        val product = baseProduct
        refreshIndex(product.token!!, FULL)

        // name and updated at are out of scope changes
        clock.advance(1, TimeUnit.DAYS)
        brandUser.updateProduct(product = product.toBrandProductUpdate().copy(name = "Updated Name"))

        serviceEventFixture.createProductListingQualityMetrics(
            productToken = product.token!!.toToken(),
            issues = listOf(
                ListingQualityIssue(type = ProductListingQualityIssueType.SHORT_DESCRIPTION, active = true),
            ),
        )
        refreshIndex(product.token!!, LISTING_QUALITY_ISSUES)

        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = product.toIndexedProduct(
                overrideListingQualityIssues = listOf(ProductListingQualityIssueType.SHORT_DESCRIPTION),
            ),
        )
    }

    @Test
    fun `refresh index listing quality recommendations indexes an existing product`() {
        val product = baseProduct
        refreshIndex(product.token!!, FULL)

        // name and new updated at will be ignored as it's not part of INVENTORY_UNITS scope
        clock.advance(1, TimeUnit.DAYS)
        brandUser.updateProduct(
            product = product.toBrandProductUpdate().copy(
                name = "Updated Name",
                options = listOf(
                    product.options.first().toBrandProductOptionUpdate().copy(
                        availableUnits = 100L,
                    ),
                ),
            ),
        )

        val recommendation = serviceEventFixture.createListingQualityRecommendationForTitle(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            token = Token.generate(),
            recommendedTitle = "Recommended Title",
            modelVersion = ModelVersion.V1,
        )
        serviceEventFixture.updateListingQualityRecommendation(recommendation.token) { event ->
            event.copy(state = ProductListingQualityRecommendationState.APPLIED)
        }
        refreshIndex(product.token!!, LISTING_QUALITY_RECOMMENDATIONS)

        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = product.toIndexedProduct(
                overrideListingQualityRecommendations = listOf(
                    ProductListingQualityRecommendation.Type.TITLE,
                ),
            ),
        )
    }

    @Test
    fun `refresh index core data indexes an existing product with active customizations`() {
        val product = baseProduct
        refreshIndex(product.token!!, FULL)

        brandUser.updateProduct(
            product.copy(
                customizations = listOf(
                    ProductCustomization(
                        fieldName = "Engraving",
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = USA_GEOCONSTRAINT,
                                additionalCharge = moneyOf(4_50L, USD),
                            ),
                        ),
                        instructions = "Add monogram",
                    ),
                ),
            ),
        )

        refreshIndex(product.token!!, CORE_DATA)

        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = product.toIndexedProduct(
                overrideUpdatedAt = clock.currentTimeMillis(),
                overrideHasActiveCustomizations = true,
            ),
        )
    }

    @Test
    fun `refresh index product collections indexes an existing product`() {
        val product = baseProduct
        refreshIndex(product.token!!, FULL)

        // name and new updated at will be ignored as it's not part of PRODUCT_COLLECTIONS scope
        clock.advance(1, TimeUnit.DAYS)
        brandUser.updateProduct(product = product.toBrandProductUpdate().copy(name = "Updated Name"))

        val collection = serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(product.token!!.toToken()),
        )

        refreshIndex(product.token!!, PRODUCT_COLLECTIONS)

        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = product.toIndexedProduct(
                overrideProductBasedCollectionTokens = listOf(collection.token.id),
            ),
        )
    }

    @Test
    fun `refresh index full indexes product with perStyleMinOrderQuantityV2`() {
        val product = perStyleMinOrderQuantityProduct
        refreshIndex(product.token!!, FULL)
        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = product.toIndexedProduct(),
        )
    }

    @Test
    fun `refresh index core indexes updates perStyleMinOrderQuantityV2 on an existing product`() {
        val product = productWithVariations
        refreshIndex(product.token!!, FULL)

        clock.advance(1, TimeUnit.DAYS)
        val updatedProduct = brandUser.updateProduct(
            product = product.toBrandProductUpdate().copy(perStyleMinOrderQuantity = 3L),
        ).product!!

        refreshIndex(product.token!!, CORE_DATA)

        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = updatedProduct.toIndexedProduct(overrideUpdatedAt = clock.currentTimeMillis()),
        )
    }

    @Test
    fun `refresh index indexes non-index product when all the partial scopes are given that would make a FULL scope`() {
        val product = baseProduct
        refreshIndex(
            productToken = product.token!!,
            CORE_DATA,
            PRODUCT_TAGS,
            INVENTORY_UNITS,
            INVENTORY_SIGNALS,
            LISTING_QUALITY_ISSUES,
            LISTING_QUALITY_RECOMMENDATIONS,
            WEB_BRIDGE,
            BESTSELLER,
            PRODUCT_COLLECTIONS,
            DORMANT_STATUS,
            RELATIVE_POSITION,
            PUBLISH_READINESS,
        )
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
    }

    @Test
    fun `refresh index skips non-index product when only a partial scope is given`() {
        val product = baseProduct
        refreshIndex(product.token!!, CORE_DATA)
        refreshIndex(product.token!!, PRODUCT_TAGS)
        refreshIndex(product.token!!, INVENTORY_UNITS)
        refreshIndex(product.token!!, LISTING_QUALITY_ISSUES)
        refreshIndex(product.token!!, LISTING_QUALITY_RECOMMENDATIONS)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        // Partial update fails because the product doesn't exist in the index yet
        val errors = TestErrorAppender.takeLastEntriesContaining {
            it.message.contains("Failed to index PRODUCTS records to PRIMARY cluster")
        }

        // All five partial updates fail
        assertThat(errors).hasSize(5)
    }

    @Test
    fun `maybeRefreshIndexSynchronouslyReturningResult returns and indexes new product`() {
        val product = baseProduct
        val productToken = product.token!!.toToken<TokenType.PRODUCT>()
        val source = ProductCreationSource(
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUser.brandToken.toToken(),
        )

        val result = catalogsBrandProductSearchIndexRefresher.maybeRefreshIndexSynchronouslyReturningResult(
            brandToken = brand.token,
            productToken = productToken,
            source = source,
        )

        assertThat(result).isEqualTo(SyncIndexRefreshResult.Indexed(product.toIndexedProduct()))
        assertSingleIndexedProduct(
            productToken = product.token!!,
            indexedProduct = product.toIndexedProduct(),
        )
    }

    @Test
    fun `maybeRefreshIndexSynchronouslyReturningResult does not index when source is not enabled`() {
        settingsMutator.writeSingleValue(
            setting = ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES,
            value = listOf(Product.CreatedWith.BULK_PRODUCT_EDITOR),
        )
        val product = baseProduct
        val productToken = product.token!!.toToken<TokenType.PRODUCT>()
        val source = ProductCreationSource(
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUser.brandToken.toToken(),
        )

        val result = catalogsBrandProductSearchIndexRefresher.maybeRefreshIndexSynchronouslyReturningResult(
            brandToken = brand.token,
            productToken = productToken,
            source = source,
        )

        assertThat(result).isEqualTo(SyncIndexRefreshResult.NotRefreshed)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    fun `delisted product is not searchable on either the calculator or build-from-proto path`() {
        val source = ProductCreationSource(
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUser.getOwnerToken(),
        )
        val productToken = createAndIndexProduct().toToken<TokenType.PRODUCT>()
        serviceEventFixture.createAdminDelistedProduct(
            productToken = productToken,
            brandToken = brand.token,
            delistedByUserToken = Token.generate<TokenType.USER>(),
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "Mispriced resold product",
        )

        val updateResult = productManager.updateProductWithResult(
            product = baseProduct.toBrandProductUpdate().copy(name = "Renamed Product"),
            source = source,
        )
        val refreshResult = catalogsBrandProductSearchIndexRefresher.maybeRefreshIndexSynchronouslyReturningResult(
            brandToken = brand.token,
            productToken = productToken,
            source = source,
        )

        assertThat(updateResult.searchIndexData.isSearchable).isFalse()
        assertThat(refreshResult).isEqualTo(SyncIndexRefreshResult.Deleted)
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    @BypassElasticsearchQueryCountCheck
    fun `maybeRefreshIndexSynchronouslyReturningResult throws exception when called inside a transaction`() {
        val product = baseProduct
        val productToken = product.token!!.toToken<TokenType.PRODUCT>()
        val source = ProductCreationSource(
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUser.brandToken.toToken(),
        )

        // Call the synchronous refresh from within a transaction and expect an exception
        assertThatThrownBy {
            transactor.callPrimary { _ ->
                catalogsBrandProductSearchIndexRefresher.maybeRefreshIndexSynchronouslyReturningResult(
                    brandToken = brand.token,
                    productToken = productToken,
                    source = source,
                )
            }
        }.isInstanceOf(IllegalStateException::class.java)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("createCases")
    // Creates products in the test body (not the shared scenario) to capture the real create-transaction
    // sidecar, so the per-test Elasticsearch query budget the scenario pattern assumes does not apply here.
    @BypassElasticsearchQueryCountCheck
    fun `new product indexes identically across the calculator and build-from-proto paths`(case: CreateCase) {
        val source = ProductCreationSource(
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUser.getOwnerToken(),
        )
        val draftProduct = case.configureProduct(productBuilderProvider.get())
            .getDraftProduct(brand.token.id)
            .toBrandProductUpdate()
        val createResult = brandUser.inSession {
            productManager.createProductWithResult(draftProduct, source)
        }
        val product = createResult.product
        val productToken = product.token!!.toToken<TokenType.PRODUCT>()
        val expectedDocument = case.expectedDocument(product)

        // Legacy calculator path: re-reads the product graph and runs the per-field calculators, which may emit
        // list-valued fields (e.g. options) in a different order than the proto, so compare order-insensitively.
        // Delete this block (keeping the build-from-proto assertion) once build-from-proto is the sole indexing path.
        val legacyResult = catalogsBrandProductSearchIndexRefresher.maybeRefreshIndexSynchronouslyReturningResult(
            brandToken = brand.token,
            productToken = productToken,
            source = source,
        )
        assertThat(legacyResult).isInstanceOf(SyncIndexRefreshResult.Indexed::class.java)
        val legacyDocument = (legacyResult as SyncIndexRefreshResult.Indexed).document
        val legacyComparison = indexedProductShadowComparator.compare(legacyDocument, expectedDocument)
        assertThat(legacyComparison.matched)
            .withFailMessage("Calculator document differs from expected: %s", legacyComparison.differingFields)
            .isTrue()

        // Build-from-proto path: deterministic from the proto + sidecar (no re-read), so it must match exactly.
        assertThat(createResult.searchIndexData.isSearchable).isTrue()
        val builtDocument = indexedProductAugmenterCollection
            .augment(listOf(indexedProductBuilder.build(product, createResult.searchIndexData)))
            .single()
        assertThat(builtDocument).isEqualTo(expectedDocument)
    }

    private fun createAndIndexProduct(product: Product = baseProduct): String {
        refreshIndex(product.token!!, FULL)
        return product.token!!
    }

    private fun assertSingleIndexedProduct(
        productToken: String,
        indexedProduct: IndexedProduct,
    ) {
        val results = catalogsElasticsearchTestHelper.searchProducts()
        assertThat(results).hasSize(1)
        with(results.single()) {
            assertThat(id).isEqualTo(productToken)
            assertThat(document).isEqualTo(indexedProduct)
        }
    }

    private fun refreshIndex(productToken: String, vararg updateScopes: UpdateScope) {
        val currentTime = clock.currentTimeMillis()
        catalogsBrandProductSearchIndexRefresher.refreshIndexes(
            requests = updateScopes.map { updateScope ->
                IndexUpdateRequest.of(
                    productToken = productToken.toToken(),
                    eventTimestampMillis = currentTime,
                    updateScope,
                )
            },
            eventTimestampMillis = currentTime,
            jobProcessingStartTimeMillis = currentTime,
            mode = IndexRefreshMode.ASYNC,
        )
    }

    private data class BrandProductSearchIndexRefresherScenario(
        val brand: BrandEvent,
        val brandUserTester: BrandUserTester,
        val baseProduct: Product,
        val secondaryProduct: Product,
        val perStyleMinOrderQuantityProduct: Product,
        val productWithVariations: Product,
    ) : TestScenario {
        @Singleton
        class Factory @Inject internal constructor(
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val productBuilderProvider: Provider<ProductBuilder>,
        ) : TestScenarioFactory<BrandProductSearchIndexRefresherScenario>() {
            override fun create(): BrandProductSearchIndexRefresherScenario {
                val brand = brandBuilderProvider.get().build()
                val brandUserTester = brandUserTesterFactory.signUp(brand)

                return BrandProductSearchIndexRefresherScenario(
                    brand = brand,
                    brandUserTester = brandUserTester,
                    baseProduct = productBuilderProvider.get().build(brand),
                    secondaryProduct = productBuilderProvider.get().build(brand),
                    perStyleMinOrderQuantityProduct = productBuilderProvider.get()
                        .setUnitMultiplier(1L)
                        .withVariations(listOf(ProductVariation("color", "red"), ProductVariation("size", "small")))
                        .setPerStyleMinOrderQuantity(3L)
                        .build(brand),
                    productWithVariations = productBuilderProvider.get()
                        .setUnitMultiplier(1L)
                        .withVariations(listOf(ProductVariation("color", "red"), ProductVariation("size", "small")))
                        .build(brand),
                )
            }
        }
    }

    /**
     * A single create scenario: a human-readable [name], a [configureProduct] transform that shapes the draft
     * product, and the [expectedDocument] the created product must index to. The same expectation is asserted
     * against both the legacy calculators and the new build-from-proto pipeline.
     */
    internal data class CreateCase(
        val name: String,
        val configureProduct: (ProductBuilder) -> ProductBuilder,
        val expectedDocument: (Product) -> IndexedProduct,
    ) {
        override fun toString(): String = name
    }

    companion object {
        @JvmStatic
        fun createCases(): List<CreateCase> = listOf(
            CreateCase("single-option product", { it }) { it.toIndexedProduct() },
            CreateCase(
                "multi-option product",
                {
                    it.setUnitMultiplier(1L)
                        .withVariations(listOf(ProductVariation("size", "Small"), ProductVariation("size", "Large")))
                },
            ) { it.toIndexedProduct() },
            CreateCase(
                "product with per-style minimum order quantity",
                {
                    it.setUnitMultiplier(1L)
                        .withVariations(listOf(ProductVariation("color", "red"), ProductVariation("size", "small")))
                        .setPerStyleMinOrderQuantity(3L)
                },
            ) { it.toIndexedProduct() },
            CreateCase("product with tracked inventory", { it.setAvailableUnits(25L) }) {
                it.toIndexedProduct(overrideTotalOnHandQuantity = 25L, overrideTotalAvailableQuantity = 25L)
            },
            CreateCase("product allowing sales when out of stock", { it.setAllowSalesWhenOutOfStock(true) }) {
                it.toIndexedProduct()
            },
            CreateCase("product with an option sku", { it.setBrandCode("SKU-RED") }) { it.toIndexedProduct() },
            CreateCase(
                "product with active customization",
                {
                    it.addProductCustomization(
                        ProductCustomization(
                            fieldName = "Engraving",
                            instructions = "Monogram",
                            active = true,
                            additionalCharges = listOf(
                                ProductCustomizationAdditionalCharge(
                                    geoConstraint = USA_GEOCONSTRAINT,
                                    additionalCharge = moneyOf(4_50L, USD),
                                ),
                            ),
                        ),
                    )
                },
            ) { it.toIndexedProduct(overrideHasActiveCustomizations = true) },
        )
    }
}

private fun Product.toIndexedProduct(
    overrideUpdatedAt: Long = updatedAt!!,
    overrideBrandProductTags: List<String> = listOf(),
    overrideTotalOnHandQuantity: Long? = null,
    overrideTotalAvailableQuantity: Long? = null,
    overrideListingQualityIssues: List<ProductListingQualityIssueType> = listOf(),
    overrideListingQualityRecommendations: List<ProductListingQualityRecommendation.Type> = listOf(),
    overrideHasActiveCustomizations: Boolean = false,
    overrideProductBasedCollectionTokens: List<String> = listOf(),
): IndexedProduct {
    return IndexedProduct(
        token = token!!,
        lifecycleState = lifecycleState!!,
        state = state!!,
        brandToken = brandToken!!,
        productCreatedAt = createdAt!!,
        productUpdatedAt = overrideUpdatedAt,
        expectedShipDate = expectedShipDate,
        name = name!!,
        taxonomyTypeToken = taxonomyType?.token,
        brandProductTags = overrideBrandProductTags,
        totalOnHandQuantity = overrideTotalOnHandQuantity,
        totalAvailableQuantity = overrideTotalAvailableQuantity,
        listingQualityIssues = overrideListingQualityIssues,
        listingQualityRecommendations = overrideListingQualityRecommendations,
        backorderable = backorderedUntilDate != null,
        webBridgeImportJobToken = null,
        preorderable = preorderable!!,
        allowSalesWhenOutOfStock = allowSalesWhenOutOfStock == true,
        perStyleMinOrderQuantityV2 = perStyleMinOrderQuantity,
        hasActiveCustomizations = overrideHasActiveCustomizations,
        productBasedCollectionTokens = overrideProductBasedCollectionTokens,
        options = options.map { option ->
            IndexedProductOption(
                token = option.token!!,
                name = option.name!!,
                sku = option.brandCode,
                expectedShipDate = option.expectedShipDate,
                expectedShipWindowDays = option.expectedShipWindowDays?.toInt(),
                fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name,
            )
        },
    )
}
