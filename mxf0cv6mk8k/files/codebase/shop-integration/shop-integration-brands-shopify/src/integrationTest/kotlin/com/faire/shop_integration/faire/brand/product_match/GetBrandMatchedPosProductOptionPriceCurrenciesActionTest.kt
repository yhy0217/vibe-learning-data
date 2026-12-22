package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.shop_integration.GetBrandMatchedPosProductOptionPriceCurrenciesResponse
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class GetBrandMatchedPosProductOptionPriceCurrenciesActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        shopifyClient.shopCurrency = CurrencyUnit.USD.name
        jobPublisher.publish(
            ShopifyLocationPullerJob(
                identifierToken = brandsPosTester.posLinkToken!!,
                syncAll = false,
            ),
        )
    }

    @Test
    fun `maps product option tokens to the distinct currencies of the prices that exist for the option`() {
        val shopifyProductUsdCad = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        option1 = "Option 1",
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "USD", amount = "1")),
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "CAD", amount = "2")),
                        ),
                    ),
                ),
            ),
        ).product!!
        val shopifyProductUsdCzk = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        option1 = "Option 1",
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "USD", amount = "1")),
                            // CZK is unsupported
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "CZK", amount = "5")),
                        ),
                    ),
                ),
            ),
        ).product!!
        jobPublisher.publish(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))

        val faireProductUsdCad = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        val faireProductUsdCzk = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProductUsdCad.options.single().token!!.toToken(),
            externalOptionId = shopifyProductUsdCad.variants.single().id!!.toString(),

            releaseConflictingMatches = true,
        )
        brandsPosTester.matchSingle(
            productOptionToken = faireProductUsdCzk.options.single().token!!.toToken(),
            externalOptionId = shopifyProductUsdCzk.variants.single().id!!.toString(),

            releaseConflictingMatches = true,
        )

        val response = brandsPosTester.getBrandMatchedPosProductOptionPriceCurrencies(
            faireProductOptionTokens = listOf(faireProductUsdCad, faireProductUsdCzk)
                .map { faireProduct -> faireProduct.options.map { it.token!! } }.flatten(),
        )

        with(response.matchedCurrencies) {
            assertThat(this).hasSize(2)
            assertThat(this.getValue(faireProductUsdCad.options.single().token!!).currencies).containsExactlyInAnyOrder(
                "USD",
                "CAD",
            )
            assertThat(this.getValue(faireProductUsdCzk.options.single().token!!).currencies).containsExactly("USD")
        }
    }

    @Test
    fun `should not include options that were not matched`() {
        val shopifyProduct = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        option1 = "Option 1",
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "USD", amount = "1")),
                        ),
                    ),
                    ShopifyProductVariant(
                        option1 = "Option 2",
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "EUR", amount = "2")),
                        ),
                    ),
                ),
            ),
        ).product!!
        jobPublisher.publish(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))

        val faireProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.single {
                it.presentmentPrices.single().price!!.currencyCode == "USD"
            }.id!!.toString(),

            releaseConflictingMatches = true,
        )

        val faireProductOptionToken = faireProduct.options.single().token!!

        val response = brandsPosTester.getBrandMatchedPosProductOptionPriceCurrencies(
            faireProductOptionTokens = listOf(faireProductOptionToken),
        )

        assertThat(response.matchedCurrencies).isEqualTo(
            mapOf(
                faireProductOptionToken to GetBrandMatchedPosProductOptionPriceCurrenciesResponse.Currencies(
                    currencies = listOf("USD"),
                ),
            ),
        )
    }

    /**
     * This scenario happens when a brand sets a product option price for an specific Market on shopify and then removes
     * the price for that market. When the market-specific price is created we'll sync it to Faire, but when it's removed
     * we won't remove the price from Faire but will stop returning the currency on this endpoint which allows the brand
     * to update the price on Faire manually.
     */
    @Test
    fun `should not include currencies from deleted product option prices`() {
        val shopifyProductUsdCad = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        option1 = "Option 1",
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "USD", amount = "1")),
                            // market-specific price
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "CAD", amount = "2")),
                        ),
                    ),
                ),
            ),
        ).product!!
        jobPublisher.publish(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))

        val faireProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProductUsdCad.variants.single().id!!.toString(),

            releaseConflictingMatches = true,
        )

        val faireProductOptionToken = faireProduct.options.single().token!!

        val response = brandsPosTester.getBrandMatchedPosProductOptionPriceCurrencies(
            faireProductOptionTokens = listOf(faireProductOptionToken),
        )

        with(response.matchedCurrencies) {
            assertThat(keys.single()).isEqualTo(faireProductOptionToken)
            assertThat(getValue(faireProductOptionToken).currencies).containsExactlyInAnyOrder("USD", "CAD")
        }

        // Remove the market-specific price
        shopifyClient.updateProduct(
            shopifyProductUsdCad.copy(
                variants = shopifyProductUsdCad.variants.map {
                    it.copy(presentmentPrices = it.presentmentPrices.filter { price -> price.price!!.currencyCode != "CAD" })
                },
            ),
        )
        jobPublisher.publish(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))

        val response2 = brandsPosTester.getBrandMatchedPosProductOptionPriceCurrencies(
            faireProductOptionTokens = listOf(faireProductOptionToken),
        )

        with(response2.matchedCurrencies) {
            assertThat(keys.single()).isEqualTo(faireProductOptionToken)
            assertThat(getValue(faireProductOptionToken).currencies.single()).isEqualTo("USD") // CAD is removed
        }
    }
}
