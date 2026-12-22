package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.catalogs.FakeCatalogsServiceClient
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.UpdateProduct
import com.graphql.client.shopify.generated.inputs.ProductInput
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.graphql.client.shopify.generated.createproduct.Product as CreateProductGraphQLProduct

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandProductAutoCreationSyncEventListenerComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var listener: BrandProductAutoCreationSyncEventListener

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var catalogsServiceClient: FakeCatalogsServiceClient

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `when product auto creation is on, and a product is listed on Shopify, the product creation job is published`() {
        val shopifyProduct = createListedShopifyProduct()

        val publishedJobs = jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()
        assertThat(publishedJobs).hasSize(1)

        with(publishedJobs.single()) {
            assertThat(posProductId).isEqualTo(getPosProductId(shopifyProduct))
            assertThat(brandLinkToken).isEqualTo(brandPosTester.brandLinkToken)
        }
    }

    @Test
    fun `when product auto creation is on, and a product is relisted on Shopify, the product creation job is published`() {
        val shopifyProduct = createListedShopifyProductWithoutAutoCreation()
        toggleProductListing(shopifyProduct, listed = false)
        toggleProductListing(shopifyProduct, listed = true)

        val publishedJobs = jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()
        assertThat(publishedJobs).hasSize(1)
    }

    @Test
    fun `when product auto creation is on, and an already listed product is updated on Shopify, the product creation job is not published`() {
        val shopifyProduct = createListedShopifyProduct()

        // discard the job that was published when the product was listed
        jobPublisher.clearJobs<CreateFaireBrandProductJob>()

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.updateProduct(
                brandPosTester.posMerchantId,
                UpdateProduct(variables = UpdateProduct.Variables(ProductInput(id = shopifyProduct.id, title = "New title"))),
            )
        }

        val publishedJobs = jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `when product auto creation is off, the product creation job is not published`() {
        setProductAutoCreationEnabled(false)

        createListedShopifyProduct()

        val publishedJobs = jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `when an image transitions to READY on an active unmatched product, the product creation job is published`() {
        val shopifyProduct = createListedShopifyProductWithoutAutoCreation()

        val expectedPosProductId = getPosProductId(shopifyProduct)

        val publishedJobs = publishedJobsAfterUpdate(
            expectedPosProductId,
            imageBecameReadyChangeSet(expectedPosProductId),
        )
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(posProductId).isEqualTo(expectedPosProductId)
            assertThat(brandLinkToken).isEqualTo(brandPosTester.brandLinkToken)
        }
    }

    @Test
    fun `when an image transitions to READY on an already matched product, the product creation job is not published`() {
        val shopifyProduct = createListedShopifyProduct()
        val posProductId = getPosProductId(shopifyProduct)

        assertThat(publishedJobsAfterUpdate(posProductId, imageBecameReadyChangeSet(posProductId))).isEmpty()
    }

    @Test
    fun `when an image transitions to READY on a deleted product, the product creation job is not published`() {
        val shopifyProduct = createListedShopifyProductWithoutAutoCreation()
        val posProductId = getPosProductId(shopifyProduct)
        val changeSet = imageBecameReadyChangeSet(posProductId)

        toggleProductListing(shopifyProduct, listed = false)

        assertThat(publishedJobsAfterUpdate(posProductId, changeSet)).isEmpty()
    }

    @Test
    fun `when a product becomes active and is already matched, the product creation job is not published`() {
        val shopifyProduct = createListedShopifyProduct()
        val posProductId = getPosProductId(shopifyProduct)

        assertThat(publishedJobsAfterUpdate(posProductId, productBecameActiveChangeSet())).isEmpty()
    }

    @Test
    fun `when a product becomes active but is deleted, the product creation job is not published`() {
        val shopifyProduct = createListedShopifyProductWithoutAutoCreation()
        toggleProductListing(shopifyProduct, listed = false)
        val posProductId = getPosProductId(shopifyProduct)

        assertThat(publishedJobsAfterUpdate(posProductId, productBecameActiveChangeSet())).isEmpty()
    }

    @Test
    fun `when a matched product becomes active after it is deleted on Faire but before the deletion is replicated, the product creation job is published`() {
        val shopifyProduct = createListedShopifyProduct()
        val posProductId = getPosProductId(shopifyProduct)
        val matchedFaireProductTokens = getMatchedFaireProductTokens(posProductId)

        deleteOnFaireWithoutReplication(matchedFaireProductTokens.single())
        assertThat(getMatchedFaireProductTokens(posProductId)).isEqualTo(matchedFaireProductTokens)

        val publishedJobs = publishedJobsAfterUpdate(posProductId, productBecameActiveChangeSet())
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().posProductId).isEqualTo(posProductId)
    }

    @Test
    fun `when a matched product becomes active and Catalogs fails, the product creation job is published`() {
        val shopifyProduct = createListedShopifyProduct()
        val posProductId = getPosProductId(shopifyProduct)
        catalogsServiceClient.failGetProductsOnPageQueue = mutableListOf(1)

        assertThat(publishedJobsAfterUpdate(posProductId, productBecameActiveChangeSet())).hasSize(1)
    }

    @Test
    fun `when an image transitions to READY on a matched product deleted on Faire, the product creation job is not published`() {
        val shopifyProduct = createListedShopifyProduct()
        val posProductId = getPosProductId(shopifyProduct)

        deleteOnFaireWithoutReplication(getMatchedFaireProductTokens(posProductId).single())
        assertThat(getMatchedFaireProductTokens(posProductId)).isNotEmpty()

        assertThat(publishedJobsAfterUpdate(posProductId, imageBecameReadyChangeSet(posProductId))).isEmpty()
    }

    private fun publishedJobsAfterUpdate(
        posProductId: Id<DbPosProduct>,
        changeSet: ChangeSet,
    ): List<CreateFaireBrandProductJob> {
        jobPublisher.clearJobs<CreateFaireBrandProductJob>()
        listener.onPosProductUpdated(
            posLinkToken = brandPosTester.posLinkToken!!,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )
        return jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()
    }

    private fun productBecameActiveChangeSet(): ChangeSet {
        val changeSet = MutableChangeSet()
        changeSet += PropertyChange.Scalar(
            DbPosProduct::status,
            ShopifyProduct.Status.draft.name,
            ShopifyProduct.Status.active.name,
        )
        return changeSet
    }

    private fun imageBecameReadyChangeSet(posProductId: Id<DbPosProduct>): ChangeSet {
        val imageId = transactor.callPrimaryReadOnly { session ->
            session.load(posProductId).imagesV2.first().id
        }

        val imageChangeSet = MutableChangeSet()
        imageChangeSet += PropertyChange.Scalar(
            DbPosImageV2::status,
            DbPosImageV2.Status.NOT_READY,
            DbPosImageV2.Status.READY,
        )

        val collectionChangeSet = MutableCollectionChangeSet.create(
            updated = mapOf(imageId to imageChangeSet),
        )

        val changeSet = MutableChangeSet()
        changeSet += PropertyChange.Collection(DbPosProduct::imagesV2, collectionChangeSet)
        return changeSet
    }

    private fun toggleProductListing(shopifyProduct: CreateProductGraphQLProduct, listed: Boolean) {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            if (listed) {
                shopifyClient.listProduct(getShopifyProductId(shopifyProduct))
            } else {
                shopifyClient.unlistProduct(getShopifyProductId(shopifyProduct))
            }
        }
    }

    private fun createListedShopifyProductWithoutAutoCreation(): CreateProductGraphQLProduct {
        setProductAutoCreationEnabled(false)
        val shopifyProduct = createListedShopifyProduct()
        setProductAutoCreationEnabled(true)
        return shopifyProduct
    }

    private fun setProductAutoCreationEnabled(enabled: Boolean) {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            enabled,
        )
    }

    private fun createListedShopifyProduct(): CreateProductGraphQLProduct {
        return shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }
    }

    private fun getPosProductId(shopifyProduct: CreateProductGraphQLProduct): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(
                session,
                brandPosTester.posLinkId!!,
                getShopifyProductId(shopifyProduct).toString(),
            ).id
        }
    }

    private fun deleteOnFaireWithoutReplication(productToken: Token<PRODUCT>) {
        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)
        brandFaireInternalClient.softDeleteProductByToken(productToken)
    }

    private fun getMatchedFaireProductTokens(posProductId: Id<DbPosProduct>): Set<Token<PRODUCT>> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
                session = session,
                posLinkToken = brandPosTester.posLinkToken!!,
                posProductId = posProductId,
            )
        }
    }

    private fun getShopifyProductId(shopifyProduct: CreateProductGraphQLProduct): Long {
        return ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id).toLong()
    }
}
