package com.faire.layout_compiler.layout_enrichment

import com.faire.common.Money
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.money.discountedByBps
import com.faire.flash_sales.WarehouseSaleManager
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.localization.StringTranslator
import com.faire.proto.data.FlashSale
import com.faire.proto.data.FlashSaleTile
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.proto.layout.LayoutBrand
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FlashSaleElementDataPopulator @Inject internal constructor(
    private val warehouseSaleManager: WarehouseSaleManager,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
) : LayoutElementDataPopulator {
    override fun populate(
        element: LayoutElement,
        retailerToken: Token<RETAILER>?,
        renderingConfig: LegacyRenderingConfig,
        requestId: String,
        context: LayoutCompilerContext,
    ): List<LayoutElementData> {
        val tokenToFlashSales = layoutEntitiesProvider.getFlashSalesByToken(element.tokens.map { it.toToken() })
        val tokenIdsToBrands = layoutEntitiesProvider
            .getLayoutBrandsByToken(tokenToFlashSales.values.mapToSet { it.brandToken!!.toToken() })
        return toFlashSaleLayoutElementData(
            flashSaleTokens = element.tokens,
            isMobile = context.requestInformation.isMobileApp,
            defaultContainerTileLimit = context.defaultContainerTileLimit,
            tokenIdsToFlashSales = tokenToFlashSales,
            tokenIdsToBrands = tokenIdsToBrands,
        )
    }

    fun toFlashSaleLayoutElementData(
        flashSaleTokens: List<String>,
        defaultContainerTileLimit: Int? = null,
        isMobile: Boolean,
        tokenIdsToFlashSales: Map<Token<FLASH_SALE>, FlashSale>,
        tokenIdsToBrands: Map<Token<BRAND>, LayoutBrand>,
    ): List<LayoutElementData> {
        val elementSizeLimit = defaultContainerTileLimit ?: settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)
        val flashSales = flashSaleTokens.mapNotNull { tokenIdsToFlashSales[it.toToken()] }

        val layoutElementData = flashSales
            .map { flashSale ->
                val brand = tokenIdsToBrands.getValue(flashSale.brandToken!!.toToken())
                val discountPercentage = flashSale.discountPercentage ?: 0L
                val warehouseSaleIsOn = warehouseSaleManager.isSaleOn()
                val flashSaleCtaLink = if (warehouseSaleIsOn) {
                    urlFactoryBuilderProvider.get()
                        .build(viewOnTheWeb = true)
                        .flashSaleOnWarehouseSale(flashSale.token!!)
                } else {
                    urlFactoryBuilderProvider.get()
                        .build(viewOnTheWeb = true)
                        .flashSaleFor(flashSale.token!!)
                }
                val brandPortalLink = urlFactoryBuilderProvider.get()
                    .build(viewOnTheWeb = true)
                    .brandPage(brand.token!!)

                val productsQuantity = flashSale.items.sumOf { it.quantity!! }
                val discountPercentageText = stringTranslator.get(
                    "layout_element.flash_sale.discount_percentage_display_text",
                    discountPercentage,
                )
                val flashSaleTile = FlashSaleTile(
                    token = flashSale.token,
                    brandName = brand.name,
                    brandToken = flashSale.brandToken,
                    startAt = flashSale.startAt,
                    expireAt = flashSale.expireAt,
                    discountPercentage = discountPercentage,
                    originalPriceCents = flashSale.originalPriceCents,
                    originalPrice = flashSale.originalPrice,
                    priceCents = Money.discountedByPercentage(flashSale.originalPriceCents!!, discountPercentage),
                    price = flashSale.originalPrice?.discountedByBps(discountPercentage * 1_00L),
                    productsQuantity = productsQuantity,
                    image = flashSale.image,
                    productImages = flashSale.items.map { it.productImage!! }.distinctBy { it.url },
                    channel = flashSale.channel,
                    clearance = flashSale.clearance,
                    tileCtaLink = if (isMobile) flashSaleCtaLink.toString() else flashSaleCtaLink.encodedPath,
                    avatarCtaLink = if (isMobile) brandPortalLink.toString() else brandPortalLink.encodedPath,
                    discountPercentageDisplayText = discountPercentageText,
                )
                LayoutElementData(flashSaleTile = flashSaleTile)
            }
            .take(elementSizeLimit)
            .toList()

        return layoutElementData
    }
}
