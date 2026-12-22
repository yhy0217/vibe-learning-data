package com.faire.catalogs.products.search.indexer

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForTitle
import com.faire.catalogs.product_listing_quality.createProductListingQualityMetrics
import com.faire.catalogs.product_listing_quality.updateListingQualityRecommendation
import com.faire.catalogs.product_listing_quality.updateProductListingQualityMetrics
import com.faire.catalogs.products.search.indexer.service.BrandProductTagsAugmenter
import com.faire.catalogs.products.search.indexer.service.DormantStatusAugmenter
import com.faire.catalogs.products.search.indexer.service.InventorySignalsAugmenter
import com.faire.catalogs.products.search.indexer.service.ListingQualityIssuesAugmenter
import com.faire.catalogs.products.search.indexer.service.ListingQualityRecommendationsAugmenter
import com.faire.catalogs.products.search.indexer.service.ProductBasedCollectionsAugmenter
import com.faire.catalogs.products.search.indexer.service.PublishReadinessAugmenter
import com.faire.catalogs.products.search.indexer.service.WebBridgeImportJobAugmenter
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB_ITEM
import com.faire.common.toToken
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent.ListingQualityIssue
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductListingQualityIssueType.LOW_DESCRIPTION_QUALITY
import com.faire.proto.data.ProductListingQualityIssueType.LOW_IMAGE_RESOLUTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJobItem
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object IndexedProductAugmentersComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductAugmentersComponentTest {
    @MiskTestModule
    private val module = IndexedProductAugmentersComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandProductTagManager: BrandProductTagManager

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var brandProductTagsAugmenter: BrandProductTagsAugmenter

    @Inject
    private lateinit var inventorySignalsAugmenter: InventorySignalsAugmenter

    @Inject
    private lateinit var listingQualityIssuesAugmenter: ListingQualityIssuesAugmenter

    @Inject
    private lateinit var listingQualityRecommendationsAugmenter: ListingQualityRecommendationsAugmenter

    @Inject
    private lateinit var webBridgeImportJobAugmenter: WebBridgeImportJobAugmenter

    @Inject
    private lateinit var productBasedCollectionsAugmenter: ProductBasedCollectionsAugmenter

    @Inject
    private lateinit var dormantStatusAugmenter: DormantStatusAugmenter

    @Inject
    private lateinit var publishReadinessAugmenter: PublishReadinessAugmenter

    @Inject
    private lateinit var publishReadinessFactory: DbCatalogProductPublishReadiness.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var importedEntityWriteEnforcer: ImportedEntityWriteEnforcer

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `BrandProductTagsAugmenter overwrites tags per product and leaves untagged products empty`() {
        val taggedProduct = buildProduct()
        val untaggedProduct = buildProduct()
        val tagTokens = brandProductTagManager.createBrandProductTag(
            productToken = taggedProduct,
            brandToken = brand.token,
            tagNames = listOf("tag-1", "tag-2"),
        ).mapNotNull { it.token }

        val augmented = brandProductTagsAugmenter
            .augment(listOf(baselineIndexedProduct(taggedProduct), baselineIndexedProduct(untaggedProduct)))
            .associateBy { it.token }

        assertThat(augmented.getValue(taggedProduct.id).brandProductTags)
            .containsExactlyInAnyOrderElementsOf(tagTokens)
        assertThat(augmented.getValue(untaggedProduct.id).brandProductTags).isEmpty()
    }

    @Test
    fun `InventorySignalsAugmenter overwrites inventory status and selling-fast per product`() {
        val productWithSignals = buildProduct()
        val productWithoutSignals = buildProduct()
        upsertSignals(productWithSignals, ProductInventoryStatus.LOW_STOCK, isSellingFast = true)

        val augmented = inventorySignalsAugmenter
            .augment(
                listOf(
                    baselineIndexedProduct(productWithSignals).copy(isSellingFast = false),
                    baselineIndexedProduct(productWithoutSignals),
                ),
            )
            .associateBy { it.token }

        with(augmented.getValue(productWithSignals.id)) {
            assertThat(inventoryStatus).isEqualTo(ProductInventoryStatus.LOW_STOCK)
            assertThat(isSellingFast).isTrue()
        }
        with(augmented.getValue(productWithoutSignals.id)) {
            assertThat(inventoryStatus).isNull()
            assertThat(isSellingFast).isFalse()
        }
    }

    @Test
    fun `InventorySignalsAugmenter treats an UNKNOWN status as no status`() {
        val product = buildProduct()
        upsertSignals(product, ProductInventoryStatus.UNKNOWN, isSellingFast = false)

        val augmented = inventorySignalsAugmenter.augment(listOf(baselineIndexedProduct(product))).single()

        assertThat(augmented.inventoryStatus).isNull()
        assertThat(augmented.isSellingFast).isFalse()
    }

    @Test
    fun `ListingQualityIssuesAugmenter overwrites only active listing quality issues per product`() {
        val productWithIssues = buildProduct()
        val productWithoutIssues = buildProduct()
        serviceEventFixture.createProductListingQualityMetrics(
            productToken = productWithIssues,
            issues = listOf(
                ListingQualityIssue(type = LOW_IMAGE_RESOLUTION, active = true),
                ListingQualityIssue(type = LOW_DESCRIPTION_QUALITY, active = true),
            ),
        )
        serviceEventFixture.updateProductListingQualityMetrics(productWithIssues) { event ->
            event.copy(
                version = 2,
                issues = listOf(
                    ListingQualityIssue(type = LOW_IMAGE_RESOLUTION, active = true),
                    ListingQualityIssue(type = LOW_DESCRIPTION_QUALITY, active = false),
                ),
            )
        }

        val augmented = listingQualityIssuesAugmenter
            .augment(listOf(baselineIndexedProduct(productWithIssues), baselineIndexedProduct(productWithoutIssues)))
            .associateBy { it.token }

        assertThat(augmented.getValue(productWithIssues.id).listingQualityIssues).containsExactly(LOW_IMAGE_RESOLUTION)
        assertThat(augmented.getValue(productWithoutIssues.id).listingQualityIssues).isEmpty()
    }

    @Test
    fun `ListingQualityRecommendationsAugmenter overwrites applied recommendation types per product`() {
        val productWithRecommendation = buildProduct()
        val productWithoutRecommendation = buildProduct()
        applyTitleRecommendation(productWithRecommendation)

        val augmented = listingQualityRecommendationsAugmenter
            .augment(
                listOf(
                    baselineIndexedProduct(productWithRecommendation),
                    baselineIndexedProduct(productWithoutRecommendation),
                ),
            )
            .associateBy { it.token }

        assertThat(augmented.getValue(productWithRecommendation.id).listingQualityRecommendations)
            .containsExactly(ProductListingQualityRecommendation.Type.TITLE)
        assertThat(augmented.getValue(productWithoutRecommendation.id).listingQualityRecommendations).isEmpty()
    }

    @Test
    fun `WebBridgeImportJobAugmenter overwrites the web bridge import job token per product`() {
        val importedProduct = buildProduct()
        val nonImportedProduct = buildProduct()
        val importJobToken = createImportJobWithItem(importedProduct)

        val augmented = webBridgeImportJobAugmenter
            .augment(listOf(baselineIndexedProduct(importedProduct), baselineIndexedProduct(nonImportedProduct)))
            .associateBy { it.token }

        assertThat(augmented.getValue(importedProduct.id).webBridgeImportJobToken).isEqualTo(importJobToken.id)
        assertThat(augmented.getValue(nonImportedProduct.id).webBridgeImportJobToken).isNull()
    }

    @Test
    fun `ProductBasedCollectionsAugmenter overwrites product-based collection tokens per product`() {
        val productInCollection = buildProduct()
        val productWithoutCollection = buildProduct()
        val collectionToken = serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(productInCollection),
        ).token

        val augmented = productBasedCollectionsAugmenter
            .augment(listOf(baselineIndexedProduct(productInCollection), baselineIndexedProduct(productWithoutCollection)))
            .associateBy { it.token }

        assertThat(augmented.getValue(productInCollection.id).productBasedCollectionTokens)
            .containsExactly(collectionToken.id)
        assertThat(augmented.getValue(productWithoutCollection.id).productBasedCollectionTokens).isEmpty()
    }

    @Test
    fun `DormantStatusAugmenter overwrites dormancy eligibility per product`() {
        val dormantProduct = buildProduct()
        val notDormantProduct = buildProduct()
        val productWithoutRow = buildProduct()
        saveDormantStatus(dormantProduct, isDormantEligible = true)
        saveDormantStatus(notDormantProduct, isDormantEligible = false)

        val augmented = dormantStatusAugmenter
            .augment(
                listOf(
                    baselineIndexedProduct(dormantProduct).copy(isDormant = false),
                    baselineIndexedProduct(notDormantProduct),
                    baselineIndexedProduct(productWithoutRow),
                ),
            )
            .associateBy { it.token }

        assertThat(augmented.getValue(dormantProduct.id).isDormant).isTrue()
        assertThat(augmented.getValue(notDormantProduct.id).isDormant).isFalse()
        assertThat(augmented.getValue(productWithoutRow.id).isDormant).isFalse()
    }

    @Test
    fun `PublishReadinessAugmenter overwrites publish readiness for drafts and clears it for other products`() {
        val readyDraft = buildDraft()
        val draftMissingInfo = buildDraft()
        val draftWithoutRow = buildDraft()
        val publishedProduct = buildProduct()
        saveReadiness(readyDraft, isReadyToPublish = true)
        saveReadiness(draftMissingInfo, isReadyToPublish = false)
        saveReadiness(publishedProduct, isReadyToPublish = true)

        val augmented = publishReadinessAugmenter
            .augment(
                listOf(
                    baselineIndexedProduct(readyDraft).copy(lifecycleState = DRAFT, isReadyToPublish = false),
                    baselineIndexedProduct(draftMissingInfo).copy(lifecycleState = DRAFT),
                    baselineIndexedProduct(draftWithoutRow).copy(lifecycleState = DRAFT),
                    baselineIndexedProduct(publishedProduct),
                ),
            )
            .associateBy { it.token }

        assertThat(augmented.getValue(readyDraft.id).isReadyToPublish).isTrue()
        assertThat(augmented.getValue(draftMissingInfo.id).isReadyToPublish).isFalse()
        assertThat(augmented.getValue(draftWithoutRow.id).isReadyToPublish).isNull()
        assertThat(augmented.getValue(publishedProduct.id).isReadyToPublish).isNull()
    }

    private fun buildDraft(): Token<PRODUCT> =
        productBuilderProvider.get().setLifecycleState(DRAFT).build(brand).token!!.toToken()

    private fun saveReadiness(productToken: Token<PRODUCT>, isReadyToPublish: Boolean) {
        transactor.callPrimary { session ->
            publishReadinessFactory.create(session, productToken, isReadyToPublish, DateTime(clock.currentTimeMillis()))
        }
    }

    private fun saveDormantStatus(productToken: Token<PRODUCT>, isDormantEligible: Boolean) {
        importedEntityWriteEnforcer.allowImportedEntityWrites {
            transactor.callPrimary { session ->
                session.save(
                    DbCatalogProductDormantStatus(
                        productToken = productToken,
                        isDormantEligible = isDormantEligible,
                        computedAt = DateTime(clock.currentTimeMillis()),
                    ),
                )
            }
        }
    }

    private fun buildProduct(): Token<PRODUCT> {
        return productBuilderProvider.get().setName("Test Product").build(brand).token!!.toToken()
    }

    private fun upsertSignals(
        productToken: Token<PRODUCT>,
        inventoryStatus: ProductInventoryStatus,
        isSellingFast: Boolean,
    ) {
        transactor.callPrimary { session ->
            inventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = inventoryStatus,
                isSellingFast = isSellingFast,
            )
        }
    }

    private fun applyTitleRecommendation(productToken: Token<PRODUCT>) {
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
    }

    private fun createImportJobWithItem(productToken: Token<PRODUCT>): Token<WEB_BRIDGE_IMPORT_JOB> {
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
        return importJobToken
    }

    // Seeds stale non-default values for every accumulated field so a test can only pass if the augmenter
    // overwrites its field: a merge-instead-of-overwrite implementation would leave these stale values behind
    // on the no-data product, which is exactly the update-path regression these augmenters guard against.
    private fun baselineIndexedProduct(productToken: Token<PRODUCT>): IndexedProduct = IndexedProduct(
        token = productToken.id,
        lifecycleState = PUBLISHED,
        state = FOR_SALE,
        brandToken = brand.token.id,
        webBridgeImportJobToken = "stale-web-bridge-job",
        productCreatedAt = 0L,
        productUpdatedAt = 0L,
        expectedShipDate = null,
        name = "Test Product",
        taxonomyTypeToken = null,
        brandProductTags = listOf("stale-tag"),
        totalOnHandQuantity = null,
        inventoryStatus = ProductInventoryStatus.OUT_OF_STOCK,
        isSellingFast = true,
        isDormant = true,
        isReadyToPublish = true,
        listingQualityIssues = listOf(LOW_DESCRIPTION_QUALITY),
        listingQualityRecommendations = listOf(ProductListingQualityRecommendation.Type.DESCRIPTION),
        backorderable = false,
        preorderable = false,
        productBasedCollectionTokens = listOf("stale-collection"),
        options = listOf(),
    )
}
