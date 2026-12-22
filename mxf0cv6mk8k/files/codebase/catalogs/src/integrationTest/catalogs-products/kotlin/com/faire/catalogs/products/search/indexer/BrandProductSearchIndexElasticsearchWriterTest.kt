package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.indexer.calculators.service.BestsellerUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.CollectionsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.CoreIndexableUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.DormantStatusUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.InventoryQuantityUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.InventorySignalsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityIssuesUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityRecommendationsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ProductTagsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.PublishReadinessUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.RelativePositionUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.WebBridgeIndexableUpdateProduct
import com.faire.catalogs.products.search.indexer.writer.service.BrandProductSearchIndexElasticsearchWriter
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProductOption
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.test.RunJobs
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexElasticsearchWriterTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
    )

    @Inject
    private lateinit var brandProductSearchIndexWriter: BrandProductSearchIndexElasticsearchWriter

    @Inject
    private lateinit var catalogsElasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Test
    @RunJobs
    fun `writer deletes indexed product`() {
        indexFullProduct(token = "p_1")
        indexFullProduct(token = "p_2")
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(2)

        brandProductSearchIndexWriter.delete(listOf("p_1".toToken(), "p_2".toToken()))
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()
    }

    @Test
    @RunJobs
    fun `writer skips deleting non-indexed product`() {
        indexFullProduct()
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)

        brandProductSearchIndexWriter.delete(listOf("p_2".toToken()))
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
    }

    @Test
    @RunJobs
    fun `writer skips core data update on non-indexed product`() {
        val updateProduct = CoreIndexableUpdateProduct(
            token = "p_1",
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            brandToken = "b_updated",
            productCreatedAt = DateTime(2001, 1, 1, 0, 0).millis,
            productUpdatedAt = DateTime(2001, 2, 1, 0, 0).millis,
            name = "Updated Product Name",
            preorderable = true,
            backorderable = true,
            expectedShipDate = DateTime(2001, 3, 1, 0, 0).millis,
            taxonomyTypeToken = "tt_updated",
            options = listOf(
                IndexedProductOption(
                    token = "po_updated",
                    name = "Updated Product Option",
                    sku = "Updated SKU",
                    expectedShipDate = null,
                    expectedShipWindowDays = null,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name,
                ),
            ),
        )

        brandProductSearchIndexWriter.update(setOf(updateProduct))
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        // Partial update fails because the product doesn't exist in the index yet
        val errors = TestErrorAppender.takeLastEntriesContaining {
            it.message.contains("Failed to index PRODUCTS records to PRIMARY cluster")
        }

        assertThat(errors).hasSize(1)
    }

    @Test
    @RunJobs
    fun `writer can perform core data update on existing product`() {
        indexFullProduct(token = "p_1")
        indexFullProduct(token = "p_2")

        val updateProduct = CoreIndexableUpdateProduct(
            token = "p_1",
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            brandToken = "b_updated",
            productCreatedAt = DateTime(2001, 1, 1, 0, 0).millis,
            productUpdatedAt = DateTime(2001, 2, 1, 0, 0).millis,
            name = "Updated Product Name",
            preorderable = true,
            backorderable = true,
            expectedShipDate = DateTime(2001, 3, 1, 0, 0).millis,
            taxonomyTypeToken = "tt_updated",
            options = listOf(
                IndexedProductOption(
                    token = "po_updated",
                    name = "Updated Product Option",
                    sku = "Updated SKU",
                    expectedShipDate = null,
                    expectedShipWindowDays = null,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name,
                ),
            ),
        )

        brandProductSearchIndexWriter.update(setOf(updateProduct, updateProduct.copy(token = "p_2")))

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).extracting<String> { it.id }
            .containsExactlyInAnyOrder("p_1", "p_2")

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).extracting<IndexedProduct> { it.document }
            .allSatisfy { indexedProduct ->
                with(indexedProduct) {
                    assertThat(lifecycleState).isEqualTo(PUBLISHED)
                    assertThat(state).isEqualTo(FOR_SALE)
                    assertThat(brandToken).isEqualTo("b_updated")
                    assertThat(productCreatedAt).isEqualTo(DateTime(2001, 1, 1, 0, 0).millis)
                    assertThat(productUpdatedAt).isEqualTo(DateTime(2001, 2, 1, 0, 0).millis)
                    assertThat(name).isEqualTo("Updated Product Name")
                    assertThat(preorderable).isTrue()
                    assertThat(backorderable).isTrue()
                    assertThat(expectedShipDate).isEqualTo(DateTime(2001, 3, 1, 0, 0).millis)
                    assertThat(taxonomyTypeToken).isEqualTo("tt_updated")
                    assertThat(options).containsExactlyInAnyOrder(
                        IndexedProductOption(
                            token = "po_updated",
                            name = "Updated Product Option",
                            sku = "Updated SKU",
                            expectedShipDate = null,
                            expectedShipWindowDays = null,
                            fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name,
                        ),
                    )
                }
            }

        brandProductSearchIndexWriter.update(
            indexableUpdateProducts = setOf(
                updateProduct.copy(expectedShipDate = null, taxonomyTypeToken = null, options = listOf()),
                updateProduct.copy(
                    token = "p_2",
                    expectedShipDate = null,
                    taxonomyTypeToken = null,
                    options = listOf(),
                ),
            ),
        )

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).extracting<IndexedProduct> { it.document }
            .allSatisfy { indexedProduct ->
                with(indexedProduct) {
                    assertThat(expectedShipDate).isNull()
                    assertThat(taxonomyTypeToken).isNull()
                    assertThat(options).isEmpty()
                }
            }
    }

    @Test
    @RunJobs
    fun `writer can index product with large totalOnHandQuantity exceeding integer max`() {
        // Use a value larger than Integer.MAX_VALUE (2,147,483,647) to test the long field type
        val largeQuantity = 2_999_999_937L

        // Index a product with a large totalOnHandQuantity
        val productToken = "p_large_quantity"
        val indexedProduct = IndexedProduct.of(
            coreUpdate = CoreIndexableUpdateProduct(
                token = productToken,
                lifecycleState = DRAFT,
                state = Product.State.NOT_FOR_SALE,
                brandToken = "b_1",
                productCreatedAt = DateTime(2000, 1, 1, 0, 0).millis,
                productUpdatedAt = DateTime(2000, 2, 1, 0, 0).millis,
                expectedShipDate = DateTime(2000, 3, 1, 0, 0).millis,
                name = "Large Quantity Product",
                taxonomyTypeToken = "tt_1",
                backorderable = false,
                preorderable = false,
                options = listOf(),
            ),
            productTagsUpdate = ProductTagsUpdateProduct(
                token = productToken,
                brandProductTags = listOf("tag"),
            ),
            inventoryQuantityUpdate = InventoryQuantityUpdateProduct(
                token = productToken,
                totalOnHandQuantity = largeQuantity,
                totalAvailableQuantity = null,
            ),
            inventorySignalsUpdate = InventorySignalsUpdateProduct(
                token = productToken,
                inventoryStatus = null,
                isSellingFast = false,
            ),
            listingQualityIssuesUpdate = ListingQualityIssuesUpdateProduct(
                token = productToken,
                listingQualityIssues = listOf(ProductListingQualityIssueType.LOW_DESCRIPTION_QUALITY),
            ),
            listingQualityRecommendationsUpdate = ListingQualityRecommendationsUpdateProduct(
                token = productToken,
                listingQualityRecommendations = listOf(ProductListingQualityRecommendation.Type.DESCRIPTION),
            ),
            webBridgeUpdate = WebBridgeIndexableUpdateProduct(
                token = productToken,
                webBridgeImportJobToken = null,
            ),
            bestsellerUpdate = BestsellerUpdateProduct(
                token = productToken,
                isBrandBestseller = false,
            ),
            collectionsUpdate = CollectionsUpdateProduct(
                token = productToken,
                productBasedCollectionTokens = listOf(),
            ),
            dormantStatusUpdate = DormantStatusUpdateProduct(
                token = productToken,
                isDormant = false,
            ),
            relativePositionUpdate = RelativePositionUpdateProduct(
                token = productToken,
                makerRelativePosition = null,
            ),
            publishReadinessUpdate = PublishReadinessUpdateProduct(
                token = productToken,
                isReadyToPublish = null,
            ),
        )

        // Create the product in the index
        brandProductSearchIndexWriter.create(listOf(indexedProduct))

        // Verify the product was indexed successfully
        val searchResults = catalogsElasticsearchTestHelper.searchProducts()
        assertThat(searchResults).hasSize(1)

        // Verify the large quantity was indexed correctly
        val indexedProductFromSearch = searchResults.first().document
        assertThat(indexedProductFromSearch.token).isEqualTo(productToken)
        assertThat(indexedProductFromSearch.totalOnHandQuantity).isEqualTo(largeQuantity)
    }

    private fun indexFullProduct(token: String = "p_1") {
        brandProductSearchIndexWriter.create(
            indexedProducts = listOf(
                IndexedProduct.of(
                    coreUpdate = CoreIndexableUpdateProduct(
                        token = token,
                        lifecycleState = DRAFT,
                        state = Product.State.NOT_FOR_SALE,
                        brandToken = "b_1",
                        productCreatedAt = DateTime(2000, 1, 1, 0, 0).millis,
                        productUpdatedAt = DateTime(2000, 2, 1, 0, 0).millis,
                        expectedShipDate = DateTime(2000, 3, 1, 0, 0).millis,
                        name = "Product 1",
                        taxonomyTypeToken = "tt_1",
                        backorderable = false,
                        preorderable = false,
                        options = listOf(),
                    ),
                    productTagsUpdate = ProductTagsUpdateProduct(
                        token = token,
                        brandProductTags = listOf("tag"),
                    ),
                    inventoryQuantityUpdate = InventoryQuantityUpdateProduct(
                        token = token,
                        totalOnHandQuantity = 100L,
                        totalAvailableQuantity = null,
                    ),
                    inventorySignalsUpdate = InventorySignalsUpdateProduct(
                        token = token,
                        inventoryStatus = null,
                        isSellingFast = false,
                    ),
                    listingQualityIssuesUpdate = ListingQualityIssuesUpdateProduct(
                        token = token,
                        listingQualityIssues = listOf(ProductListingQualityIssueType.LOW_DESCRIPTION_QUALITY),
                    ),
                    listingQualityRecommendationsUpdate = ListingQualityRecommendationsUpdateProduct(
                        token = token,
                        listingQualityRecommendations = listOf(ProductListingQualityRecommendation.Type.DESCRIPTION),
                    ),
                    webBridgeUpdate = WebBridgeIndexableUpdateProduct(
                        token = token,
                        webBridgeImportJobToken = null,
                    ),
                    bestsellerUpdate = BestsellerUpdateProduct(
                        token = token,
                        isBrandBestseller = false,
                    ),
                    collectionsUpdate = CollectionsUpdateProduct(
                        token = token,
                        productBasedCollectionTokens = listOf(),
                    ),
                    dormantStatusUpdate = DormantStatusUpdateProduct(
                        token = token,
                        isDormant = false,
                    ),
                    relativePositionUpdate = RelativePositionUpdateProduct(
                        token = token,
                        makerRelativePosition = null,
                    ),
                    publishReadinessUpdate = PublishReadinessUpdateProduct(
                        token = token,
                        isReadyToPublish = null,
                    ),
                ),
            ),
        )
    }
}
