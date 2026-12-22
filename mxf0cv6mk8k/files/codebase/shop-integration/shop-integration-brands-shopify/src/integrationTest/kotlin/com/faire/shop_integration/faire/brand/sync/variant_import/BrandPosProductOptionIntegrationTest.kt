package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.shopify.ShopifyProduct
import com.faire.retailers.internal_service.InternalProduct
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.DELETED_FROM_FAIRE
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.addVariants
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.test.RunJobs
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

/**
 * Integration test for importing POS product options into Faire.
 *
 * This is intended to test only the "happy path" of importing new POS product options into Faire, more detailed tests
 * exists for the individual components of this process.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionIntegrationTest {
    @MiskTestModule
    internal val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>

    private lateinit var brandToken: Token<TokenType.BRAND>

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkToken = brandsPosTester.brandLinkToken!!
        brandToken = brandsPosTester.brandToken
    }

    @Test
    @RunJobs
    fun `should import new pos product options when a new option is added to the POS product`() {
        // Create a POS product with one matched option and one unmatched option
        val posProduct = createPosProduct()

        // Verify initial state - only one option should exist in Faire product
        val initialFaireProduct = getFaireProduct()
        assertThat(initialFaireProduct.options).hasSize(1)

        // add a new option to the POS product
        val updatedPosProduct = addNewPosProductOptionToPosProduct(posProduct)
        val newPosProductOptionExternalId = updatedPosProduct.variants.last().id!!
        val newPosProductOptionId = getPosProductOptionId(newPosProductOptionExternalId)

        // Verify the new option was imported to Faire
        val updatedFaireProduct = getFaireProduct()
        assertThat(updatedFaireProduct.options).hasSize(2)

        // Verify the unmatched option was actually imported
        assertThat(hasPosProductOptionBeenImportedToFaire(newPosProductOptionId)).isTrue()
    }

    @Test
    @RunJobs
    fun `should import new pos product options that couldn't be automatically matched to existing options on Faire`() {
        val (_, faireProduct) = createProductPairAutomaticallyMatched(unmatchedOptionCount = 1)

        assertThat(faireProduct.options).hasSize(2)

        val existingFaireProductOptionToken = faireProduct.options
            .single { !it.name!!.startsWith("Not Automatically Matched") }
            .token!!.toToken<PRODUCT_OPTION>()
        val importedFaireProductOptionToken = faireProduct.options
            .single { it.name!!.startsWith("Not Automatically Matched") }
            .token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductOptionMatch1 = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = existingFaireProductOptionToken,
            )

            assertThat(dbBrandProductOptionMatch1.isMatched()).isTrue()
            assertThat(dbBrandProductOptionMatch1.match_source).isNotEqualTo(AUTOMATIC_BY_OPTION_IMPORT) // auto-matched option

            val dbBrandProductOptionMatch2 = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = importedFaireProductOptionToken,
            )

            assertThat(dbBrandProductOptionMatch2.isMatched()).isTrue()
            assertThat(dbBrandProductOptionMatch2.match_source).isEqualTo(AUTOMATIC_BY_OPTION_IMPORT)
        }
    }

    @Test
    @RunJobs
    fun `when a pos option is unmatched and the corresponding variant is updated on shopify, the option is not re-imported`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 2,
        )

        val shopifyProduct = testProducts.shopifyProducts.single().copy(
            status = ShopifyProduct.Status.active,
            title = "Product with 2 variants",
        )

        shopifyClient.updateProduct(
            shopifyProduct.copy(
                variants = shopifyProduct.variants.map { variant ->
                    variant.copy(price = "65.00")
                },
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runShopifyProductPullTasks()

        // linked - prices synced onto Faire
        with(brandFaireInternalClient.getAllProducts(brandToken.id).single()) {
            assertThat(options).hasSize(2)
            assertThat(options[0].prices.single().retailPrice!!.amountCents).isEqualTo(6500L)
            assertThat(options[1].prices.single().retailPrice!!.amountCents).isEqualTo(6500L)
        }

        // delete product option on faire. use fake brand client to delete option
        val faireProduct = testProducts.faireProducts.single()
        serviceEventFixture.updateProductOption(faireProduct.options.first().token!!.toToken()) { event ->
            event.copy(lifecycleState = SOFT_DELETED, state = DELETED)
        }
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val optionMatchStatuses = BrandProductOptionMatchQueries.findByBrandLinkId(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
            ).map { it.match_status }

            assertThat(optionMatchStatuses).containsExactlyInAnyOrder(
                DELETED_FROM_FAIRE,
                MATCHED,
            )
        }

        // update any would-be synced property on shopify like variant price
        shopifyClient.updateProduct(
            shopifyProduct.copy(
                variants = shopifyProduct.variants.map { it.copy(price = "100.00") },
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runShopifyProductPullTasks()

        // TODO: add assertions to the faire options' lifecycleStates
        // Yikai: there's a problem with the FakeBrandFaireInternalClient where the faire
        // product options' lifecycleStates would all reset to PUBLISHED
        // we know it's a bug in the client because dbPosProductOptions.lifecycleState2 is showing the correct values
        // Ticket: https://fairewholesale.atlassian.net/browse/FD-289844

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.findByBrandLinkId(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
            )

            assertThat(dbBrandProductOptionMatch.map { it.match_status }).containsExactlyInAnyOrder(
                DELETED_FROM_FAIRE,
                MATCHED,
            )

            assertThat(dbBrandProductOptionMatch.map { it.match_source }).doesNotContain(
                AUTOMATIC_BY_OPTION_IMPORT,
            )
        }
    }

    private fun createPosProduct(): ShopifyProduct {
        val shopifyProductRequest = TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 1)
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            brandsPosTester.getShopifyClient().createProduct(shopifyProductRequest).product!!
        }

        return shopifyProduct
    }

    private fun createProductPairAutomaticallyMatched(unmatchedOptionCount: Int): Pair<ShopifyProduct, InternalProduct> {
        val faireProduct = createFaireProductWithSku(sku = "COMMON_SKU")
        var shopifyProduct = brandsPosTester.getShopifyClient().addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    TestShopifyProducts.buildValidShopifyProductVariant(
                        productId = 1L,
                        index = 0L,
                        option1Value = "Automatically Matched Option",
                        sku = faireProduct.options.single().brandCode,
                    ),
                ),
            ),
        )

        repeat(unmatchedOptionCount) { i ->
            shopifyProduct = brandsPosTester.getShopifyClient().updateProduct(
                shopifyProduct.addVariants(
                    listOf(
                        TestShopifyProducts.buildValidShopifyProductVariant(
                            productId = shopifyProduct.id!!,
                            index = i + 1L,
                            option1Value = "Not Automatically Matched Option $i",
                        ),
                    ),
                ),
            )
        }
        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()

        return Pair(shopifyProduct, getFaireProduct())
    }

    private fun addNewPosProductOptionToPosProduct(shopifyProduct: ShopifyProduct): ShopifyProduct {
        return shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            val newVariantIndex = shopifyProduct.variants.size + 1L
            val newVariant = TestShopifyProducts.buildValidShopifyProductVariant(
                productId = shopifyProduct.id!!,
                index = newVariantIndex,
                option1Value = "New Option ${shopifyProduct.id} - $newVariantIndex",
            )

            brandsPosTester.getShopifyClient().updateProduct(
                product = shopifyProduct.addVariants(listOf(newVariant)),
            )
        }
    }

    private fun hasPosProductOptionBeenImportedToFaire(posProductOptionId: Id<DbPosProductOption>): Boolean {
        val posProductOptionName = transactor.callPrimaryReadOnly { session ->
            session.load(posProductOptionId).name
        }

        return getFaireProduct().options.any { it.name == posProductOptionName }
    }

    private fun getPosProductOptionId(posProductOptionExternalId: Long): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = posProductOptionExternalId.toString(),
            ).id
        }
    }

    private fun getFaireProduct(): InternalProduct {
        return brandFaireInternalClient.getAllProducts(requestedBrandToken = brandToken.id).single()
    }

    private fun createFaireProductWithSku(sku: String): Product {
        return productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = sku,
            ) { lifecycleState = UNPUBLISHED }
            .build(brandsPosTester.brandToken)
    }
}
