package com.faire.shop_integration.faire.brand.product_match

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product.CreatedBy
import com.faire.proto.data.Product.CreatedWith
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.measurements.Measurements
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.retailers.internal_service.InternalProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.BRAND_LINK_NOT_LINKED
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.FAIRE_PRODUCT_MATCHED_TO_MULTIPLE_POS_PRODUCTS
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.FAIRE_PRODUCT_NOT_UNPUBLISHED
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.POS_PRODUCT_DELETED
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.POS_PRODUCT_HAS_NO_LIVE_OPTIONS
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.POS_PRODUCT_NOT_ACTIVE
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.POS_PRODUCT_UNPUBLISHED
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.STATUS_SYNC_NOT_RELEASED
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosProductPersistor
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val SECOND_SHOPIFY_VARIANT_ID = 789L
private const val SECOND_POS_OPTION_EXTERNAL_ID = "789"
private const val EXTRA_SKU = "extra-sku"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class RepublishIncidentUnlistedProductJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var handler: RepublishIncidentUnlistedProductJobHandler

    @Inject
    private lateinit var shopifyDbPosProductPersistor: ShopifyDbPosProductPersistor

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var faireInternalProduct: InternalProduct
    private lateinit var shopifyProduct: ShopifyProduct
    private lateinit var posProductId: Id<DbPosProduct>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `publishes unpublished product with shopify integration backfill source`() {
        setupUnpublishedMatchedProduct()

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val updateRequests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(updateRequests).isNotEmpty()
        val updateRequest = updateRequests.last()
        assertThat(updateRequest.product!!.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        with(updateRequest.source!!) {
            assertThat(createdWith).isEqualTo(CreatedWith.SHOPIFY_INTEGRATION_BACKFILL)
            assertThat(createdBy).isEqualTo(CreatedBy.FAIRE)
        }
    }

    @Test
    fun `skips when brand link is unlinked`() {
        setupUnpublishedMatchedProduct()
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, brandsPosTester.posLinkToken!!)!!
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(BRAND_LINK_NOT_LINKED.name)
    }

    @Test
    fun `skips when status sync is not released`() {
        setupUnpublishedMatchedProduct()
        toggleProductStatusSyncFeature(false)

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(STATUS_SYNC_NOT_RELEASED.name)
    }

    @Test
    fun `skips when pos product is deleted`() {
        setupUnpublishedMatchedProduct()
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            dbPosProduct.deleted = true
            session.update(dbPosProduct)
        }

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(POS_PRODUCT_DELETED.name)
    }

    @Test
    fun `skips when pos product is unpublished`() {
        setupUnpublishedMatchedProduct()
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            dbPosProduct.published = false
            session.update(dbPosProduct)
        }

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(POS_PRODUCT_UNPUBLISHED.name)
    }

    @Test
    fun `skips when pos product is not active`() {
        setupUnpublishedMatchedProduct()
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            dbPosProduct.status = ShopifyProduct.Status.draft.name
            session.update(dbPosProduct)
        }

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(POS_PRODUCT_NOT_ACTIVE.name)
    }

    @Test
    fun `skips when pos product has no live options`() {
        setupUnpublishedMatchedProduct()
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            for (option in dbPosProduct.options.toList()) {
                option.delete()
                session.update(option)
            }
        }

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(POS_PRODUCT_HAS_NO_LIVE_OPTIONS.name)
    }

    @Test
    fun `publishes when matched pos option is deleted but pos product has an unmatched live variant`() {
        setupUnpublishedMatchedProduct()
        val matchedPosOptionId = getMatchedPosOptionId()
        addUnmatchedLivePosOption()
        deletePosOption(matchedPosOptionId)

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `publishes when the only live pos product is reachable through a soft-deleted faire option`() {
        setupUnpublishedMatchedProduct()
        val faireProductToken = faireInternalProduct.token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == faireProductToken }
                .faire_product_option
                .lifecycle_state2 = LifecycleState.SOFT_DELETED
        }

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `skips when faire product is already published`() {
        setupUnpublishedMatchedProduct()
        transactor.callPrimary { session ->
            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(
                session,
                faireInternalProduct.token!!.toToken(),
            )
            dbFaireBrandProduct.lifecycle_state2 = LifecycleState.PUBLISHED
            session.update(dbFaireBrandProduct)
        }

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(FAIRE_PRODUCT_NOT_UNPUBLISHED.name)
    }

    @Test
    fun `skips when faire product is matched to multiple pos products`() {
        setupUnpublishedMatchedProduct()
        addSecondPosProductMatchedToSameFaireProduct()

        val jobRun = handler.handleInTokenScope(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(FAIRE_PRODUCT_MATCHED_TO_MULTIPLE_POS_PRODUCTS.name)
    }

    private fun setupUnpublishedMatchedProduct() {
        toggleProductStatusSyncFeature(true)

        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = DRAFT) }

        shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )

        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = PUBLISHED) }

        faireInternalProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.findActiveIdsToImportByPosLink(session, brandsPosTester.posLinkId!!).single()
        }

        transactor.callPrimary { session ->
            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(
                session,
                faireInternalProduct.token!!.toToken(),
            )
            dbFaireBrandProduct.lifecycle_state2 = LifecycleState.UNPUBLISHED
            session.update(dbFaireBrandProduct)
        }
    }

    private fun addSecondPosProductMatchedToSameFaireProduct() {
        clock.advance(1L, TimeUnit.MINUTES)
        val secondShopifyProduct = shopifyProduct.copy(
            id = 456,
            updatedAt = clock.currentInstant().toString(),
            variants = listOf(
                ShopifyProductVariant(
                    id = SECOND_SHOPIFY_VARIANT_ID,
                    updatedAt = clock.currentInstant().toString(),
                    option1 = "Second Product Variant",
                    sku = "SKU-789",
                    weight = 1.0,
                    weightUnit = "lb",
                ),
            ),
            options = listOf(
                shopifyProduct.options.single().copy(
                    values = listOf("Second Product Variant"),
                ),
            ),
        )
        shopifyClient.addProduct(secondShopifyProduct, enrich = true)
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(
                session,
                brandsPosTester.posLinkToken!!,
            )
            shopifyDbPosProductPersistor.createProduct(
                session = session,
                dbPosLink = dbPosLink,
                shopifyProduct = secondShopifyProduct,
                useCompareAtPriceIfMeetsCriteria = true,
            )
        }

        val faireProductToken = faireInternalProduct.token!!.toToken<PRODUCT>()
        val extraOptionEvent = serviceEventFixture.createProductOption(
            name = "Extra",
            productToken = faireProductToken,
            brandToken = brandToken,
            lifecycleState = LifecycleState.UNPUBLISHED,
            prices = listOf(),
            measurements = Measurements(),
            brandCode = EXTRA_SKU,
            productVariations = listOf(ProductOptionEvent.ProductVariation(name = "Style", value = "Extra")),
        )
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = faireProductToken,
            productOptionToken = extraOptionEvent.token,
            onHandQuantity = InventoryQuantity.Untracked,
        )
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(extraOptionEvent.token, SECOND_POS_OPTION_EXTERNAL_ID, releaseConflictingMatches = true)

        transactor.callPrimary { session ->
            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(
                session,
                faireInternalProduct.token!!.toToken(),
            )
            dbFaireBrandProduct.lifecycle_state2 = LifecycleState.UNPUBLISHED
            session.update(dbFaireBrandProduct)
        }
    }

    private fun getMatchedPosOptionId(): Id<DbPosProductOption> {
        val faireProductToken = faireInternalProduct.token!!.toToken<PRODUCT>()
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == faireProductToken }
                .pos_product_option!!.id
        }
    }

    private fun deletePosOption(posOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            session.load(posOptionId).delete()
        }
    }

    private fun addUnmatchedLivePosOption() {
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val extraOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosProduct.pos_link,
                dbPosProduct = dbPosProduct,
                externalId = "999",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            )
            session.save(extraOption)
        }
    }

    private fun buildJob(): RepublishIncidentUnlistedProductJob {
        return RepublishIncidentUnlistedProductJob(
            posLinkToken = brandsPosTester.posLinkToken!!,
            productToken = faireInternalProduct.token!!.toToken<PRODUCT>(),
            posProductId = posProductId,
        )
    }

    private fun toggleProductStatusSyncFeature(enabled: Boolean) {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            enabled,
        )
    }
}
