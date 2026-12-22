package com.faire.layout.search

import com.faire.address.Country
import com.faire.address.toPriceGeoConstraint
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.isForSale
import com.faire.layout.machineTranslatedEnglishName
import com.faire.layout.purchasableOptions
import com.faire.layout.selectProductPrimaryImage
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.product.PricesMap
import com.faire.product.ProductOptionPriceProvider
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.proto.data.LayoutProduct
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.languages.Language
import com.faire.vendor.braze.client_data.SearchMissionEmailProductData
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_PRODUCTS_PER_MISSION = 6

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionEmailProductResolver @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val productGeoRestrictionRules: ProductGeoRestrictionRules,
    private val moneyFormatter: MoneyFormatter,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
) {
    fun resolveBuyableProducts(
        retailerToken: Token<RETAILER>,
        productTokens: List<String>,
        retailerCountryCode: String?,
    ): List<SearchMissionEmailProductData> {
        val tokens = productTokens.map { it.toToken<PRODUCT>() }
        val productsByToken = layoutEntitiesProvider.getLayoutProductsByToken(tokens)
        val productToBrandMap = productsByToken.mapNotNull { (token, product) ->
            val brandToken = product.brandToken?.toToken<BRAND>() ?: return@mapNotNull null
            token to brandToken
        }.toMap()
        val restrictedProductTokens = productGeoRestrictionRules.getProductGeoRestrictionDataForRetailer(
            retailerToken = retailerToken,
            productToBrandMap = productToBrandMap,
        ).keys
        val retailerCountry = Country.fromIsoCode(retailerCountryCode) ?: Country.USA
        val currencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(
            country = retailerCountry,
            language = Language.ENG,
        )
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = false)
        return tokens.mapNotNull { token ->
            if (token in restrictedProductTokens) return@mapNotNull null
            val brandToken = productToBrandMap[token] ?: return@mapNotNull null
            val product = productsByToken[token] ?: return@mapNotNull null
            toProductData(product, brandToken, retailerCountry, currencyLocaleKey, urlFactory)
        }.take(MAX_PRODUCTS_PER_MISSION)
    }

    private fun toProductData(
        product: LayoutProduct,
        brandToken: Token<BRAND>,
        retailerCountry: Country,
        currencyLocaleKey: CurrencyLocaleKey,
        urlFactory: UrlFactory,
    ): SearchMissionEmailProductData? {
        if (product.lifecycleState == null || !product.isForSale()) return null
        val optionPrices = product.purchasableOptions().map { option ->
            PricesMap(
                brandToken = brandToken,
                prices = option.prices
                    .filter { it.geoConstraint != null && it.wholesalePrice != null }
                    .associateBy { it.geoConstraint!!.toPriceGeoConstraint() },
            )
        }
        val retailerGeo = PriceGeoConstraint(country = retailerCountry.iso3166alpha3)
        val price = optionPrices.firstNotNullOfOrNull { it.getPriceForGeo(retailerGeo) }
            ?: optionPrices.firstNotNullOfOrNull { productOptionPriceProvider.get(it, retailerCountry = retailerCountry) }
        val wholesalePrice = price?.wholesalePrice ?: return null
        val productToken = product.token?.toToken<PRODUCT>() ?: return null
        return SearchMissionEmailProductData(
            token = productToken.id,
            name = listOfNotNull(product.machineTranslatedEnglishName(), product.name)
                .firstOrNull { it.isNotBlank() } ?: return null,
            brand = product.originalBrandName?.takeIf { it.isNotBlank() } ?: return null,
            brandToken = brandToken.id,
            image = product.selectProductPrimaryImage()?.url?.takeIf { it.isNotBlank() } ?: return null,
            wholesalePrice = moneyFormatter.formatWithLocale(
                currencyLocaleKey = currencyLocaleKey,
                money = wholesalePrice,
                showCurrencySymbol = true,
                showCents = MoneyFormatter.ShowCents.NONZERO,
            ),
            productUrl = urlFactory.productPage(productToken).toString(),
        )
    }
}
