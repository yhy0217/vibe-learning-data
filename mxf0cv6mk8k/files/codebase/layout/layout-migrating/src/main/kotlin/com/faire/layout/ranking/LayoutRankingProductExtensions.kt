package com.faire.layout.ranking

import com.faire.address.Country
import com.faire.common.toToken
import com.faire.layout.machineTranslatedEnglishDescription
import com.faire.layout.machineTranslatedEnglishName
import com.faire.product.BaseProductPriceProvider.MinOrMax.MAX
import com.faire.product.BaseProductPriceProvider.PriceType.RETAIL
import com.faire.product.BaseProductPriceProvider.PriceType.WHOLESALE
import com.faire.product.ProductOptionPriceProvider
import com.faire.product.ProductPriceProvider
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.ranking.RankingProduct
import com.faire.search.scores.DownrankScore

fun RankingProduct.Companion.fromLayoutProduct(
    layoutProduct: LayoutProduct,
    productPriceProvider: ProductPriceProvider,
    candidateIndex: Int = -1,
): RankingProduct {
    val priceOptions = layoutProduct.options
        .filter { it.lifecycleState == Product.LifecycleState.PUBLISHED }
        .map { option ->
            ProductOptionPriceProvider.ProductPriceOption(
                optionToken = option.token!!.toToken(),
                prices = option.prices,
                brandToken = option.brandToken!!.toToken(),
                lifecycleState = option.lifecycleState,
            )
        }
    val maxOptionWholesalePriceUsdCents = productPriceProvider.getPublishedPriceOptionTokenAndPrice(
        options = priceOptions,
        minOrMax = MAX,
        priceType = WHOLESALE,
        countryOverride = Country.USA,
    )?.price?.wholesalePrice?.amountCents
    val maxOptionRetailPriceUsdCents = productPriceProvider.getPublishedPriceOptionTokenAndPrice(
        options = priceOptions,
        minOrMax = MAX,
        priceType = RETAIL,
        countryOverride = Country.USA,
    )?.price?.retailPrice?.amountCents

    return RankingProduct(
        token = layoutProduct.token!!.toToken(),
        brandToken = layoutProduct.brandToken!!.toToken(),
        name = layoutProduct.machineTranslatedEnglishName()!!,
        description = layoutProduct.machineTranslatedEnglishDescription(),
        productState = layoutProduct.state,
        // Handle both deprecated taxonomyType object and new taxonomyTypeToken string
        // Priority: taxonomyType object (if exists) > taxonomyTypeToken string
        taxonomyTypeName = layoutProduct.taxonomyType?.name,
        taxonomyTypeToken = layoutProduct.taxonomyType?.token?.toToken()
            ?: layoutProduct.taxonomyTypeToken?.toToken(),
        newScore = 0L,
        downrankScoreV3 = DownrankScore(0L),
        downrankScoreEu = DownrankScore(0L),
        pricingDownrankScore = DownrankScore(0L),
        maxOptionWholesalePriceUsdCents = maxOptionWholesalePriceUsdCents,
        maxOptionRetailPriceUsdCents = maxOptionRetailPriceUsdCents,
        firstPurchasableAt = layoutProduct.firstPurchasableAt,
        createdAt = layoutProduct.createdAt!!,
        // TODO(alirezatag): fill attributeValues and searchableAttributeValues
        attributeValues = listOf(),
        searchableAttributeValues = listOf(),
        pricingDownrankPenalized = false,
        catalogVerificationRefusalDownrank = false,
        // TODO(alirezatag): fill descriptionKeyWords if available
        descriptionKeyWords = null,
        sellThroughRate = null,
        visionLabels = null,
        candidateIndex = candidateIndex,
        retrievalSourceRank = mapOf(),
        gtins = setOf(),
        isCounterfeit = false,
        isDuplicate = false,
        activeAdCampaignTokensBySegment = mapOf(),
        isOwnedByTopShop = false,
    )
}
