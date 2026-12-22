package com.faire.shop_integration.faire.brand.product_match

import com.faire.api.isBadRequest
import com.faire.api.isUnauthorized
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireProductOptionSeed
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherTask
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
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
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class BrandProductOptionMatchActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    @Inject lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `match options for a brand`() {
        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Jalebi Fafda",
                variants = listOf(
                    ShopifyProductVariant(title = "With Sambharo", sku = "sambharo"),
                    ShopifyProductVariant(title = "With Chutney", sku = "chutney"),
                    ShopifyProductVariant(title = "With Chilli", sku = "chilli"),
                ),
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val variations = shopifyProduct.variants
        brandsPosTester.matchSingle(
            faireProduct.options[0].token!!.toToken(),
            variations[1].id!!.toString(),
        )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(pos_product_option?.external_id).isEqualTo(variations[1].id!!.toString())
                assertThat(pos_product_option?.sku).isEqualTo(variations[1].sku)
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(match_source).isEqualTo(BrandMatchSource.MANUAL)
            }
        }
    }

    @Test
    fun `cannot match option not owned by brand`() {
        val brandsPosTester1 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(Token.generate())
            .shopifyStoreId("MY_SHOPIFY_STORE")
            .buildBrandTester()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Test Product",
                variants = listOf(
                    ShopifyProductVariant(title = "Test", sku = "TEST"),
                ),
            ),
        )
        brandsPosTester1.runShopifyProductPullTasks()

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        brandsPosTester1.runFaireBrandPullTasks()

        val variations = shopifyProduct.variants

        brandsPosTester1.unlinkShopifySalesChannel()
        // Create another brand linked to the same Shopify merchant as the first brand
        val brandsPosTester2 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(Token.generate())
            .shopifyStoreId("MY_SHOPIFY_STORE")
            .buildBrandTester()

        assertThatThrownBy {
            brandsPosTester2.matchSingle(
                faireProduct.options[0].token!!.toToken(),
                variations[0].id!!.toString(),
            )
        }.isUnauthorized("Cannot match a product option not owned by brand")
    }

    @Test
    fun `manually setting match state breaks existing matches`() {
        val (faireProductOption, shopifyProductVariant) = initProduct()

        brandsPosTester.matchSingle(faireProductOption.token!!.toToken(), shopifyProductVariant.id.toString())

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option?.external_id).isEqualTo(shopifyProductVariant.id.toString())
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(match_source).isEqualTo(BrandMatchSource.MANUAL)
            }
        }

        brandsPosTester.matchSingle(
            productOptionToken = faireProductOption.token!!.toToken(),
            externalOptionId = shopifyProductVariant.id.toString(),
            matchStatus = ManualMatchStatus.IGNORED,
        )

        // Verify that the link was broken and the match status is set to IGNORED
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option).isNull()
                assertThat(match_status).isEqualTo(MatchStatus.IGNORED)
                assertThat(match_source).isEqualTo(BrandMatchSource.MANUAL)
            }
        }
    }

    @Test
    fun `matches marked as ignored are not automatically matched by sku`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        brandsPosTester.toggleAutomaticSkuMatching(false)

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val faireProductOption = faireProduct.options.single()
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireProductOption.brandCode,
                    ),
                ),
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProductOption.token!!.toToken(),
            externalOptionId = null,
            matchStatus = ManualMatchStatus.IGNORED,
        )

        // Verify that the the match status is set to IGNORED
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option).isNull()
                assertThat(match_status).isEqualTo(MatchStatus.IGNORED)
                assertThat(match_source).isEqualTo(BrandMatchSource.MANUAL)
            }
        }

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Verify that the no link was made by the SKU-matcher for the IGNORED match
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option).isNull()
                assertThat(match_status).isEqualTo(MatchStatus.IGNORED)
                assertThat(match_source).isEqualTo(BrandMatchSource.MANUAL)
            }
        }
    }

    @Test
    fun `match 2 options to 1 variant`() {
        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Jalebi Fafda",
                variants = listOf(
                    ShopifyProductVariant(title = "With Sambharo", sku = "sambharo"),
                    ShopifyProductVariant(title = "With Chutney", sku = "chutney"),
                    ShopifyProductVariant(title = "With Chilli", sku = "chilli"),
                ),
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            options = listOf(
                FaireProductOptionSeed(
                    brandCode = "0",
                    variations = listOf(ProductVariation(name = "Style", value_ = "A")),
                ),
                FaireProductOptionSeed(
                    brandCode = "1",
                    variations = listOf(ProductVariation(name = "Style", value_ = "B")),
                ),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()

        val variations = shopifyProduct.variants
        brandsPosTester.matchSingle(
            faireProduct.options[0].token!!.toToken(),
            variations[1].id!!.toString(),
        )
        brandsPosTester.matchSingle(
            faireProduct.options[1].token!!.toToken(),
            variations[1].id!!.toString(),
        )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            for (match in session.createYawnCriteria(DbBrandProductOptionMatchTable).list()) {
                assertThat(match.pos_product_option?.external_id).isEqualTo(variations[1].id!!.toString())
                assertThat(match.pos_product_option?.sku).isEqualTo(variations[1].sku)
                assertThat(match.match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(match.match_source).isEqualTo(BrandMatchSource.MANUAL)
            }
        }
    }

    private fun disableAutoCreation() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `manual match to a variant already matched to another Faire product is rejected`() {
        disableAutoCreation()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Struzzo",
                variants = listOf(ShopifyProductVariant(title = "Ara", sku = "struzzo-ara")),
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val firstFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val secondFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val shopifyVariantId = shopifyProduct.variants.single().id!!.toString()
        val firstOptionToken = firstFaireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val secondOptionToken = secondFaireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        brandsPosTester.matchSingle(firstOptionToken, shopifyVariantId)

        assertThatThrownBy {
            brandsPosTester.matchSingle(secondOptionToken, shopifyVariantId)
        }
            .isBadRequest(
                message = "Shopify variant $shopifyVariantId is already linked to option " +
                    "\"${firstFaireProduct.options.single().name}\" of Faire product " +
                    "\"${firstFaireProduct.name}\". " +
                    "Unlink it from that product before linking it to this one.",
                field = "pos_option_external_id",
                entityToken = firstFaireProduct.token!!.toToken<PRODUCT>(),
            )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val matches = session.createYawnCriteria(DbBrandProductOptionMatchTable).list()
                .associateBy { it.faireProductOptionToken }
            assertThat(matches.getValue(firstOptionToken).match_status).isEqualTo(MatchStatus.MATCHED)
            assertThat(matches[secondOptionToken]?.match_status ?: MatchStatus.UNMATCHED)
                .isEqualTo(MatchStatus.UNMATCHED)
        }
    }

    @Test
    fun `moving variants between Faire products in one request is allowed regardless of order`() {
        disableAutoCreation()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Struzzo",
                variants = listOf(
                    ShopifyProductVariant(title = "Ara", sku = "struzzo-ara"),
                    ShopifyProductVariant(title = "Rosa", sku = "struzzo-rosa"),
                ),
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val firstFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val secondFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val firstOptionToken = firstFaireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val secondOptionToken = secondFaireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val firstVariantId = shopifyProduct.variants[0].id!!.toString()
        val secondVariantId = shopifyProduct.variants[1].id!!.toString()
        brandsPosTester.matchSingle(firstOptionToken, firstVariantId)
        brandsPosTester.matchSingle(secondOptionToken, secondVariantId)

        brandsPosTester.matchMultiple(
            listOf(secondOptionToken to firstVariantId, firstOptionToken to secondVariantId),
        )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val matches = session.createYawnCriteria(DbBrandProductOptionMatchTable).list()
                .associate { it.faireProductOptionToken to it.pos_product_option?.external_id }
            assertThat(matches).containsEntry(secondOptionToken, firstVariantId)
            assertThat(matches).containsEntry(firstOptionToken, secondVariantId)
        }
    }

    @Test
    fun `batch linking two Faire products to the same variant is rejected`() {
        disableAutoCreation()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Struzzo",
                variants = listOf(ShopifyProductVariant(title = "Ara", sku = "struzzo-ara")),
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val firstFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val secondFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val variantId = shopifyProduct.variants.single().id!!.toString()
        val optionTokens = listOf(firstFaireProduct, secondFaireProduct)
            .map { it.options.single().token!!.toToken<PRODUCT_OPTION>() }

        assertThatThrownBy { brandsPosTester.matchMultiple(optionTokens.map { it to variantId }) }
            .isBadRequest(
                message = "Shopify variant $variantId is already linked to option " +
                    "\"${secondFaireProduct.options.single().name}\" of Faire " +
                    "product \"${secondFaireProduct.name}\". " +
                    "Unlink it from that product before linking it to this one.",
                field = "pos_option_external_id",
                entityToken = secondFaireProduct.token!!.toToken<PRODUCT>(),
            )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            assertThat(session.createYawnCriteria(DbBrandProductOptionMatchTable).list().map { it.match_status })
                .doesNotContain(MatchStatus.MATCHED)
        }
    }

    @Test
    fun `manual match to a variant not matched to another Faire product is allowed`() {
        disableAutoCreation()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Struzzo",
                variants = listOf(
                    ShopifyProductVariant(title = "Ara", sku = "struzzo-ara"),
                    ShopifyProductVariant(title = "Rosa", sku = "struzzo-rosa"),
                ),
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val firstFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val secondFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val variants = shopifyProduct.variants
        brandsPosTester.matchSingle(firstFaireProduct.options.single().token!!.toToken(), variants[0].id!!.toString())
        brandsPosTester.matchSingle(secondFaireProduct.options.single().token!!.toToken(), variants[1].id!!.toString())

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val matches = session.createYawnCriteria(DbBrandProductOptionMatchTable).list()
            assertThat(matches).hasSize(2)
            assertThat(matches.map { it.match_status }).containsOnly(MatchStatus.MATCHED)
            assertThat(matches.map { it.pos_product_option?.external_id })
                .containsExactlyInAnyOrder(variants[0].id!!.toString(), variants[1].id!!.toString())
        }
    }

    @Test
    fun `matching options does not retry converting ineligible orders`() {
        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Jalebi Fafda",
                variants = listOf(
                    ShopifyProductVariant(title = "With Sambharo", sku = "sambharo"),
                ),
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)

        // Create order with unmatched item and BEFORE turning on sync
        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireProduct.options[0].token!!,
                        productToken = faireProduct.token,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()

        // Try pushing the order with unmatched item
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.togglePushOrderSetting(true)

        // Assert the order is not attempted convert or push.
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrderMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                brandOrderToken = faireOrder.token!!.toToken(),
            )!!
            with(dbOrderMatch) {
                assertThat(pos_order).isNull()
                assertThat(sync_state).isEqualTo(DbFaireBrandOrderMatch.SyncState.START)
            }
        }

        val shopifyVariant = shopifyProduct.variants.single()
        val faireProductOption = faireProduct.options.single()
        // Matching the item should trigger an attempt to convert the order
        brandsPosTester.matchSingle(faireProductOption.token!!.toToken(), shopifyVariant.id!!.toString())

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(pos_product_option?.external_id).isEqualTo(shopifyVariant.id!!.toString())
                assertThat(pos_product_option?.sku).isEqualTo(shopifyVariant.sku)
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(match_source).isEqualTo(BrandMatchSource.MANUAL)
            }

            // Blocked order match should not be retries for conversion -- should still be in START state
            val dbOrderMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                brandOrderToken = faireOrder.token!!.toToken(),
            )!!
            with(dbOrderMatch) {
                assertThat(pos_order).isNull()
                assertThat(sync_state).isEqualTo(DbFaireBrandOrderMatch.SyncState.START)
            }
        }
    }

    @Test
    fun `manually matching options pushes inventory counts to Faire`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        brandsPosTester.toggleInventorySyncSetting(true)

        val location = shopifyClient.addLocation("default")
        val shopifyProduct = shopifyClient.addProduct()
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyProduct.variants.first().inventoryItemId!!,
            available = 100L,
            locationId = location.id!!,
        )
        brandsPosTester.runShopifyProductPullTasks()
        taskRunner.runTask<ShopifyInventoryLevelPullerTask>()
        taskRunner.runTask<FaireBrandInventoryPusherTask>()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandsPosTester.brandToken)).isEmpty()
        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)).isEmpty()

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.first().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.first().id.toString(),
        )

        val syncedProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(syncedProduct.options.single().availableQuantity).isEqualTo(100L)
    }

    @Test
    fun `manually matching options pushes prices to Faire`() {
        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1))

        brandsPosTester.runShopifyProductPullTasks()

        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)).isEmpty()

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        clock.advance(1, TimeUnit.DAYS)

        val unsyncedProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        with(unsyncedProduct.options.single().prices.single()) {
            assertThat(retailPrice).isEqualTo(FaireMoney(amountCents = 4000, currency = "USD"))
            assertThat(wholesalePrice).isEqualTo(FaireMoney(amountCents = 2000, currency = "USD"))
        }

        // Advance integrationOnboardingStage to PREFERENCES_SAVED
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = true),
            ),
        )

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.first().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.first().id.toString(),
        )

        val syncedProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        with(syncedProduct.options.single().prices.single()) {
            assertThat(retailPrice).isEqualTo(FaireMoney(amountCents = 1000, currency = "USD"))
            assertThat(wholesalePrice).isEqualTo(FaireMoney(amountCents = 500, currency = "USD"))
        }
    }

    @Test
    fun `manually matching options pushes product content to Faire`() {
        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1))
        brandsPosTester.runShopifyProductPullTasks()
        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)).isEmpty()

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            name = "My product name",
        )
        brandsPosTester.runFaireBrandPullTasks()

        clock.advance(1, TimeUnit.DAYS)

        val unsyncedProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(unsyncedProduct.name).startsWith("My product name")
        assertThat(unsyncedProduct.description).isEqualTo("Some Description")
        assertThat(unsyncedProduct.images).isEmpty()

        val updatedProductTitle = "Updated Product Title"
        val updatedProductDescription = "Updated product description"
        val updatedImageSrc = "https://example.com/updated-image.jpg"
        shopifyClient.updateProduct(
            shopifyProduct.copy(
                title = updatedProductTitle,
                bodyHtml = updatedProductDescription,
                images = listOf(
                    shopifyProduct.images.first().copy(src = updatedImageSrc),
                ),
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        // Advance integrationOnboardingStage to PREFERENCES_SAVED and enable content sync
        brandsPosTester.enableAllContentSyncFields()

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.first().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.first().id.toString(),
        )

        val syncedProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        with(syncedProduct) {
            assertThat(name).isEqualTo(updatedProductTitle)
            assertThat(description).isEqualTo(updatedProductDescription)
            assertThat(images).hasSize(1)
            assertThat(images.single().url).isEqualTo(updatedImageSrc)
        }
    }

    @Test
    fun `match_state should change from UNMATCHED to MATCHED after matching`() {
        val (faireProductOption, shopifyProductVariant) = initProduct()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
        }

        brandsPosTester.matchSingle(faireProductOption.token!!.toToken(), shopifyProductVariant.id.toString())

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.MATCHED)
        }
    }

    @Test
    fun `match_state should change from MATCHED to UNMATCHED to MATCHED`() {
        val shopifyProduct = shopifyClient.addProduct()
        val shopifyProductVariant = shopifyProduct.variants.single()
        val secondShopifyProduct = shopifyClient.addProduct()
        val (faireProductOption, _) = initProduct()

        transactor.callPrimaryReadOnly { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
        }

        brandsPosTester.matchSingle(faireProductOption.token!!.toToken(), shopifyProductVariant.id.toString())

        transactor.callPrimaryReadOnly { session ->
            with(getOnlyDbBrandProductOptionMatch(session)) {
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(pos_product_option!!.external_id.toLong()).isEqualTo(shopifyProductVariant.id)
            }
        }

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) { shopifyClient.unlistProduct(shopifyProduct.id!!) }

        transactor.callPrimaryReadOnly { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
        }

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) { shopifyClient.listProduct(shopifyProduct.id!!) }

        val secondShopifyProductVariant = secondShopifyProduct.variants.single()

        brandsPosTester.matchSingle(faireProductOption.token!!.toToken(), secondShopifyProductVariant.id.toString())

        transactor.callPrimaryReadOnly { session ->
            with(getOnlyDbBrandProductOptionMatch(session)) {
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(pos_product_option!!.external_id.toLong()).isEqualTo(secondShopifyProductVariant.id)
            }
        }
    }

    @Test
    fun `match_state should change from MATCHED to DELETED_FROM_FAIRE after lifecycle_state is set`() {
        initProductAndMatch()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.MATCHED)
            dbProductOptionMatch.faire_product_option.lifecycle_state2 = Product.LifecycleState.SOFT_DELETED
            dbProductOptionMatch.recomputeMatchStatus()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
        }
    }

    @Test
    fun `match_state should change from DELETED_FROM_FAIRE to IGNORED after manual set`() {
        val (faireProductOption, shopifyProductVariant) = initProductAndMatch()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.MATCHED)
            dbProductOptionMatch.faire_product_option.lifecycle_state2 = Product.LifecycleState.SOFT_DELETED
            dbProductOptionMatch.recomputeMatchStatus()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
        }

        brandsPosTester.matchSingle(
            productOptionToken = faireProductOption.token!!.toToken(),
            externalOptionId = shopifyProductVariant.id.toString(),
            matchStatus = ManualMatchStatus.IGNORED,
        )

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.IGNORED)
        }
    }

    @Test
    fun `match_state should change from IGNORED to DELETED after after lifecycle_state is set`() {
        initProductAndMatchIgnored()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.IGNORED)
            dbProductOptionMatch.faire_product_option.lifecycle_state2 = Product.LifecycleState.SOFT_DELETED
            dbProductOptionMatch.recomputeMatchStatus()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.DELETED)
        }
    }

    @Test
    fun `match_state should change from DELETED to UNMATCHED after recomputed`() {
        initProduct()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            dbProductOptionMatch.faire_product_option.lifecycle_state2 = Product.LifecycleState.SOFT_DELETED
            dbProductOptionMatch.recomputeMatchStatus()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.DELETED)
            dbProductOptionMatch.faire_product_option.lifecycle_state2 = Product.LifecycleState.UNPUBLISHED
            dbProductOptionMatch.recomputeMatchStatus()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
        }
    }

    @Test
    fun `match_state should change from IGNORED to DELETED_FROM_FAIRE after recomputed`() {
        initProductAndMatch()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            dbProductOptionMatch.ignoreMatch()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.IGNORED)
            dbProductOptionMatch.faire_product_option.lifecycle_state2 = Product.LifecycleState.SOFT_DELETED
            dbProductOptionMatch.recomputeMatchStatus()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
        }
    }

    @Test
    fun `match_state should change from IGNORED to UNMATCHED after recomputed`() {
        initProductAndMatchIgnored()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.IGNORED)
            dbProductOptionMatch.unIgnoreMatch()
            dbProductOptionMatch.recomputeMatchStatus()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
        }
    }

    @Test
    fun `match_state should change from IGNORED to IGNORED after recomputed`() {
        initProductAndMatchIgnored()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.IGNORED)
            dbProductOptionMatch.recomputeMatchStatus()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.IGNORED)
        }
    }

    @Test
    fun `match_state should change from UNMATCHED to UNMATCHED after matching`() {
        initProduct()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = getOnlyDbBrandProductOptionMatch(session)
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
            dbProductOptionMatch.recomputeMatchStatus()
            assertThat(dbProductOptionMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
        }
    }

    private fun getOnlyDbBrandProductOptionMatch(session: ReadSession): DbBrandProductOptionMatch {
        return session.withoutIndexChecking { createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!! }
    }

    private fun initProductAndMatchIgnored() {
        val (faireProductOption, shopifyProductVariant) = initProduct()
        brandsPosTester.matchSingle(
            productOptionToken = faireProductOption.token!!.toToken(),
            externalOptionId = shopifyProductVariant.id.toString(),
            matchStatus = ManualMatchStatus.IGNORED,
        )
    }

    private fun initProductAndMatch(): Pair<ProductOption, ShopifyProductVariant> {
        val (faireProductOption, shopifyProductVariant) = initProduct()
        brandsPosTester.matchSingle(faireProductOption.token!!.toToken(), shopifyProductVariant.id.toString())
        return Pair(faireProductOption, shopifyProductVariant)
    }

    private fun initProduct(): Pair<ProductOption, ShopifyProductVariant> {
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val faireProductOption = faireProduct.options.single()
        val shopifyProduct = shopifyClient.addProduct()
        val shopifyProductVariant = shopifyProduct.variants.single()

        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()
        return Pair(faireProductOption, shopifyProductVariant)
    }
}
