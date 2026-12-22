package com.faire.shop_integration.faire.brand.product_match

import com.faire.catalogs.products.deleteProduct
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.UNMATCHED
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.events.PosProductOptionPriceChangedEventJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Integration tests for general product matching behavior that's not tied to any specific matching approach.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class ProductMatchingTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        posLinkId = brandsPosTester.posLinkId!!
        brandLinkId = brandsPosTester.getBrandLinkId()
    }

    @Test
    fun `product option matches persist when the Faire product option is deleted`() {
        val (shopifyProduct, faireProduct) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        val faireProductOption = faireProduct.options.single()

        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()

        // Verify that the link was not broken since existing orders need a link to sync to the POS
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option?.external_id).isEqualTo(shopifyProduct.variants.single().id.toString())
                assertThat(brand_link.id).isEqualTo(brandLinkId)
                assertThat(match_status).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
                assertThat(match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_IMPORT)
            }
        }
    }

    @Test
    fun `product option matches persist when the Shopify product is deleted`() {
        val (shopifyProduct, faireProduct) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        val faireProductOption = faireProduct.options.single()

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, shopifyProduct.id!!)
        }

        // since the item no longer exists in the POS, verify the link exists but is broken
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option).isNotNull()
                assertThat(pos_product_option!!.deleted).isTrue()
                assertThat(brand_link.id).isEqualTo(brandLinkId)
                assertThat(match_status).isEqualTo(UNMATCHED)
                assertThat(match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_IMPORT)
            }
        }
    }

    @Test
    fun `product option matches persist when both sides are deleted`() {
        val (shopifyProduct, faireProduct) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        val faireProductOption = faireProduct.options.single()

        clock.advance(1, TimeUnit.DAYS)
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )
        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, shopifyProduct.id!!)

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()

        // Verify that the match persisted in the DELETED state
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option).isNotNull()
                assertThat(pos_product_option!!.deleted).isTrue()
                assertThat(brand_link.id).isEqualTo(brandLinkId)
                assertThat(match_status).isEqualTo(MatchStatus.DELETED)
                assertThat(match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_IMPORT)
            }
        }
    }

    @Test
    fun `toggling on automatic product matching triggers matching`() {
        brandsPosTester.toggleAutomaticProductMatching(false)
        brandsPosTester.unlinkShopifySalesChannel()

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val faireProductOption = faireProduct.options.single()
        val shopifyProductOptionExternalId = shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireProductOption.brandCode,
                    ),
                ),
            ),
        ).variants.single().id

        clock.advance(1, TimeUnit.DAYS)

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandsPosTester.brandToken,
            brandsPosTester.posMerchantId,
        )

        var searchResponse = brandsPosTester.searchProductOptionMatches()
        with(searchResponse.matches.single()) {
            assertThat(match?.product_option_token).isEqualTo(faireProductOption.token)
            assertThat(pos_product_option).isNull()
        }

        // Toggling ON automatic SKU-matching should trigger the SKU-matcher to run
        brandsPosTester.toggleAutomaticProductMatching(true)

        searchResponse = brandsPosTester.searchProductOptionMatches()
        with(searchResponse.matches.single()) {
            assertThat(match?.product_option_token).isEqualTo(faireProductOption.token)
            assertThat(pos_product_option?.pos_product_option_external_id).isEqualTo(
                shopifyProductOptionExternalId.toString(),
            )
        }
    }

    @Test
    fun `undeleting product option should trigger a rematch if possible`() {
        val (shopifyProduct, _) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        val shopifyProductId = shopifyProduct.id!!

        clock.advance(1, TimeUnit.DAYS)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) { shopifyClient.unlistProduct(shopifyProductId) }

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbPosProductOptionMatch = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId).single()
            assertThat(dbPosProductOptionMatch.match_status).isEqualTo(UNMATCHED)
        }

        clock.advance(1, TimeUnit.DAYS)

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<PosProductOptionPriceChangedEventJob>()

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) { shopifyClient.listProduct(shopifyProductId) }

        val dbPosProductOptionId = transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbPosProductOptionMatch = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId).single()
            assertThat(dbPosProductOptionMatch.match_status).isEqualTo(MATCHED)

            dbPosProductOptionMatch.pos_product_option!!.id
        }

        // A rematch should trigger a push inventory job and a price changed event job
        val pushInventoryJob = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>().single()

        // The entity resolution will trigger a price change event job and ShopifyPosEntityUpdater also do the same
        // For the SkuMatcher the event listener is synchronous
        val pushPricesJob = jobPublisher.takePublishedJobs<PosProductOptionPriceChangedEventJob>().first()
        with(pushInventoryJob) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(posProductOptionIds).containsExactly(dbPosProductOptionId)
            assertThat(triggeredBy).isEqualTo(InventoryPushType.PRODUCT_MATCH)
        }
        with(pushPricesJob) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.posLinkToken)
            assertThat(optionIds).containsExactly(dbPosProductOptionId)
        }
    }

    @Test
    fun `relisting product matches it with previously matched product`() {
        brandsPosTester.toggleInventorySyncSetting(true)
        brandsPosTester.togglePushPrices(true)

        val shopifyLocation = shopifyClient.addLocation("default")
        val (shopifyProduct, faireProduct) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        val shopifyProductId = shopifyProduct.id!!

        fun assertStateOfFaireProduct(
            expectedInventoryCount: Long,
            expectedMatchStatus: MatchStatus,
            expectedRetailPriceAmountMinor: Long,
        ) {
            transactor.callPrimaryReadOnly { session ->
                val dbPosProductOptionMatch = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId).single()
                val inventoryCount = brandFaireInternalClient.getAllAvailableInventoryCounts(brandsPosTester.brandToken)
                    .getValue(dbPosProductOptionMatch.faire_product_option.token.id)
                assertThat(inventoryCount).isEqualTo(expectedInventoryCount)
                assertThat(dbPosProductOptionMatch.match_status).isEqualTo(expectedMatchStatus)
                assertThat(dbPosProductOptionMatch.faire_product_option.token).isEqualTo(
                    faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>(),
                )
            }
            assertThat(
                brandFaireInternalClient.getAllProducts(
                    brandsPosTester.brandToken.id,
                ).single().options.single().prices.single().retailPrice!!.amountCents,
            ).isEqualTo(expectedRetailPriceAmountMinor)
        }

        clock.advance(1, TimeUnit.DAYS)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.setInventoryLevel(
                inventoryItemId = shopifyProduct.variants[0].inventoryItemId!!,
                available = 10,
                locationId = shopifyLocation.id!!,
            )
        }

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(
                            presentmentPrices = listOf(
                                ShopifyProductVariant.PresentmentPrice(
                                    price = ShopifyProductVariant.PresentmentPrice.Price(
                                        currencyCode = "USD",
                                        amount = "12.50",
                                    ),
                                ),
                            ),
                        )
                    },
                ),
            )
        }

        assertStateOfFaireProduct(
            expectedInventoryCount = 10,
            expectedMatchStatus = MATCHED,
            expectedRetailPriceAmountMinor = 12_50,
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) { shopifyClient.unlistProduct(shopifyProductId) }

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.setInventoryLevel(
                inventoryItemId = shopifyProduct.variants[0].inventoryItemId!!,
                available = 15,
                locationId = shopifyLocation.id!!,
            )
        }

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(
                            presentmentPrices = listOf(
                                ShopifyProductVariant.PresentmentPrice(
                                    price = ShopifyProductVariant.PresentmentPrice.Price(
                                        currencyCode = "USD",
                                        amount = "20.00",
                                    ),
                                ),
                            ),
                        )
                    },
                ),
                relistProduct = false,
            )
        }

        assertStateOfFaireProduct(
            expectedInventoryCount = 10,
            expectedMatchStatus = UNMATCHED,
            expectedRetailPriceAmountMinor = 12_50,
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) { shopifyClient.listProduct(shopifyProductId) }

        assertStateOfFaireProduct(
            expectedInventoryCount = 15,
            expectedMatchStatus = MATCHED,
            expectedRetailPriceAmountMinor = 20_00,
        )
    }
}
