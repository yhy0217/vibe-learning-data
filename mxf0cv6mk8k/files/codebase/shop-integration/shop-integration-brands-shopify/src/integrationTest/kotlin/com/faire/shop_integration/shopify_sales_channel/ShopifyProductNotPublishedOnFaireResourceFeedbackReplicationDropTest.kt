package com.faire.shop_integration.shopify_sales_channel

import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.TRIGGER_POST_SHOPIFY_PRODUCT_RESOURCE_FEEDBACK_DEBOUNCE_MINUTES
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJob
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJobHandler
import com.faire.shop_integration.link.brand.BrandActiveShopifyIntegrationCache
import com.faire.shop_integration.syncpos.common.UnlinkReason
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient.Companion.RESOURCE_FEEDBACK_SUCCESS_STATE
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyProductNotPublishedOnFaireResourceFeedbackReplicationDropTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var faireBrandProductPullerJobHandler: FaireBrandProductPullerJobHandler

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandActiveShopifyIntegrationCache: BrandActiveShopifyIntegrationCache

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        settingsMutator.writeSingleValue(TRIGGER_POST_SHOPIFY_PRODUCT_RESOURCE_FEEDBACK_DEBOUNCE_MINUTES, 2)
    }

    @Test
    fun `stale mirror from a dropped publish event does not produce false not-published feedback and heals on the next real trigger`() {
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.DRAFT) }

        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }
        val shopifyProductId = shopifyProduct.id!!.toString()
        val externalOptionId = shopifyProduct.variants.single().id.toString()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()
        val faireOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        assertThat(faireProduct.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
        pullFaireProductUpdates(brandsPosTester.brandToken)

        flushDebouncedResourceFeedbackJobs()

        setShopifyIntegrationActive(false)
        serviceEventFixture.updateProduct(faireProductToken) { event ->
            event.copy(lifecycleState = Product.LifecycleState.PUBLISHED)
        }

        val mirrorStateAfterDroppedEvent = transactor.callPrimaryReadOnly { session ->
            FaireBrandProductQueries.findByToken(session, faireProductToken).lifecycle_state2
        }
        assertThat(mirrorStateAfterDroppedEvent).isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(
            brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single().lifecycleState,
        ).isEqualTo(Product.LifecycleState.PUBLISHED)

        setShopifyIntegrationActive(true)

        shopifyClient.resetProductResourceFeedback(shopifyProductId)
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        brandsPosTester.matchSingle(
            productOptionToken = faireOptionToken,
            externalOptionId = null,
            matchStatus = ManualMatchStatus.IGNORED,

            releaseConflictingMatches = true,
        )
        brandsPosTester.matchSingle(
            productOptionToken = faireOptionToken,
            externalOptionId = externalOptionId,
            matchStatus = ManualMatchStatus.MATCHED,

            releaseConflictingMatches = true,
        )
        flushDebouncedResourceFeedbackJobs()

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProductId)
        assertThat(feedback).isNotNull()
        assertThat(feedback!!.state).isEqualTo(RESOURCE_FEEDBACK_SUCCESS_STATE)
        assertThat(feedback.messages).isEmpty()

        val healedMirrorState = transactor.callPrimaryReadOnly { session ->
            FaireBrandProductQueries.findByToken(session, faireProductToken).lifecycle_state2
        }
        assertThat(healedMirrorState).isEqualTo(Product.LifecycleState.PUBLISHED)
    }

    @Test
    fun `without a trigger a dropped publish event leaves the mirror stale and unhealed`() {
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.DRAFT) }

        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()
        pullFaireProductUpdates(brandsPosTester.brandToken)
        flushDebouncedResourceFeedbackJobs()

        setShopifyIntegrationActive(false)
        serviceEventFixture.updateProduct(faireProductToken) { event ->
            event.copy(lifecycleState = Product.LifecycleState.PUBLISHED)
        }
        setShopifyIntegrationActive(true)

        flushDebouncedResourceFeedbackJobs()

        val mirrorState = transactor.callPrimaryReadOnly { session ->
            FaireBrandProductQueries.findByToken(session, faireProductToken).lifecycle_state2
        }
        assertThat(mirrorState).isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(
            brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single().lifecycleState,
        ).isEqualTo(Product.LifecycleState.PUBLISHED)
    }

    private fun setShopifyIntegrationActive(active: Boolean) {
        val posLinkId = brandsPosTester.posLinkId!!
        transactor.callPrimary { session ->
            val dbPosLink = session.load<DbPosLink>(posLinkId)
            if (active) {
                dbPosLink.advanceToLinkingState()
                dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())
            } else {
                dbPosLink.unlink(clock.currentInstant(), UnlinkReason.APP_UNINSTALL, invalidateCredentials = false)
            }
            session.update(dbPosLink)
        }
        brandActiveShopifyIntegrationCache.invalidate(brandsPosTester.brandToken)
    }

    private fun flushDebouncedResourceFeedbackJobs() {
        clock.advance(3, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()
    }

    private fun pullFaireProductUpdates(brandToken: Token<BRAND>) {
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandToken, syncAll = true))
    }
}
