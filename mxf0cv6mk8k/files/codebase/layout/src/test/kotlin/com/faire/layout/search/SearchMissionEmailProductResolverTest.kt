package com.faire.layout.search

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.localization.MoneyFormatter
import com.faire.product.PricesMap
import com.faire.product.ProductOptionPriceProvider
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionEmailProductResolverTest {
    private val retailerToken = "r_test".toToken<RETAILER>()
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val productGeoRestrictionRules = mockk<ProductGeoRestrictionRules> {
        every { getProductGeoRestrictionDataForRetailer(any(), any()) } returns mapOf()
    }
    private val moneyFormatter = mockk<MoneyFormatter> {
        every { formatWithLocale(any(), any(), any(), any()) } answers {
            val money = secondArg<FaireMoney>()
            "${money.currency} ${money.amountCents}"
        }
    }
    private val urlFactory = mockk<UrlFactory> {
        every { productPage(any<Token<PRODUCT>>()) } answers {
            "https://www.faire.com/product/${firstArg<Token<PRODUCT>>().id}".toHttpUrl()
        }
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
        every { get().build(viewOnTheWeb = false) } returns urlFactory
    }
    private val productOptionPriceProvider = mockk<ProductOptionPriceProvider> {
        every { get(any<PricesMap<ProductOption.Price>>(), any(), any()) } answers {
            firstArg<PricesMap<ProductOption.Price>>().prices.values.firstOrNull()
        }
    }
    private val resolver = SearchMissionEmailProductResolver(
        layoutEntitiesProvider = layoutEntitiesProvider,
        productGeoRestrictionRules = productGeoRestrictionRules,
        moneyFormatter = moneyFormatter,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        productOptionPriceProvider = productOptionPriceProvider,
    )

    @Test
    fun `keeps the first six buyable products in candidate order`() {
        val tokens = (1..8).map { "p_$it" }
        every { layoutEntitiesProvider.getLayoutProductsByToken(any()) } returns tokens.associate { token ->
            token.toToken<PRODUCT>() to buyableProduct(token)
        }

        val products = resolver.resolveBuyableProducts(retailerToken, tokens, "USA")

        assertThat(products.map { it.token }).containsExactly("p_1", "p_2", "p_3", "p_4", "p_5", "p_6")
        with(products.first()) {
            assertThat(name).isEqualTo("Product p_1")
            assertThat(brand).isEqualTo("Brand")
            assertThat(brandToken).isEqualTo("b_1")
            assertThat(image).isEqualTo("https://img/p_1")
            assertThat(wholesalePrice).isEqualTo("USD 1200")
            assertThat(productUrl).isEqualTo("https://www.faire.com/product/p_1")
        }
    }

    @Test
    fun `skips products that are not for sale or restricted`() {
        val restricted = "p_restricted".toToken<PRODUCT>()
        every { productGeoRestrictionRules.getProductGeoRestrictionDataForRetailer(any(), any()) } returns mapOf(
            restricted to listOf(),
        )
        every { layoutEntitiesProvider.getLayoutProductsByToken(any()) } returns mapOf(
            restricted to buyableProduct("p_restricted"),
            "p_not_for_sale".toToken<PRODUCT>() to buyableProduct("p_not_for_sale").copy(state = NOT_FOR_SALE),
            "p_ok".toToken<PRODUCT>() to buyableProduct("p_ok"),
        )

        val products = resolver.resolveBuyableProducts(
            retailerToken,
            listOf("p_missing", "p_restricted", "p_not_for_sale", "p_ok"),
            "USA",
        )

        assertThat(products.map { it.token }).containsExactly("p_ok")
    }

    @Test
    fun `skips products missing a brand, name, brand name, image, or price`() {
        every { layoutEntitiesProvider.getLayoutProductsByToken(any()) } returns mapOf(
            "p_no_brand".toToken<PRODUCT>() to buyableProduct("p_no_brand").copy(brandToken = null),
            "p_no_name".toToken<PRODUCT>() to buyableProduct("p_no_name").copy(
                name = " ",
                machineTranslatedEnglishName = null,
            ),
            "p_no_brand_name".toToken<PRODUCT>() to buyableProduct("p_no_brand_name").copy(originalBrandName = ""),
            "p_no_image".toToken<PRODUCT>() to buyableProduct("p_no_image").copy(images = listOf()),
            "p_no_price".toToken<PRODUCT>() to buyableProduct("p_no_price", prices = listOf()),
            "p_ok".toToken<PRODUCT>() to buyableProduct("p_ok"),
        )

        val products = resolver.resolveBuyableProducts(
            retailerToken,
            listOf("p_no_brand", "p_no_name", "p_no_brand_name", "p_no_image", "p_no_price", "p_ok"),
            "USA",
        )

        assertThat(products.map { it.token }).containsExactly("p_ok")
    }

    @Test
    fun `uses the price the price provider picks for the retailer's country`() {
        val euPrice = price(900L, "EUR", GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION))
        every { layoutEntitiesProvider.getLayoutProductsByToken(any()) } returns mapOf(
            "p_multi".toToken<PRODUCT>() to buyableProduct(
                "p_multi",
                listOf(price(1200L, "USD", GeoConstraint(country = Country.USA.iso3166alpha3)), euPrice),
            ),
        )
        every {
            productOptionPriceProvider.get(any<PricesMap<ProductOption.Price>>(), Country.FRA, null)
        } returns euPrice

        val products = resolver.resolveBuyableProducts(retailerToken, listOf("p_multi"), "FRA")

        assertThat(products.single().wholesalePrice).isEqualTo("EUR 900")
    }

    @Test
    fun `defaults to the USA when the retailer's country is unknown`() {
        every { layoutEntitiesProvider.getLayoutProductsByToken(any()) } returns mapOf(
            "p_1".toToken<PRODUCT>() to buyableProduct(
                "p_1",
                listOf(price(1500L, "CAD", GeoConstraint(country = Country.CAN.iso3166alpha3))),
            ),
        )
        every {
            productOptionPriceProvider.get(any<PricesMap<ProductOption.Price>>(), Country.USA, null)
        } returns price(1100L, "USD", GeoConstraint(country = Country.USA.iso3166alpha3))

        val products = resolver.resolveBuyableProducts(retailerToken, listOf("p_1"), null)

        assertThat(products.single().wholesalePrice).isEqualTo("USD 1100")
    }

    @Test
    fun `prefers a later option priced for the retailer's country over an earlier option's fallback price`() {
        val usdOnly = LayoutProductOption(
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            prices = listOf(price(1200L, "USD", GeoConstraint(country = Country.USA.iso3166alpha3))),
        )
        val euPriced = usdOnly.copy(
            prices = listOf(price(900L, "EUR", GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION))),
        )
        every { layoutEntitiesProvider.getLayoutProductsByToken(any()) } returns mapOf(
            "p_1".toToken<PRODUCT>() to buyableProduct("p_1").copy(options = listOf(usdOnly, euPriced)),
        )

        val products = resolver.resolveBuyableProducts(retailerToken, listOf("p_1"), "FRA")

        assertThat(products.single().wholesalePrice).isEqualTo("EUR 900")
    }

    @Test
    fun `ignores prices without a wholesale price`() {
        every { layoutEntitiesProvider.getLayoutProductsByToken(any()) } returns mapOf(
            "p_1".toToken<PRODUCT>() to buyableProduct(
                "p_1",
                listOf(
                    ProductOption.Price(geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3)),
                    price(1500L, "CAD", GeoConstraint(country = Country.CAN.iso3166alpha3)),
                ),
            ),
        )

        val products = resolver.resolveBuyableProducts(retailerToken, listOf("p_1"), "USA")

        assertThat(products.single().wholesalePrice).isEqualTo("CAD 1500")
    }

    @Test
    fun `falls back to the product name when the translated name is blank`() {
        every { layoutEntitiesProvider.getLayoutProductsByToken(any()) } returns mapOf(
            "p_1".toToken<PRODUCT>() to buyableProduct("p_1").copy(machineTranslatedEnglishName = " "),
        )

        val products = resolver.resolveBuyableProducts(retailerToken, listOf("p_1"), "USA")

        assertThat(products.single().name).isEqualTo("Product p_1")
    }

    private fun price(amountCents: Long, currency: String, geoConstraint: GeoConstraint): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = geoConstraint,
            wholesalePrice = FaireMoney(amountCents = amountCents, currency = currency),
        )
    }

    private fun buyableProduct(
        token: String,
        prices: List<ProductOption.Price> = listOf(
            price(1200L, "USD", GeoConstraint(country = Country.USA.iso3166alpha3)),
        ),
    ): LayoutProduct {
        return LayoutProduct(
            token = token,
            brandToken = "b_1",
            originalBrandName = "Brand",
            name = "Product $token",
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            images = listOf(Image(url = "https://img/$token")),
            options = listOf(
                LayoutProductOption(
                    lifecycleState = PUBLISHED,
                    state = FOR_SALE,
                    prices = prices,
                ),
            ),
        )
    }
}
