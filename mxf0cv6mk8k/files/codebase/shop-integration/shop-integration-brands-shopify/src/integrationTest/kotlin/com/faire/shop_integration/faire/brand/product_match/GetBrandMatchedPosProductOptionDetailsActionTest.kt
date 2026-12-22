package com.faire.shop_integration.faire.brand.product_match

import com.faire.api.isBadRequest
import com.faire.api.isInstanceOf
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.exception.PosLinkNotFoundException
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetBrandMatchedPosProductOptionDetailsActionTest {
    @MiskTestModule
    val module: Module = Modules.override(
        TestBrandsShopifyModule(),
    ).with(
        object : KAbstractModule() {
            @Provides
            @Singleton
            @Named("getBrandMatchedPosProductOptionsMaxRequestSize")
            fun getBrandMatchedPosProductOptionsMaxRequestSize(): Int = maxRequestSize
        },
    )
    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester
    private val maxRequestSize = 3

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `throws PosLinkNotFoundException when brand does not have a shopify integration`() {
        val brandWithoutShopifyIntegration =
            shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        assertThatThrownBy {
            brandWithoutShopifyIntegration.getBrandMatchedPosProductOptionDetails(
                faireProductOptionTokens = listOf("po_any_token"),
            )
        }.isInstanceOf<PosLinkNotFoundException>()
    }

    @Test
    fun `throws PosLinkNotFoundException when brand has an unlinked Shopify integration`() {
        brandsPosTester.unlinkPos()

        assertThatThrownBy {
            brandsPosTester.getBrandMatchedPosProductOptionDetails(
                faireProductOptionTokens = listOf("po_any_token"),
            )
        }.isInstanceOf<PosLinkNotFoundException>()
    }

    @Test
    fun `requesting more product option tokens than supported throws a bad request exception`() {
        val productOptionTokensExceedingMaxSize = List(maxRequestSize + 1) { "po_token_$it" }
        assertThatThrownBy {
            brandsPosTester.getBrandMatchedPosProductOptionDetails(
                faireProductOptionTokens = productOptionTokensExceedingMaxSize,
            )
        }.isBadRequest("Too many product option tokens: ${maxRequestSize + 1}. Maximum allowed is $maxRequestSize.")
    }

    @Test
    fun `returns external id for pos product options that are matched`() {
        val shopifyProduct1 = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        title = "Variant 1",
                        sku = "SKU-1",
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "USD", amount = "10.00")),
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "CAD", amount = "15.00")),
                        ),
                    ),
                ),
            ),
        ).product!!
        val shopifyProduct2 = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        title = "Variant 2",
                        sku = "SKU-2",
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "USD", amount = "20.00")),
                        ),
                    ),
                ),
            ),
        ).product!!
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct1 = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        val faireProduct2 = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        brandsPosTester.runFaireBrandPullTasks()

        // Match the Faire products to Shopify products
        brandsPosTester.matchSingle(
            productOptionToken = faireProduct1.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct1.variants[0].id!!.toString(),

            allowCrossProductMatch = true,
        )
        brandsPosTester.matchSingle(
            productOptionToken = faireProduct2.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct2.variants[0].id!!.toString(),

            allowCrossProductMatch = true,
        )

        val response = brandsPosTester.getBrandMatchedPosProductOptionDetails(
            faireProductOptionTokens = listOf(
                faireProduct1.options.single().token!!,
                faireProduct2.options.single().token!!,
            ),
        )

        assertThat(response.matchedPosProductOptions).hasSize(2)
        val product1Details = response.matchedPosProductOptions.getValue(faireProduct1.options.single().token!!)
        with(product1Details) {
            assertThat(posProductExternalId).isEqualTo(shopifyProduct1.id.toString())
            assertThat(currencies).containsExactlyInAnyOrder("USD", "CAD")
        }

        val product2Details = response.matchedPosProductOptions.getValue(faireProduct2.options.single().token!!)
        with(product2Details) {
            assertThat(posProductExternalId).isEqualTo(shopifyProduct2.id.toString())
            assertThat(currencies).containsExactly("USD")
        }
    }

    @Test
    fun `does not return pos product options that are not matched`() {
        val shopifyProduct = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        title = "Matched Variant",
                        option1 = "Option 1",
                    ),
                    ShopifyProductVariant(
                        title = "Ignored Variant",
                        option1 = "Option 2",
                    ),
                ),
            ),
        ).product!!
        brandsPosTester.runShopifyProductPullTasks()

        val matchedFaireProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        val ignoredFaireProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        val unmatchedFaireProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        brandsPosTester.runFaireBrandPullTasks()

        // Match one of the Faire products
        brandsPosTester.matchSingle(
            productOptionToken = matchedFaireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants[0].id!!.toString(),

            allowCrossProductMatch = true,
        )
        // Match one of them as IGNORED
        brandsPosTester.matchSingle(
            productOptionToken = ignoredFaireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants[1].id!!.toString(),
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.IGNORED,

            allowCrossProductMatch = true,
        )
        // Leave the final product unmatched

        val response = brandsPosTester.getBrandMatchedPosProductOptionDetails(
            faireProductOptionTokens = listOf(
                matchedFaireProduct.options.single().token!!,
                unmatchedFaireProduct.options.single().token!!,
            ),
        )

        assertThat(response.matchedPosProductOptions.keys).hasSize(1)
        val matchedProductDetails = response.matchedPosProductOptions.getValue(matchedFaireProduct.options.single().token!!)
        with(matchedProductDetails) {
            assertThat(posProductExternalId).isEqualTo(shopifyProduct.id.toString())
            assertThat(currencies).containsExactly("USD")
        }

        assertThat(response.matchedPosProductOptions)
            .doesNotContainKeys(
                ignoredFaireProduct.options.single().token!!,
                unmatchedFaireProduct.options.single().token!!,
            )
    }

    @Test
    fun `returns empty map when no product option tokens are provided`() {
        val response = brandsPosTester.getBrandMatchedPosProductOptionDetails(
            faireProductOptionTokens = listOf(),
        )

        assertThat(response.matchedPosProductOptions).isEmpty()
    }

    @Test
    fun `returns empty map when product options exist but none are matched`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        brandsPosTester.runFaireBrandPullTasks()

        val response = brandsPosTester.getBrandMatchedPosProductOptionDetails(
            faireProductOptionTokens = listOf(faireProduct.options.single().token!!),
        )

        assertThat(response.matchedPosProductOptions).isEmpty()
    }

    @Test
    fun `multiple faire product options can be matched to the same pos product`() {
        val shopifyProduct = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        title = "Single Variant",
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "USD", amount = "10.00")),
                        ),
                    ),
                ),
            ),
        ).product!!
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct1 = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        val faireProduct2 = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        brandsPosTester.runFaireBrandPullTasks()

        // Match both Faire products to the same Shopify product variant
        brandsPosTester.matchSingle(
            productOptionToken = faireProduct1.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.single().id!!.toString(),

            allowCrossProductMatch = true,
        )
        brandsPosTester.matchSingle(
            productOptionToken = faireProduct2.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.single().id!!.toString(),

            allowCrossProductMatch = true,
        )

        val response = brandsPosTester.getBrandMatchedPosProductOptionDetails(
            faireProductOptionTokens = listOf(
                faireProduct1.options.single().token!!,
                faireProduct2.options.single().token!!,
            ),
        )

        // Verify the new structured response
        assertThat(response.matchedPosProductOptions).hasSize(2)

        val product1Details = response.matchedPosProductOptions.getValue(faireProduct1.options.single().token!!)
        with(product1Details) {
            assertThat(posProductExternalId).isEqualTo(shopifyProduct.id.toString())
            assertThat(currencies).containsExactly("USD")
        }

        val product2Data = response.matchedPosProductOptions.getValue(faireProduct2.options.single().token!!)
        with(product2Data) {
            assertThat(posProductExternalId).isEqualTo(shopifyProduct.id.toString())
            assertThat(currencies).containsExactly("USD")
        }
    }

    @Test
    fun `maps product option tokens to distinct currencies with supported currencies for products`() {
        val shopifyProductUsdCad = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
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
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "USD", amount = "1")),
                            // CZK is unsupported
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "CZK", amount = "5")),
                        ),
                    ),
                ),
            ),
        ).product!!
        brandsPosTester.runShopifyProductPullTasks()

        val faireProductUsdCad = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        val faireProductUsdCzk = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProductUsdCad.options.single().token!!.toToken(),
            externalOptionId = shopifyProductUsdCad.variants.single().id!!.toString(),

            allowCrossProductMatch = true,
        )
        brandsPosTester.matchSingle(
            productOptionToken = faireProductUsdCzk.options.single().token!!.toToken(),
            externalOptionId = shopifyProductUsdCzk.variants.single().id!!.toString(),

            allowCrossProductMatch = true,
        )

        val faireProductOptionTokens = listOf(
            faireProductUsdCad.options.single().token!!,
            faireProductUsdCzk.options.single().token!!,
        )
        val response = brandsPosTester.getBrandMatchedPosProductOptionDetails(
            faireProductOptionTokens = faireProductOptionTokens,
        )

        // Verify the new structured response includes currency information
        assertThat(response.matchedPosProductOptions).hasSize(2)

        val usdCadProductDetails = response.matchedPosProductOptions.getValue(faireProductUsdCad.options.single().token!!)
        with(usdCadProductDetails) {
            assertThat(posProductExternalId).isEqualTo(shopifyProductUsdCad.id.toString())
            assertThat(currencies).containsExactlyInAnyOrder("USD", "CAD")
        }

        val usdCzkProductDetails = response.matchedPosProductOptions.getValue(faireProductUsdCzk.options.single().token!!)
        with(usdCzkProductDetails) {
            assertThat(posProductExternalId).isEqualTo(shopifyProductUsdCzk.id.toString())
            assertThat(currencies).containsExactly("USD") // CZK is unsupported
        }
    }

    @Test
    fun `does not include currencies from deleted product option prices`() {
        val shopifyProductUsdCad = shopifyClient.createProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        presentmentPrices = listOf(
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "USD", amount = "1")),
                            // market-specific price
                            PresentmentPrice(price = PresentmentPrice.Price(currencyCode = "CAD", amount = "2")),
                        ),
                    ),
                ),
            ),
        ).product!!
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandsPosTester.brandToken, 1)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProductUsdCad.variants.single().id!!.toString(),

            allowCrossProductMatch = true,
        )

        val faireProductOptionToken = faireProduct.options.single().token!!

        val response = brandsPosTester.getBrandMatchedPosProductOptionDetails(
            faireProductOptionTokens = listOf(faireProductOptionToken),
        )

        // Verify the response includes both currencies initially
        assertThat(response.matchedPosProductOptions).hasSize(1)
        val posProductDetails = response.matchedPosProductOptions.getValue(faireProductOptionToken)
        with(posProductDetails) {
            assertThat(posProductExternalId).isEqualTo(shopifyProductUsdCad.id.toString())
            assertThat(currencies).containsExactlyInAnyOrder("USD", "CAD")
        }

        // Remove the market-specific price
        shopifyClient.updateProduct(
            shopifyProductUsdCad.copy(
                variants = shopifyProductUsdCad.variants.map {
                    it.copy(presentmentPrices = it.presentmentPrices.filter { price -> price.price!!.currencyCode != "CAD" })
                },
            ),
        )
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val responseAfterDeletion = brandsPosTester.getBrandMatchedPosProductOptionDetails(
            faireProductOptionTokens = listOf(faireProductOptionToken),
        )

        // Verify CAD currency is removed after the price is deleted
        assertThat(responseAfterDeletion.matchedPosProductOptions).hasSize(1)
        val posProductDetailsAfterDeletion = responseAfterDeletion.matchedPosProductOptions.getValue(faireProductOptionToken)
        with(posProductDetailsAfterDeletion) {
            assertThat(posProductExternalId).isEqualTo(shopifyProductUsdCad.id.toString())
            assertThat(currencies).containsExactly("USD")
        }
    }
}
