package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toFaireCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.updateSingleOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assumptions
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class CatalogsBrandLocalCurrencyProductTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @Test
    fun `must provide price matching brand's shop currency for EUR brand`() {
        val shopCurrency = CurrencyUnit.EUR
        val brandCountry = Country.DEU

        // USD currently has a separate validation path.
        Assumptions.assumeThat(shopCurrency).isNotEqualTo(CurrencyUnit.USD)

        setUpBrandAndUser(shopCurrency, brandCountry)

        val shopCurrencyPrice = ProductOption.Price(
            wholesalePrice = moneyOf(10_00L, CurrencyUnit.EUR),
            retailPrice = moneyOf(20_00L, CurrencyUnit.EUR),
            geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
        )

        val nonShopCurrencyPrice = ProductOption.Price(
            wholesalePrice = moneyOf(14_00L, CurrencyUnit.GBP),
            retailPrice = moneyOf(28_00L, CurrencyUnit.GBP),
            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
        )

        val productWithoutLocalCurrency = productBuilderProvider.get()
            .setPrices(listOf(nonShopCurrencyPrice))
            // Use draft here since we only want the proto, but do not want to invoke product API.
            .getDraftProduct(brand.token.id)
            .copy(
                // Set the state back to FOR_SALES since DRAFT has more relaxed validation.
                state = Product.State.FOR_SALE,
            )

        assertThatThrownBy {
            brandUser.createProduct(productWithoutLocalCurrency)
        }.isServiceException(ProductValidationException.Type.NO_OPTION_PRICING_IN_CURRENCY_OR_USD)
            .hasLocalizedMessageContaining(
                "Product option must have price specified in either brand's currency (${shopCurrency.code}) or USD",
            )

        val productWithIncompleteLocalCurrencyPrice = productWithoutLocalCurrency
            .updateSingleOption {
                copy(
                    prices = listOf(
                        nonShopCurrencyPrice,
                        shopCurrencyPrice.copy(wholesalePrice = null),
                    ),
                )
            }

        assertThatThrownBy {
            brandUser.createProduct(productWithIncompleteLocalCurrencyPrice)
        }.isBadRequest("must specify wholesalePrice and retailPrice together")

        val productWithShopCurrencyPrice = productWithIncompleteLocalCurrencyPrice
            .updateSingleOption {
                copy(
                    prices = listOf(shopCurrencyPrice, nonShopCurrencyPrice),
                )
            }

        val createdProduct = brandUser.createProduct(productWithShopCurrencyPrice).product!!
        assertThat(createdProduct.options.single().prices).containsExactlyInAnyOrder(
            shopCurrencyPrice,
            nonShopCurrencyPrice,
        )
    }

    @Test
    fun `must provide price matching brand's shop currency for GBP brand`() {
        val shopCurrency = CurrencyUnit.GBP
        val brandCountry = Country.GBR

        // USD currently has a separate validation path.
        Assumptions.assumeThat(shopCurrency).isNotEqualTo(CurrencyUnit.USD)

        setUpBrandAndUser(shopCurrency, brandCountry)

        val shopCurrencyPrice = ProductOption.Price(
            wholesalePrice = moneyOf(10_00L, CurrencyUnit.GBP),
            retailPrice = moneyOf(20_00L, CurrencyUnit.GBP),
            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
        )

        val nonShopCurrencyPrice = ProductOption.Price(
            wholesalePrice = moneyOf(16_00L, CurrencyUnit.EUR),
            retailPrice = moneyOf(32_00L, CurrencyUnit.EUR),
            geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
        )

        val productWithoutLocalCurrency = productBuilderProvider.get()
            .setPrices(listOf(nonShopCurrencyPrice))
            // Use draft here since we only want the proto, but do not want to invoke product API.
            .getDraftProduct(brand.token.id)
            .copy(
                // Set the state back to FOR_SALES since DRAFT has more relaxed validation.
                state = Product.State.FOR_SALE,
            )

        assertThatThrownBy {
            brandUser.createProduct(productWithoutLocalCurrency)
        }.isServiceException(ProductValidationException.Type.NO_OPTION_PRICING_IN_CURRENCY_OR_USD)
            .hasLocalizedMessageContaining(
                "Product option must have price specified in either brand's currency (${shopCurrency.code}) or USD",
            )

        val productWithIncompleteLocalCurrencyPrice = productWithoutLocalCurrency
            .updateSingleOption {
                copy(
                    prices = listOf(
                        nonShopCurrencyPrice,
                        shopCurrencyPrice.copy(wholesalePrice = null),
                    ),
                )
            }

        assertThatThrownBy {
            brandUser.createProduct(productWithIncompleteLocalCurrencyPrice)
        }.isBadRequest("must specify wholesalePrice and retailPrice together")

        val productWithShopCurrencyPrice = productWithIncompleteLocalCurrencyPrice
            .updateSingleOption {
                copy(
                    prices = listOf(shopCurrencyPrice, nonShopCurrencyPrice),
                )
            }

        val createdProduct = brandUser.createProduct(productWithShopCurrencyPrice).product!!
        assertThat(createdProduct.options.single().prices).containsExactlyInAnyOrder(
            shopCurrencyPrice,
            nonShopCurrencyPrice,
        )
    }

    private fun setUpBrandAndUser(shopCurrency: CurrencyUnit, brandCountry: Country) {
        brand = brandBuilderProvider.get()
            .setBasedIn(brandCountry)
            .setShopCurrency(shopCurrency.toFaireCurrencyUnit())
            .build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }
}
