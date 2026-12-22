package com.faire.shop_integration.faire.brand.sync.price

import com.faire.address.Country.USA
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.singleProductOptionOrNull
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.data.CountryGroup.NORTH_AMERICA
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.SeededProducts
import com.faire.shop_integration.faire.brand.replaceVariantPresentmentPrices
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit
import com.faire.proto.currency.CurrencyUnit as FaireCurrencyUnit

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class PriceSyncTestUtils @Inject internal constructor(
    private val brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper,
    private val shopifyClient: FakeShopifyClient,
    private val shopifyIntegrationTester: ShopifyIntegrationTester,
    private val clock: TestClock,
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun setupShopifyClient(
        currency: String,
        location: String,
    ) {
        shopifyClient.shopCurrency = currency
        shopifyClient.addLocation(location)
        shopifyIntegrationTester.runPullTasks()
    }

    fun updateShopifyPrice(
        shopifyProduct: ShopifyProduct,
        amount: String,
        currencyCode: String,
    ) {
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        PresentmentPrice.Price(
                            amount = amount,
                            currencyCode = currencyCode,
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
    }

    fun createAndSyncProducts(
        brandsPosTester: BrandsPosTester,
        numberOfProductPairs: Int = 1,
        wholesalePriceCents: Long = 1000L,
        retailPriceCents: Long = 2000L,
        shopifyPrice: String = "20.00",
        currency: FaireCurrencyUnit = FaireCurrencyUnit.USD,
        advanceClock: Boolean = true,
    ): SeededProducts {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = numberOfProductPairs,
            numberOfOptionPairsPerProduct = 1,
        )

        for (faireProduct in testProducts.faireProducts) {
            syncFairePricesToDatabase(
                productOptionToken = faireProduct.options.single().token!!.toToken(),
                wholesalePriceCents = wholesalePriceCents,
                retailPriceCents = retailPriceCents,
                currency = currency,
            )
        }

        for (shopifyProduct in testProducts.shopifyProducts) {
            updateShopifyPrice(shopifyProduct, shopifyPrice, currency.name)
        }

        if (advanceClock) {
            clock.advance(1, TimeUnit.DAYS)
            shopifyIntegrationTester.runPullTasks()
        }

        return testProducts
    }

    fun syncFairePricesToDatabase(
        productOptionToken: Token<PRODUCT_OPTION>,
        wholesalePriceCents: Long,
        retailPriceCents: Long,
        currency: FaireCurrencyUnit = FaireCurrencyUnit.USD,
    ) {
        val prices = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
                wholesalePrice = FaireMoney(amountCents = wholesalePriceCents, currency = currency.name),
                retailPrice = FaireMoney(amountCents = retailPriceCents, currency = currency.name),
            ),
        )
        if (serviceEventFixture.singleProductOptionOrNull(productOptionToken) != null) {
            serviceEventFixture.updateProductOption(productOptionToken) { it.copy(prices = prices) }
        } else {
            serviceEventFixture.createProductOption(optionToken = productOptionToken, prices = prices)
        }
    }

    fun syncFairePricesToDatabaseMultiCurrency(
        productOptionToken: Token<PRODUCT_OPTION>,
        pricesByCurrency: List<Pair<FaireCurrencyUnit, Pair<Long, Long>>>,
    ) {
        val prices = pricesByCurrency.map { (currency, amounts) ->
            val (wholesaleCents, retailCents) = amounts
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
                wholesalePrice = FaireMoney(amountCents = wholesaleCents, currency = currency.name),
                retailPrice = FaireMoney(amountCents = retailCents, currency = currency.name),
            )
        }
        if (serviceEventFixture.singleProductOptionOrNull(productOptionToken) != null) {
            serviceEventFixture.updateProductOption(productOptionToken) { it.copy(prices = prices) }
        } else {
            serviceEventFixture.createProductOption(optionToken = productOptionToken, prices = prices)
        }
    }
}
