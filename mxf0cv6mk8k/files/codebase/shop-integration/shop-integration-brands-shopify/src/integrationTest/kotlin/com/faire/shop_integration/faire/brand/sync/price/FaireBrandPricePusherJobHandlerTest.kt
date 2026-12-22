package com.faire.shop_integration.faire.brand.sync.price

import com.faire.address.Country.USA
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.CountryGroup.NORTH_AMERICA
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice.Price
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.BrandProductOptionMatchDetails
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.replaceVariantPresentmentPrices
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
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

private const val CATALOGS_REJECTION_MESSAGE = "Option prices do not match the product variation structure"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class FaireBrandPricePusherJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var faireBrandPricePusherJobHandler: FaireBrandPricePusherJobHandler

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken

        posLinkToken = brandsPosTester.posLinkToken!!
        posLinkId = brandsPosTester.posLinkId!!

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = true),
            ),
        )

        // TODO(FD-234190): remove this once we can always run SKU matching before auto product creation
        // disable auto product creation because some tests on this class rely on the automatic SKU matching feature to
        // match products and options, however the automatic product creation also runs and creates new products before
        // they are matched which interferes with the tests.
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `job only runs when push prices setting is on`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = false),
            ),
        )

        val faireBrandPricePusherJob = FaireBrandPricePusherJob(
            identifierToken = brandsPosTester.brandLinkToken!!,
            optionMatchIds = setOf(),
            faireProductId = Id.generate(),
        )
        assertThat(faireBrandPricePusherJobHandler.handle(faireBrandPricePusherJob).state).isEqualTo(RunState.SKIPPED)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = true),
            ),
        )

        assertThat(faireBrandPricePusherJobHandler.handle(faireBrandPricePusherJob).state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `job only runs when brand onboarding has been completed`() {
        brandsPosTester.resetIntegrationOnboardingStage()

        val faireBrandPricePusherJob = FaireBrandPricePusherJob(
            identifierToken = brandsPosTester.brandLinkToken!!,
            optionMatchIds = setOf(),
            faireProductId = Id.generate(),
        )
        val jobRun = faireBrandPricePusherJobHandler.handle(faireBrandPricePusherJob)
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Brand hasn't finished integration onboarding flow yet.")
    }

    @Test
    fun `price sync does not run for brand link that is not active`() {
        val brandLinkToken = brandsPosTester.brandLinkToken!!

        brandsPosTester.unlinkShopifySalesChannel()

        val jobRunUnlinked = faireBrandPricePusherJobHandler.handle(
            FaireBrandPricePusherJob(
                identifierToken = brandLinkToken,
                optionMatchIds = setOf(),
                faireProductId = Id.generate(),
            ),
        )
        assertThat(jobRunUnlinked.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRunUnlinked.message).isEqualTo("Brand link $brandLinkToken is not active")

        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        brandsPosTester.updateBrandSettings { it.copy(pushPrices = true) }

        val jobRunLinked = faireBrandPricePusherJobHandler.handle(
            FaireBrandPricePusherJob(
                identifierToken = brandLinkToken,
                optionMatchIds = setOf(),
                faireProductId = Id.generate(),
            ),
        )
        assertThat(jobRunLinked.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `updates faire prices only when push prices setting is on`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = false),
            ),
        )

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val shopifyProduct = testProducts.shopifyProducts.single()

        assertThat(shopifyProduct.variants.first().price).isNull()
        val initialFaireProductOptionPrices = brandFaireInternalClient.getAllProducts(brandToken.id).single().options.first().prices

        val shopifyProductWithUpdatedPresentmentPrice = shopifyProduct.replaceVariantPresentmentPrices(
            listOf(
                PresentmentPrice(
                    Price(
                        amount = "20.00",
                        currencyCode = "USD",
                    ),
                ),
            ),
        )
        shopifyClient.updateProduct(
            product = shopifyProductWithUpdatedPresentmentPrice,
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        assertThat(jobPublisher.publishedJobsCount<FaireBrandPricePusherJob>()).isEqualTo(0)
        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        assertThat(updatedFaireProduct.options.first().prices).isEqualTo(initialFaireProductOptionPrices)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = true),
            ),
        )

        // New update to shopify price also updates faire price
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",

                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        assertThat(jobPublisher.publishedJobsCount<FaireBrandPricePusherJob>()).isEqualTo(1)
        val updatedFaireProduct2 = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct2.options.first().prices.single()) {
            assertThat(wholesalePrice?.amountCents).isEqualTo(20_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(40_00L)
        }
    }

    @Test
    fun `only update prices for product option matches in state MATCHED`() {
        shopifyWebhookService.toggleWebhooks(true)
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()
        clock.advance(1, TimeUnit.DAYS)

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 3,
            numberOfOptionPairsPerProduct = 1,
        )

        val faireProductToUnmatch = productBuilderProvider.get().build(brandsPosTester.brandToken)
        val faireProductToDelete = testProducts.faireProducts[0]
        val faireProductToIgnore = testProducts.faireProducts[1]
        val faireMatchedProduct = testProducts.faireProducts[2]
        val pricesBeforeMatchUpdates = brandFaireInternalClient.getAllProducts(brandToken.id, includeDeleted = true)
            .associate { product -> product.token to product.options.single().prices }

        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProductToDelete.token!!.toToken(),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProductToUnmatch.options.single().token!!.toToken(),
            externalOptionId = null,
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.UNMATCHED,
        )

        brandsPosTester.matchSingle(
            productOptionToken = faireProductToIgnore.options.single().token!!.toToken(),
            externalOptionId = null,
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.IGNORED,
        )

        assertThat(getMatchStatusFromProductOptionToken(faireProductToUnmatch.options.single().token!!.toToken()))
            .isEqualTo(BrandProductOptionMatchDetails.MatchStatus.UNMATCHED)

        assertThat(getMatchStatusFromProductOptionToken(faireProductToDelete.options.single().token!!.toToken()))
            .isEqualTo(BrandProductOptionMatchDetails.MatchStatus.DELETED_FROM_FAIRE)

        assertThat(getMatchStatusFromProductOptionToken(faireProductToIgnore.options.single().token!!.toToken()))
            .isEqualTo(BrandProductOptionMatchDetails.MatchStatus.IGNORED)

        assertThat(getMatchStatusFromProductOptionToken(faireMatchedProduct.options.single().token!!.toToken()))
            .isEqualTo(BrandProductOptionMatchDetails.MatchStatus.MATCHED)

        testProducts.shopifyProducts.forEach { shopifyProduct ->
            shopifyClient.updateProduct(
                product = shopifyProduct.replaceVariantPresentmentPrices(
                    listOf(
                        PresentmentPrice(
                            Price(
                                amount = "45.00",
                                currencyCode = "USD",
                            ),
                        ),
                    ),
                ),
                enrich = false,
                populateInventoryItems = false,
            )
        }
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        val updatedProducts = brandFaireInternalClient.getAllProducts(brandToken.id, includeDeleted = true)

        assertThat(updatedProducts.firstOrNull { it.token == faireProductToDelete.token }!!.options.single().prices).isEqualTo(
            pricesBeforeMatchUpdates[faireProductToDelete.token],
        )
        assertThat(updatedProducts.firstOrNull { it.token == faireProductToIgnore.token }!!.options.single().prices).isEqualTo(
            pricesBeforeMatchUpdates[faireProductToIgnore.token],
        )
        assertThat(updatedProducts.firstOrNull { it.token == faireProductToUnmatch.token }!!.options.single().prices).isEqualTo(
            pricesBeforeMatchUpdates[faireProductToUnmatch.token],
        )

        with(updatedProducts.firstOrNull { it.token == faireMatchedProduct.token }!!.options.single().prices.single()) {
            assertThat(wholesalePrice!!.amountCents).isEqualTo(22_50L)
            assertThat(retailPrice!!.amountCents).isEqualTo(45_00L)
        }
    }

    @Test
    fun `updates faire prices when match made with new shopify price`() {
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        shopifyClient.updateProduct(
            product = testProducts.shopifyProducts.single().replaceVariantPrices(
                price = "40.00",
            ),
            enrich = false,
            populateInventoryItems = false,
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val faireProduct = testProducts.faireProducts.single()
        transactor.callReplicaReadOnly { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleOrNullByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = faireProduct.options.single().token!!.toToken(),
            )!!
            with(dbBrandProductOptionMatch) {
                assertThat(pos_product_option?.price_amount).isEqualTo(4000)
                assertThat(match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.MATCHED)
            }
        }

        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        assertThat(updatedFaireProduct.options.single().prices).contains(
            InternalProductOption.Price(
                wholesalePrice = FaireMoney(
                    amountCents = 2000,
                    currency = "USD",
                ),
                retailPrice = FaireMoney(
                    amountCents = 4000,
                    currency = "USD",
                ),
            ),
        )
    }

    @Test
    fun `updates faire prices when shopify variant prices are updated`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()

        val shopifyProduct = testProducts.shopifyProducts.single()
        assertThat(shopifyProduct.variants.first().price).isNull()

        val optionMatchId = transactor.callReplicaReadOnly { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleOrNullByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = faireProduct.options.single().token!!.toToken(),
            )!!
            with(dbBrandProductOptionMatch) {
                assertThat(pos_product_option?.sku).isEqualTo(shopifyProduct.variants.first().sku)
                assertThat(pos_product_option?.price_amount).isEqualTo(0) // Shopify defaults to 0.00 for variant price
                assertThat(pos_product_option?.price_currency).isEqualTo("USD")
                assertThat(match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.MATCHED)
            }
            dbBrandProductOptionMatch.id
        }

        // Job published when match was made
        assertThat(jobPublisher.lastPublishedJob<FaireBrandPricePusherJob>().optionMatchIds).containsExactly(optionMatchId)

        // Update price
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPrices(
                price = "20.00",
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        assertThat(jobPublisher.lastPublishedJob<FaireBrandPricePusherJob>().optionMatchIds).containsExactly(optionMatchId)

        var updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        assertThat(updatedFaireProduct.options.single().prices).contains(
            InternalProductOption.Price(
                wholesalePrice = FaireMoney(
                    amountCents = 1000,
                    currency = "USD",
                ),
                retailPrice = FaireMoney(
                    amountCents = 2000,
                    currency = "USD",
                ),
            ),
        )

        // Update presentment price
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",

                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        assertThat(jobPublisher.lastPublishedJob<FaireBrandPricePusherJob>().optionMatchIds).containsExactly(optionMatchId)

        updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        assertThat(updatedFaireProduct.options.single().prices).contains(
            InternalProductOption.Price(
                wholesalePrice = FaireMoney(
                    amountCents = 2000,
                    currency = "USD",
                ),
                retailPrice = FaireMoney(
                    amountCents = 4000,
                    currency = "USD",
                ),
            ),
        )
    }

    @Test
    fun `update faire prices in usd or shop's currency`() {
        shopifyClient.shopCurrency = "CAD"
        shopifyClient.addLocation("CAN")
        shopifyIntegrationTester.runPullTasks()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        var shopifyProduct = testProducts.shopifyProducts.single()

        // Update presentment price with CAD
        shopifyProduct = shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "50.00",
                            currencyCode = "CAD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        var updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        assertThat(updatedFaireProduct.options.single().prices).contains(
            InternalProductOption.Price(
                wholesalePrice = FaireMoney(
                    amountCents = 2500,
                    currency = "CAD",
                ),
                retailPrice = FaireMoney(
                    amountCents = 5000,
                    currency = "CAD",
                ),
            ),
        )

        // Update presentment price with USD
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",
                        ),
                    ),
                    PresentmentPrice(
                        Price(
                            amount = "52.00",
                            currencyCode = "CAD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        assertThat(updatedFaireProduct.options.single().prices).contains(
            InternalProductOption.Price(
                wholesalePrice = FaireMoney(
                    amountCents = 2000,
                    currency = "USD",
                ),
                retailPrice = FaireMoney(
                    amountCents = 4000,
                    currency = "USD",
                ),
            ),
            InternalProductOption.Price(
                wholesalePrice = FaireMoney(
                    amountCents = 2600,
                    currency = "CAD",
                ),
                retailPrice = FaireMoney(
                    amountCents = 5200,
                    currency = "CAD",
                ),
            ),
        )
    }

    @Test
    fun `update multiple faire options prices for one product`() {
        shopifyClient.addLocation("location 1")
        brandsPosTester.toggleAutomaticSkuMatching(true)
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 2,
        )

        val shopifyProduct = testProducts.shopifyProducts.single()
        with(shopifyProduct) {
            assertThat(variants[0].price).isNull()
            assertThat(variants[1].price).isNull()
        }

        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",

                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()

        with(updatedFaireProduct.options[0].prices.single()) {
            assertThat(wholesalePrice?.amountCents).isEqualTo(20_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(40_00L)
        }
        with(updatedFaireProduct.options[1].prices.single()) {
            assertThat(wholesalePrice?.amountCents).isEqualTo(20_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(40_00L)
        }
    }

    @Test
    fun `aborts without retrying when catalogs rejects the price update`() {
        brandsPosTester.togglePushPrices(true)
        val faireProduct = seedSingleOptionFaireProduct()
        val job = buildPricePusherJob(faireProduct)
        brandFaireInternalClient.productPriceUpdateApiFailureException = ApiFailureException(
            ApiFailure(
                reason = ApiFailureReason.BAD_REQUEST,
                httpCode = 400,
                message = CATALOGS_REJECTION_MESSAGE,
            ),
        )

        with(faireBrandPricePusherJobHandler.handle(job)) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).isEqualTo(
                "Catalogs rejected the price update for product ${faireProduct.token} on brand link " +
                    "${brandsPosTester.brandLinkToken} (400): $CATALOGS_REJECTION_MESSAGE",
            )
        }
    }

    @Test
    fun `propagates retryable catalogs failures`() {
        brandsPosTester.togglePushPrices(true)
        val job = buildPricePusherJob(seedSingleOptionFaireProduct())
        val catalogsFailure = ApiFailureException(
            ApiFailure(
                reason = ApiFailureReason.CONFLICT,
                httpCode = 409,
                message = CATALOGS_REJECTION_MESSAGE,
            ),
        )
        brandFaireInternalClient.productPriceUpdateApiFailureException = catalogsFailure

        assertThatThrownBy { faireBrandPricePusherJobHandler.handle(job) }.isSameAs(catalogsFailure)
        assertThat(TestErrorAppender.takeEntries().map { it.throwable }).containsExactly(catalogsFailure)
    }

    @Test
    fun `reschedule job if the lock is already acquired`() {
        brandsPosTester.togglePushPrices(true)
        val job = buildPricePusherJob(seedSingleOptionFaireProduct())

        jobResultsTracker.trackResultsFor<FaireBrandPricePusherJob>()
        // Set up lock so that it is already acquired, then publishing the job which will fail to acquire the lock
        refreshableGlobalLock.tryAcquire(
            lockName = job.lockName,
            lockDuration = JobLocker.DEFAULT_LOCK_DURATION,
        ) {
            jobPublisher.publish(job)
        }

        val runResults = jobResultsTracker.getJobRunResults<FaireBrandPricePusherJob>()
        assertThat(runResults.single().state).isEqualTo(RunState.NOT_READY)

        // If the lock expires, then the job will run successfully
        refreshableGlobalLock.tryAcquire(
            lockName = job.lockName,
            lockDuration = JobLocker.DEFAULT_LOCK_DURATION,
        ) {
            clock.advance(JobLocker.DEFAULT_LOCK_DURATION.inWholeMinutes + 1L, TimeUnit.MINUTES)
            jobPublisher.publish(job)
        }

        val runResults2 = jobResultsTracker.getJobRunResults<FaireBrandPricePusherJob>()
        assertThat(runResults2[1].state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `handles zero wholesale price by using default percentages`() {
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        // First set up a price on Faire with zero wholesale price
        brandShopifyIntegrationTestHelper.updateFaireProductOptionPrice(
            productToken = faireProduct.token!!.toToken(),
            optionToken = faireProduct.options.single().token!!.toToken(),
            wholesaleCents = 0L,
            retailCents = 10000L, // $100.00
        )

        // Update shopify price to trigger a price push
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        // Should use default percentages (50% WSP, 100% RSP) and calculate prices correctly
        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.single().prices.single()) {
            assertThat(wholesalePrice?.amountCents).isEqualTo(2000L) // 40 * 0.5 = $20.00
            assertThat(retailPrice?.amountCents).isEqualTo(4000L) // 40 * 1.0 = $40.00
        }
    }

    @Test
    fun `handles zero retail price by using default percentages`() {
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        // First set up a price on Faire with zero retail price
        brandShopifyIntegrationTestHelper.updateFaireProductOptionPrice(
            productToken = faireProduct.token!!.toToken(),
            optionToken = faireProduct.options.single().token!!.toToken(),
            wholesaleCents = 5000L, // $50.00
            retailCents = 0L,
        )

        // Update shopify price to trigger a price push
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        // Should use default percentages (50% WSP, 100% RSP) and calculate prices correctly
        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.single().prices.single()) {
            assertThat(wholesalePrice?.amountCents).isEqualTo(2000L) // 40 * 0.5 = $20.00
            assertThat(retailPrice?.amountCents).isEqualTo(4000L) // 40 * 1.0 = $40.00
        }
    }

    @Test
    fun `SOT_ONLY_SYNCING updates SOT price and preserves existing non-SOT Faire price`() {
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()

        // Enable SOT_ONLY_SYNCING (retail is SOT by default since retail_price_percentage = 100%)
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = PRICE_SYNC_SOT_ONLY_SYNCING),
            ),
        )

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        // Set an existing Faire price with a manually-curated wholesale price and replicate to DbFaireBrandProductOptionPrice
        val faireOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val prices = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
                wholesalePrice = FaireMoney(amountCents = 3000L, currency = USD.name), // $30.00 — manually curated, should be preserved
                retailPrice = FaireMoney(amountCents = 5000L, currency = USD.name), // $50.00
            ),
        )
        serviceEventFixture.updateProductOption(faireOptionToken) { it.copy(prices = prices) }

        // Update Shopify retail price to $40.00
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        // Retail (SOT) should be updated to $40.00; wholesale should stay at $30.00
        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.single().prices.single()) {
            assertThat(retailPrice!!.amountCents).isEqualTo(4000L)
            assertThat(wholesalePrice!!.amountCents).isEqualTo(3000L)
        }
    }

    @Test
    fun `SOT_ONLY_SYNCING uses computed price when retail is SOT and margin is below minimum`() {
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()

        // Enable SOT_ONLY_SYNCING (retail is SOT by default since retail_price_percentage = 100%)
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = PRICE_SYNC_SOT_ONLY_SYNCING),
            ),
        )

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        // If retail = $40, wholesale = $35, ratio = 40/35 = 1.14 < 1.25 (MIN)
        val faireOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val prices = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
                wholesalePrice = FaireMoney(amountCents = 3500L, currency = USD.name),
                retailPrice = FaireMoney(amountCents = 5000L, currency = USD.name),
            ),
        )
        serviceEventFixture.updateProductOption(faireOptionToken) { it.copy(prices = prices) }

        // Update Shopify retail price to $40.00 - ratio would be 40/35 = 1.14 < 1.25
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        // Since margin would be below minimum (1.14 < 1.25), wholesale uses computed price from derived margin
        // Derived wholesale percentage from existing Faire prices: 3500/5000 = 70%, so wholesale = $40.00 * 70% = $28.00
        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.single().prices.single()) {
            assertThat(retailPrice!!.amountCents).isEqualTo(4000L)
            assertThat(wholesalePrice!!.amountCents).isEqualTo(2800L)
        }
    }

    @Test
    fun `SOT_ONLY_SYNCING uses computed price when retail is SOT and margin is above maximum`() {
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()

        // Enable SOT_ONLY_SYNCING (retail is SOT by default since retail_price_percentage = 100%)
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = PRICE_SYNC_SOT_ONLY_SYNCING),
            ),
        )

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        // If retail = $40, wholesale = $3, ratio = 40/3 = 13.33 > 10.0 (MAX)
        val faireOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val prices = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
                wholesalePrice = FaireMoney(amountCents = 300L, currency = USD.name),
                retailPrice = FaireMoney(amountCents = 5000L, currency = USD.name),
            ),
        )
        serviceEventFixture.updateProductOption(faireOptionToken) { it.copy(prices = prices) }

        // Update Shopify retail price to $40.00 - ratio would be 40/3 = 13.33 > 10.0
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        // Since margin would be above maximum (13.33 > 10.0), wholesale uses computed price from derived margin
        // Derived wholesale percentage from existing Faire prices: 300/5000 = 6%, so wholesale = $40.00 * 6% = $2.40
        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.single().prices.single()) {
            assertThat(retailPrice!!.amountCents).isEqualTo(4000L)
            assertThat(wholesalePrice!!.amountCents).isEqualTo(240L)
        }
    }

    @Test
    fun `SOT_ONLY_SYNCING uses computed price when wholesale is SOT and margin is below minimum`() {
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()

        // Enable SOT_ONLY_SYNCING with wholesale as SOT
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    priceSyncPreferenceSelection = PRICE_SYNC_SOT_ONLY_SYNCING,
                    retail_price_conversion_setting = PriceConversionSetting(percentage = 200),
                    wholesale_price_conversion_setting = PriceConversionSetting(percentage = 100),
                ),
            ),
        )

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        // If wholesale = $40 (from Shopify), retail = $45, ratio = 45/40 = 1.125 < 1.25 (MIN)
        val faireOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val prices = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
                wholesalePrice = FaireMoney(amountCents = 2000L, currency = USD.name),
                retailPrice = FaireMoney(amountCents = 4500L, currency = USD.name),
            ),
        )
        serviceEventFixture.updateProductOption(faireOptionToken) { it.copy(prices = prices) }

        // Update Shopify wholesale price to $40.00 - ratio would be 45/40 = 1.125 < 1.25
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        // Since margin would be below minimum (1.125 < 1.25), retail uses computed price from derived margin
        // Derived retail percentage from existing Faire prices: 4500/2000 = 225%, so retail = $40.00 * 225% = $90.00
        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.single().prices.single()) {
            assertThat(wholesalePrice!!.amountCents).isEqualTo(4000L)
            assertThat(retailPrice!!.amountCents).isEqualTo(9000L)
        }
    }

    @Test
    fun `SOT_ONLY_SYNCING uses computed price when wholesale is SOT and margin is above maximum`() {
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()

        // Enable SOT_ONLY_SYNCING with wholesale as SOT
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    priceSyncPreferenceSelection = PRICE_SYNC_SOT_ONLY_SYNCING,
                    retail_price_conversion_setting = PriceConversionSetting(percentage = 200),
                    wholesale_price_conversion_setting = PriceConversionSetting(percentage = 100),
                ),
            ),
        )

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        // If wholesale = $40 (from Shopify), retail = $500, ratio = 500/40 = 12.5 > 10.0 (MAX)
        val faireOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val prices = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
                wholesalePrice = FaireMoney(amountCents = 2000L, currency = USD.name), // $20.00
                retailPrice = FaireMoney(amountCents = 50000L, currency = USD.name), // $500.00 - would cause ratio > 10
            ),
        )
        serviceEventFixture.updateProductOption(faireOptionToken) { it.copy(prices = prices) }

        // Update Shopify wholesale price to $40.00 - ratio would be 500/40 = 12.5 > 10.0
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = "40.00",
                            currencyCode = "USD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        // Since margin would be above maximum (12.5 > 10.0), retail uses computed price from derived margin
        // Derived retail percentage from existing Faire prices: 50000/2000 = 2500%, so retail = $40.00 * 2500% = $1000.00
        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.single().prices.single()) {
            assertThat(wholesalePrice!!.amountCents).isEqualTo(4000L)
            assertThat(retailPrice!!.amountCents).isEqualTo(100000L)
        }
    }

    private fun seedSingleOptionFaireProduct(): Product {
        return brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()
    }

    private fun buildPricePusherJob(faireProduct: Product): FaireBrandPricePusherJob {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = faireProduct.options.single().token!!.toToken(),
            )
            FaireBrandPricePusherJob(
                identifierToken = brandsPosTester.brandLinkToken!!,
                faireProductId = dbBrandProductOptionMatch.faire_product_option.product.id,
                optionMatchIds = setOf(dbBrandProductOptionMatch.id),
                preserveMarginOnFaire = false,
            )
        }
    }

    private fun getMatchStatusFromProductOptionToken(productOptionToken: Token<PRODUCT_OPTION>): BrandProductOptionMatchDetails.MatchStatus {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = productOptionToken,
            )
            dbBrandProductOptionMatch.match_status
        }
    }
}

private fun ShopifyProduct.replaceVariantPrices(price: String): ShopifyProduct {
    return this.copy(
        variants = this.variants.map { variant ->
            variant.copy(
                price = price,
            )
        },
    )
}
