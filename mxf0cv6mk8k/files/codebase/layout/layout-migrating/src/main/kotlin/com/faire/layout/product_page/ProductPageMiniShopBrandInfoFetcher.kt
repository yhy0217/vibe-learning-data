package com.faire.layout.product_page

import com.faire.brand.BrandMinimums
import com.faire.brand.fromLayoutBrand
import com.faire.brand.fromRetailer
import com.faire.brand.getBasedInDisplayValue
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutEntitiesProvider
import com.faire.localization.StringTranslator
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.product.PreorderSeasonCalculator
import com.faire.proto.data.Brand
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductPageMoreFromBrandWithLeanResponse
import com.faire.proto.data.SeasonYear
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.PricingSetting.BRAND_MINIMUM_REFACTOR_230929
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductPageMiniShopBrandInfoFetcher @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val brandMinimums: BrandMinimums,
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
    private val preorderSeasonCalculator: PreorderSeasonCalculator,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun getBrandInfo(
        productToken: Token<TokenType.PRODUCT>,
        grid: LayoutElement?,
        retailerToken: Token<TokenType.RETAILER>?,
    ): ProductPageMoreFromBrandWithLeanResponse.BrandInfo? {
        val product = layoutEntitiesProvider.getLayoutProduct(productToken)
        val brand = layoutEntitiesProvider.getLayoutBrand(product.brandToken!!.toToken())
        ProductPageVisibilityValidator.requireBrandVisible(sessionDataProvider.getOrThrow(), productToken, brand)
        val retailer = retailerToken?.let { layoutEntitiesProvider.getLayoutRetailer(it) }

        val bradMinimum = getBrandMinimum(brand, retailer)
        val shopAllButton = getShopAllButton(grid)

        return ProductPageMoreFromBrandWithLeanResponse.BrandInfo(
            brandToken = brand.token,
            brandName = brand.name,
            profileImage = brand.profileImage,
            firstOrderMinimum = bradMinimum.firstOrderMinimum,
            reorderMinimum = bradMinimum.reorderMinimum,
            rawLocation = brand.getBasedInDisplayValue(stringTranslator),
            isTopShop = brand.isTopShop,
            shopAllButton = shopAllButton,
        )
    }

    private fun getShopAllButton(grid: LayoutElement?): ProductPageMoreFromBrandWithLeanResponse.ShopAllButton? {
        val seasonYear = grid?.let {
            getSharedSeasonYear(grid.layoutElementData.mapNotNull { it.leanProductTile?.product })
        }

        return ProductPageMoreFromBrandWithLeanResponse.ShopAllButton(
            text = seasonYear?.displayName?.let { stringTranslator.get("brand_info.shop_all_season_products", it) }
                ?: stringTranslator.get("brand_info.shop_brand"),
            filterKeys = listOfNotNull(seasonYear?.identifier?.let { "category:preorder:$it" }),
        )
    }

    private fun getSharedSeasonYear(products: List<LeanProductTile.LeanProduct>): SeasonYear? {
        val productSeasons = products.map { product ->
            val shippingWindow = product.getExpectedShippingWindow()
            if (shippingWindow != null && product.preorderable!!) {
                preorderSeasonCalculator.getSeasons(shippingWindow)
            } else {
                null
            }
        }
        return SharedPreorderSeasonResolver.resolve(productSeasons)
    }

    private fun getBrandMinimum(brand: LayoutBrand, retailer: LayoutRetailer?): Brand.Minimum {
        val geoSpecificBrandMinimum = if (settings.get(BRAND_MINIMUM_REFACTOR_230929)) {
            brandMinimums.getRetailerCountryMinimumsShopCurrencyDefault(
                retailer?.let { BrandMinimums.BrandMinimumsRetailer.fromRetailer(it) },
                BrandMinimums.BrandMinimumsBrand.fromLayoutBrand(brand),
            )
        } else {
            brandMinimums.getRetailerCountryMinimumsUsaDefault(
                retailer?.let { BrandMinimums.BrandMinimumsRetailer.fromRetailer(it) },
                BrandMinimums.BrandMinimumsBrand.fromLayoutBrand(brand),
            )
        }

        if (retailer == null) return geoSpecificBrandMinimum

        val isFirstOrder = retailerOrderedBrandsCache.isFirstOrderForBrand(
            retailerToken = retailer.token!!.toToken(),
            lastOrderAt = retailer.lastOrderedAtMillis,
            brandToken = brand.token!!.toToken(),
        )

        return if (isFirstOrder) geoSpecificBrandMinimum else geoSpecificBrandMinimum.copy(firstOrderMinimum = null)
    }
}
