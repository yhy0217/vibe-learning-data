package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.api.isBadRequest
import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_SKU
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest.StateCategory
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.entity_resolution.CreateEntityResolutionRequestJob
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.Companion.ORDERED_SETUP_STAGES
import com.faire.shop_integration.link.brand.ShopifySalesChannelBrandSetupJob
import com.faire.shop_integration.link.brand.ShopifySalesChannelBrandSetupJobHandler
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.APIType.GRAPHQL
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Action.CREATE_OR_UPDATE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.DataStream.PRODUCT
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Direction.PULL
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Labels.ACTION
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Labels.API
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Labels.DATA_STREAM
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Labels.DIRECTION
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Labels.INTEGRATION_SOURCE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Labels.INTEGRATION_TYPE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.PosType.SHOPIFY
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.MerchantScopedShopifyClientFactory
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyMerchantDataStores
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifySalesChannelBrandSetupJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var merchantScopedShopifyClientFactory: MerchantScopedShopifyClientFactory

    @Inject
    private lateinit var shopifyMerchantDataStores: ShopifyMerchantDataStores

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobRunResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var shopifySalesChannelBrandSetupJobHandler: ShopifySalesChannelBrandSetupJobHandler

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val shopifyStoreId = "fake-shopify-id"
    private lateinit var shopifyClient: FakeShopifyClient

    @BeforeEach
    fun setup() {
        shopifyClient = merchantScopedShopifyClientFactory.create(shopifyStoreId)
    }

    @Test
    fun `Run sku based product matching in LINKING state initial setup`() {
        // Create the brand tester without linking to prevent the setup job from running yet
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        // Create Shopify products first (before linking)
        val shopifyClient = merchantScopedShopifyClientFactory.create(shopifyStoreId)
        val sku1 = "test-sku-1"
        val sku2 = "test-sku-2"
        val shopifyProduct1 = shopifyClient.createProduct(
            ShopifyProduct(
                title = "Test Product 1",
                variants = listOf(
                    ShopifyProductVariant(
                        sku = sku1,
                        price = "10.00",
                    ),
                ),
            ),
        ).product!!
        val shopifyProduct2 = shopifyClient.createProduct(
            ShopifyProduct(
                title = "Test Product 2",
                variants = listOf(
                    ShopifyProductVariant(
                        sku = sku2,
                        price = "20.00",
                    ),
                ),
            ),
        ).product!!
        val shopifyVariant1 = shopifyProduct1.variants.single()
        val shopifyVariant2 = shopifyProduct2.variants.single()

        // Create matching Faire products with the same SKUs
        val faireProduct1 = createFaireProduct(
            brandToken = brandsPosTester.brandToken,
            name = "Faire Test Product 1",
            brandCode = sku1,
        )
        val faireProduct2 = createFaireProduct(
            brandToken = brandsPosTester.brandToken,
            name = "Faire Test Product 2",
            brandCode = sku2,
        )
        val faireProductOption1 = faireProduct1.options.single()
        val faireProductOption2 = faireProduct2.options.single()

        // Now link the account, which will trigger the setup job with the products already in place
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, shopifyStoreId)

        // Verify the link is now in LINKED state and setup is complete
        val summary = brandsPosTester.getSummary()
        with(summary) {
            assertThat(state).isEqualTo(PosLinkState.LINKED)
            assertThat(totalOptionsByState[StateCategory.LINKED.name]).isEqualTo(2L)
        }

        // The initial setup should create 2 product matches for 2 pair of same sku products we created above
        val matches = brandsPosTester.searchProductOptionMatches().matches
        val match1 = matches.single { it.match!!.product_option_token == faireProductOption1.token!! }
        val match2 = matches.single { it.match!!.product_option_token == faireProductOption2.token!! }
        assertThat(matches).hasSize(2)

        with(match1) {
            assertThat(pos_product_option!!.pos_product_option_external_id).isEqualTo(shopifyVariant1.id!!.toString())
            assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
            assertThat(match_source).isEqualTo(AUTOMATIC_BY_SKU)
        }

        with(match2) {
            assertThat(pos_product_option!!.pos_product_option_external_id).isEqualTo(shopifyVariant2.id!!.toString())
            assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
            assertThat(match_source).isEqualTo(AUTOMATIC_BY_SKU)
        }
    }

    @Test
    fun `initial setup publishes an entity resolution request job for the new link`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        assertThat(jobPublisher.publishedJobs<CreateEntityResolutionRequestJob>())
            .containsExactly(CreateEntityResolutionRequestJob(brandsPosTester.brandLinkToken!!))
    }

    @Test
    fun `initial setup does not publish an entity resolution request job when the toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117, false)

        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)
        assertThat(jobPublisher.publishedJobs<CreateEntityResolutionRequestJob>()).isEmpty()
    }

    @Test
    fun `relink setup does not publish an entity resolution request job`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().shopifyStoreId("shopify-store").completeIntegrationOnboarding().buildBrandTester()
        jobPublisher.takePublishedJobs<CreateEntityResolutionRequestJob>()
        jobPublisher.takePublishedJobs<ShopifySalesChannelBrandSetupJob>()

        brandsPosTester.unlinkShopifySalesChannel()
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, "shopify-store")

        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>().single().relink).isTrue()
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)
        assertThat(jobPublisher.publishedJobs<CreateEntityResolutionRequestJob>()).isEmpty()
    }

    @Test
    fun `Remain link state in LINKING when initial setup job failed, retry job to move to LINKED`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        jobPublisher.runJobs(false)
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, shopifyStoreId)

        // explicitly move to the wrong stage to fail the next job run.
        val brandLinkToken = transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            dbBrandLink.resetSetupStage()
            dbBrandLink.token
        }

        jobRunResultsTracker.trackResultsFor<ShopifySalesChannelBrandSetupJob>()

        jobPublisher.runJobs(true)
        jobPublisher.publish(ShopifySalesChannelBrandSetupJob(brandLinkToken))

        val setupJobResults = jobRunResultsTracker.getJobRunResults<ShopifySalesChannelBrandSetupJob>()
        assertThat(setupJobResults).hasSize(1)
        with(setupJobResults.single()) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(failed).isTrue()
            assertThat(message).contains("Cannot move setup stage from READY_TO_START to STARTED")
        }

        assertThat(TestErrorAppender.takeLastMessageContaining("Fatal error attempting setup new pos")).isNotNull()
        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.LINKING)
            assertThat(setupStage).isEqualTo(BrandLinkSetupStage.FAILED)
        }
        TestErrorAppender.removeLastMessageContaining(
            "job finished job.name=ShopifySalesChannelBrandSetupJobHandler job.state=ABORTED " +
                "job.message=Cannot move setup stage from READY_TO_START to STARTED",
        )

        brandsPosTester.retryShopifySalesChannelBrandSetupJob()
        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.LINKED)
            assertThat(setupStage).isEqualTo(BrandLinkSetupStage.COMPLETED)
        }
    }

    @Test
    fun `Cannot retry setup job in LINKED state`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, shopifyStoreId)

        assertThatThrownBy {
            brandsPosTester.retryShopifySalesChannelBrandSetupJob()
        }.isBadRequest("Cannot retry linking, the initial setup already completed.")
    }

    @Test
    fun `Cannot retry setup job if in progress`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        jobPublisher.runJobs(false)
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, shopifyStoreId)

        assertThatThrownBy {
            brandsPosTester.retryShopifySalesChannelBrandSetupJob()
        }.isBadRequest("Cannot retry linking, the initial setup is still running.")
    }

    @Test
    fun `do not fetch total products to pull during setup for brands`() {
        shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        assertThat(TestInfoAppender.takeLastMessagesContaining("Not fetching total products to pull")).isNotNull()
    }

    @Test
    fun `re-linking to the same store does not clone order matches`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().shopifyStoreId("shopify-store").completeIntegrationOnboarding().buildBrandTester()
        val brandLinkToken = brandsPosTester.brandLinkToken!!

        val brandOrderTokens = mutableListOf<Token<BRAND_ORDER>>()
        repeat(3) {
            brandOrderTokens.add(createBrandOrder(brandsPosTester.brandToken))
        }

        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val orderMatchOrderTokens = FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLinkToken)
                .map { it.brand_order.token }
            assertThat(orderMatchOrderTokens).containsExactlyInAnyOrderElementsOf(brandOrderTokens)
        }

        clock.advance(1, TimeUnit.DAYS)

        // re-link the same brand link
        brandsPosTester.unlinkShopifySalesChannel()
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, "shopify-store")

        repeat(3) {
            brandOrderTokens.add(createBrandOrder(brandsPosTester.brandToken))
        }

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrderMatches = session.createYawnCriteria(DbFaireBrandOrderMatchTable).list()
            assertThat(dbOrderMatches.map { it.brand_link.token }).allMatch { it == brandLinkToken }

            // matches are not cloned since the old brand link is re-used
            assertThat(dbOrderMatches.map { it.brand_order.token }).containsExactlyInAnyOrderElementsOf(brandOrderTokens)
        }
    }

    @Test
    fun `linking to new stores and back again`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().shopifyStoreId("shopify-store-1").completeIntegrationOnboarding().buildBrandTester()
        val brandLink1Token = brandsPosTester.brandLinkToken!!

        val link1BrandOrderTokens = mutableListOf<Token<BRAND_ORDER>>()
        repeat(3) {
            link1BrandOrderTokens.add(createBrandOrder(brandsPosTester.brandToken))
        }

        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val orderMatchOrderTokens = FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLink1Token)
                .map { it.brand_order.token }
            assertThat(orderMatchOrderTokens).containsExactlyInAnyOrderElementsOf(link1BrandOrderTokens)
        }

        // change to a new brand link
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.unlinkShopifySalesChannel()
        shopifyAppLinker.installSalesChannelApp("shopify-store-2")
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, "shopify-store-2")
        val brandLink2Token = brandsPosTester.brandLinkToken!!

        val link2BrandOrderTokens = mutableListOf<Token<BRAND_ORDER>>()
        repeat(3) {
            link2BrandOrderTokens.add(createBrandOrder(brandsPosTester.brandToken))
        }

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val dbOrderMatches = FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLink2Token)

            // matches are cloned from the old brand link to the new one
            assertThat(dbOrderMatches.map { it.brand_order.token })
                .containsExactlyInAnyOrderElementsOf(link1BrandOrderTokens + link2BrandOrderTokens)
            val dbClonedOrderMatches = dbOrderMatches.filter { it.brand_order.token !in link2BrandOrderTokens }
            assertThat(dbClonedOrderMatches).allMatch { it.remaining_retries == 0 }

            // old matches are unchanged
            val oldOrderMatchOrderTokens = FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLink1Token)
                .map { it.brand_order.token }
            assertThat(oldOrderMatchOrderTokens).containsExactlyInAnyOrderElementsOf(link1BrandOrderTokens)
        }

        // change to a new brand link
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.unlinkShopifySalesChannel()
        shopifyAppLinker.installSalesChannelApp("shopify-store-3")
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, "shopify-store-3")
        val brandLink3Token = brandsPosTester.brandLinkToken!!

        val link3BrandOrderTokens = mutableListOf<Token<BRAND_ORDER>>()
        repeat(3) {
            link3BrandOrderTokens.add(createBrandOrder(brandsPosTester.brandToken))
        }

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val dbOrderMatches = FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLink3Token)

            // matches are cloned from the old brand link to the new one
            assertThat(dbOrderMatches.map { it.brand_order.token })
                .containsExactlyInAnyOrderElementsOf(link1BrandOrderTokens + link2BrandOrderTokens + link3BrandOrderTokens)
            val dbClonedOrderMatches = dbOrderMatches.filter { it.brand_order.token !in link3BrandOrderTokens }
            assertThat(dbClonedOrderMatches).allMatch { it.remaining_retries == 0 }

            // old matches are unchanged
            var oldOrderMatchOrderTokens = (FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLink1Token))
                .map { it.brand_order.token }
            assertThat(oldOrderMatchOrderTokens)
                .containsExactlyInAnyOrderElementsOf(link1BrandOrderTokens)

            oldOrderMatchOrderTokens = (FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLink2Token))
                .map { it.brand_order.token }
            assertThat(oldOrderMatchOrderTokens)
                .containsExactlyInAnyOrderElementsOf(link1BrandOrderTokens + link2BrandOrderTokens)
        }

        // re-link to original POS store
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.unlinkShopifySalesChannel()
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, "shopify-store-1")

        transactor.callPrimaryReadOnly { session ->
            val dbOrderMatches = FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLink1Token)

            // matches are cloned from the new brand links to the original
            assertThat(dbOrderMatches.map { it.brand_order.token })
                .containsExactlyInAnyOrderElementsOf(link1BrandOrderTokens + link2BrandOrderTokens + link3BrandOrderTokens)
            val dbClonedOrderMatches = dbOrderMatches.filter { it.brand_order.token !in link1BrandOrderTokens }
            assertThat(dbClonedOrderMatches).allMatch { it.remaining_retries == 0 }
        }
    }

    @Test
    fun `linking shop pulls location and products`() {
        val merchantId = "default_merchant_id"

        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        val shopifyClient = merchantScopedShopifyClientFactory.create(merchantId)
        shopifyMerchantDataStores.createDefaultLocationOnInit = false

        val shopifyProduct = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        price = "4",
                    ),
                ),
            ),
        ).product
        val locationId = shopifyClient.addLocation("Location 1").id

        shopifyAppLinker.installSalesChannelApp(merchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, merchantId)

        val posLinkId = transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findExistingPosLinksByMerchantId(session, RetailerPosType.SHOPIFY, merchantId).single().id
        }

        val locationIds = transactor.callPrimaryReadOnly { session ->
            PosLocationQueries.findActiveExternalIds(session, posLinkId)
        }
        assertThat(locationIds).containsExactly(locationId.toString())

        transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = posLinkId,
                externalId = shopifyProduct!!.id!!.toString(),
            )
            assertThat(dbPosProduct.name).isEqualTo(shopifyProduct.title)
            with(dbPosProduct.options.single()) {
                assertThat(prices.single().price_minor).isEqualTo(4_00L)
                assertThat(prices.single().currency_code).isEqualTo("USD")
                assertThat(price_amount).isEqualTo(4_00L)
                assertThat(price_currency).isEqualTo("USD")
            }
        }

        assertTotalShopifyProductPulledMetricCountIs(1)
    }

    @Test
    fun `Skip job if the brand link is LINKED and the setup is complete`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            with(dbBrandLink) {
                assertThat(linkState).isEqualTo(DbBrandLink.BrandLinkState.LINKED)
                assertThat(setupStage).isEqualTo(BrandLinkSetupStage.COMPLETED)
            }
        }

        val jobRun = brandsPosTester.inBrandLinkScope {
            shopifySalesChannelBrandSetupJobHandler.handleInTokenScope(
                ShopifySalesChannelBrandSetupJob(brandsPosTester.brandLinkToken!!, relink = false),
            )
        }

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Skipping sales channel setup as brand link is LINKED and has completed setup")
        }
    }

    @Test
    fun `can complete setup job from any stage of the setup process`() {
        val startStageIndex = ORDERED_SETUP_STAGES.indexOf(BrandLinkSetupStage.NOT_STARTED)
        val endStageIndex = ORDERED_SETUP_STAGES.indexOf(BrandLinkSetupStage.COMPLETED)

        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, shopifyStoreId)

        for (currentStageIndex in startStageIndex..endStageIndex) {
            transactor.callPrimary { session ->
                val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!

                if (dbBrandLink.linkState == DbBrandLink.BrandLinkState.LINKED) {
                    dbBrandLink.moveToUnlinkedState()
                    dbBrandLink.pos_link.moveFromLinkedToLinkingState()
                    dbBrandLink.moveToLinkingState()
                }

                for (indexOfStageToAdvanceTo in ORDERED_SETUP_STAGES.indexOf(BrandLinkSetupStage.STARTED)..currentStageIndex) {
                    dbBrandLink.advanceSetupStage(ORDERED_SETUP_STAGES[indexOfStageToAdvanceTo])
                }

                session.update(dbBrandLink)
            }

            brandsPosTester.inBrandLinkScope {
                shopifySalesChannelBrandSetupJobHandler.handleInTokenScope(
                    ShopifySalesChannelBrandSetupJob(brandsPosTester.brandLinkToken!!, relink = false),
                )
            }

            transactor.callPrimaryReadOnly { session ->
                val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
                with(dbBrandLink) {
                    assertThat(linkState).isEqualTo(DbBrandLink.BrandLinkState.LINKED)
                    assertThat(setupStage).isEqualTo(BrandLinkSetupStage.COMPLETED)
                }
            }
        }
    }

    @Test
    fun `initialSetup does not fail when GraphQLError occurs during product pulling`() {
        // Make shopify throw GraphQLError when pulling products
        productsGraphQLClient.failOnGetProductsPageWithGraphQLError = 1

        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, shopifyStoreId)

        brandsPosTester.inBrandLinkScope {
            shopifySalesChannelBrandSetupJobHandler.handleInTokenScope(
                ShopifySalesChannelBrandSetupJob(brandsPosTester.brandLinkToken!!, relink = false),
            )
        }

        // Setup should complete successfully despite GraphQLError during product pulling
        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.LINKED)
            assertThat(setupStage).isEqualTo(BrandLinkSetupStage.COMPLETED)
        }

        assertThat(TestErrorAppender.takeLastMessageContaining("Failed to pull products from Shopify during setup due to GraphQL error")).isNotNull()
    }

    private fun createBrandOrder(brandToken: Token<BRAND>): Token<BRAND_ORDER> {
        val product = createFaireProduct(brandToken = brandToken)
        val productOption = product.options.single()
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = productOption.token,
                        productToken = product.token,
                    ),
                ),
            ),
        )
        return brandOrder.token!!.toToken()
    }

    private fun createFaireProduct(
        brandToken: Token<BRAND>,
        name: String? = null,
        brandCode: String = "ABC-123 ${SecureRandomString.random(6)}",
    ): Product {
        val builder = productBuilderProvider.get()
        if (name != null) {
            builder.setName(name)
        }
        return builder
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = brandCode,
            ) { lifecycleState = UNPUBLISHED }
            .build(brandToken)
    }

    private fun assertTotalShopifyProductPulledMetricCountIs(count: Int) {
        assertThatMetric(SynchronizationMetric)
            .withLabels(
                INTEGRATION_SOURCE withValue SHOPIFY_SALES_CHANNEL_BRAND,
                INTEGRATION_TYPE withValue SHOPIFY,
                DATA_STREAM withValue PRODUCT,
                DIRECTION withValue PULL,
                ACTION withValue CREATE_OR_UPDATE,
                API withValue GRAPHQL,
            )
            .hasCountOf(count)
    }
}
