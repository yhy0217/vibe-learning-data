package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.settings.ShopifyProductImportSetting.ENABLE_FAIRE_PRODUCT_RECREATION_PAST_ORPHANED_DRAFT_PRODUCT_261209
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandPosProductMatchRecomputer
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class FaireProductIdempotenceTokenResolverComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandPosProductMatchRecomputer: BrandPosProductMatchRecomputer

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var createFaireBrandProductJobHandler: CreateFaireBrandProductJobHandler

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()

        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `uses pos product id and zero deleted count when no soft deleted faire products`() {
        val posProductId = createSingleMatchedProduct()

        val idempotenceTokenPrefix = transactor.callReplicaReadOnly { session ->
            FaireProductIdempotenceTokenResolver.getIdempotenceTokenPrefix(session, posProductId)
        }

        assertThat(idempotenceTokenPrefix).isEqualTo("${posProductId}_0")
    }

    @Test
    fun `increments deleted count when matched faire product is soft deleted locally`() {
        val posProductId = createSingleMatchedProduct()
        val faireProductToken = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
            .single()
            .token!!
            .toToken<PRODUCT>()

        transactor.callPrimary { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == faireProductToken }
                .faire_product_option
                .product
                .lifecycle_state2 = Product.LifecycleState.SOFT_DELETED
        }

        val idempotenceTokenPrefix = transactor.callReplicaReadOnly { session ->
            FaireProductIdempotenceTokenResolver.getIdempotenceTokenPrefix(session, posProductId)
        }

        assertThat(idempotenceTokenPrefix).isEqualTo("${posProductId}_1")
    }

    @Test
    fun `increments the count when the only draft faire product was orphaned by deleted pos options`() {
        val orphaned = createFaireProductOrphanedByReplacedShopifyVariants(importAs = DRAFT)

        assertThat(
            getIdempotenceTokenPrefix(orphaned.posProductId, isSkippingOrphanedDraftFaireProductsEnabled = true),
        ).isEqualTo("${orphaned.posProductId}_1")
    }

    @Test
    fun `does not count an orphaned draft faire product when skipping orphaned drafts is disabled`() {
        val orphaned = createFaireProductOrphanedByReplacedShopifyVariants(importAs = DRAFT)

        assertThat(
            getIdempotenceTokenPrefix(orphaned.posProductId, isSkippingOrphanedDraftFaireProductsEnabled = false),
        ).isEqualTo("${orphaned.posProductId}_0")
    }

    @Test
    fun `does not count a draft faire product that is still matched to a live pos option`() {
        val posProductId = createSingleMatchedProduct()

        assertThat(
            getIdempotenceTokenPrefix(posProductId, isSkippingOrphanedDraftFaireProductsEnabled = true),
        ).isEqualTo("${posProductId}_0")
    }

    @Test
    fun `does not count a draft faire product when only some of its pos options were deleted`() {
        val orphaned = createFaireProductOrphanedByReplacedShopifyVariants(
            importAs = DRAFT,
            liveOptionIndexesWhenCreated = listOf(0, 1),
            liveOptionIndexesAfterwards = listOf(1),
        )

        assertThat(
            getIdempotenceTokenPrefix(orphaned.posProductId, isSkippingOrphanedDraftFaireProductsEnabled = true),
        ).isEqualTo("${orphaned.posProductId}_0")
    }

    @Test
    fun `does not count an orphaned faire product that is published`() {
        val orphaned = createFaireProductOrphanedByReplacedShopifyVariants(importAs = PUBLISHED)

        assertThat(
            getIdempotenceTokenPrefix(orphaned.posProductId, isSkippingOrphanedDraftFaireProductsEnabled = true),
        ).isEqualTo("${orphaned.posProductId}_0")
    }

    @Test
    fun `product creation is skipped for an orphaned draft faire product when recreation past orphaned drafts is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_FAIRE_PRODUCT_RECREATION_PAST_ORPHANED_DRAFT_PRODUCT_261209, false)
        val orphaned = createFaireProductOrphanedByReplacedShopifyVariants(importAs = DRAFT)

        val jobRun = runCreateProductJob(orphaned.posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("Product already exists on Faire with different options")
        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).map { it.token })
            .containsExactly(orphaned.faireProductToken.id)
    }

    @Test
    fun `product creation creates a new faire product when the earlier draft was orphaned by deleted pos options`() {
        val orphaned = createFaireProductOrphanedByReplacedShopifyVariants(importAs = DRAFT)

        val jobRun = runCreateProductJob(orphaned.posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val faireProductTokens = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
            .map { it.token!!.toToken<PRODUCT>() }
        assertThat(faireProductTokens).hasSize(2).contains(orphaned.faireProductToken)
        val matchedFaireProductTokens = transactor.callReplicaReadOnly { session ->
            BrandProductOptionMatchQueries.getMatchedFaireBrandProductTokens(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posProductId = orphaned.posProductId,
            )
        }
        assertThat(matchedFaireProductTokens).containsExactly(
            faireProductTokens.single { it != orphaned.faireProductToken },
        )
    }

    @Test
    fun `product creation is skipped for an orphaned faire product that is published`() {
        val orphaned = createFaireProductOrphanedByReplacedShopifyVariants(importAs = PUBLISHED)

        val jobRun = runCreateProductJob(orphaned.posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("Product already exists on Faire with different options")
        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).map { it.token })
            .containsExactly(orphaned.faireProductToken.id)
    }

    private fun runCreateProductJob(posProductId: Id<DbPosProduct>): JobRun = createFaireBrandProductJobHandler.handle(
        CreateFaireBrandProductJob(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = null,
        ),
    )

    private data class OrphanedFaireProduct(
        val posProductId: Id<DbPosProduct>,
        val faireProductToken: Token<PRODUCT>,
    )

    private fun getIdempotenceTokenPrefix(
        posProductId: Id<DbPosProduct>,
        isSkippingOrphanedDraftFaireProductsEnabled: Boolean,
    ): String = transactor.callReplicaReadOnly { session ->
        FaireProductIdempotenceTokenResolver.getIdempotenceTokenPrefix(
            session = session,
            posProductId = posProductId,
            isSkippingOrphanedDraftFaireProductsEnabled = isSkippingOrphanedDraftFaireProductsEnabled,
        )
    }

    private fun createFaireProductOrphanedByReplacedShopifyVariants(
        importAs: ProductCreationLifecycleState,
        liveOptionIndexesWhenCreated: List<Int> = listOf(0),
        liveOptionIndexesAfterwards: List<Int> = listOf(1),
    ): OrphanedFaireProduct {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2)
                    .copy(status = ShopifyProduct.Status.active),
            )
        }
        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, "1").id
        }
        setLiveOptions(posProductId = posProductId, liveOptionIndexes = liveOptionIndexesWhenCreated)
        brandsPosTester.updateBrandSettings { brandLinkSettings ->
            brandLinkSettings.copy(importProductsToFaireAs = importAs)
        }
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            true,
        )
        val jobRun = runCreateProductJob(posProductId)
        assertThat(jobRun.state).describedAs(jobRun.message).isEqualTo(RunState.DONE)
        val faireProductToken = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
            .single()
            .token!!
            .toToken<PRODUCT>()

        setLiveOptions(posProductId = posProductId, liveOptionIndexes = liveOptionIndexesAfterwards)
        brandPosProductMatchRecomputer.recomputeMatchStatusesForPosProduct(
            posLinkToken = brandsPosTester.posLinkToken!!,
            posProductId = posProductId,
        )
        return OrphanedFaireProduct(posProductId, faireProductToken)
    }

    private fun setLiveOptions(posProductId: Id<DbPosProduct>, liveOptionIndexes: List<Int>) {
        transactor.callPrimary { session ->
            session.load(DbPosProduct::class.java, posProductId).options
                .sortedBy { it.external_id }
                .forEachIndexed { index, option ->
                    if (index in liveOptionIndexes) option.undelete(clock) else option.delete()
                    session.update(option)
                }
        }
    }

    private fun createSingleMatchedProduct(productId: Long = 1): Id<DbPosProduct> {
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = productId))
        shopifyIntegrationTester.runPullTasks()
        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(productSelectionType = ALL_PRODUCTS, productCreationLifecycleState = DRAFT),
        )
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, productId.toString()).id
        }
    }
}
