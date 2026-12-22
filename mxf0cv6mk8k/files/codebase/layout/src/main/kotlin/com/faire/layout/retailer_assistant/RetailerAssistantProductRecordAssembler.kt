package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider.ProductBISignalsEntry
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.isPreorder
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.layout.selectProductPrimaryImage
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import com.faire.product_detail_page.producers.ProductLeadTimeBoundsResolver.EffectiveLeadTime
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.DayMonthYearPeriod
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RetailerAssistantProduct
import com.faire.proto.data.TaxonomyType
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements

private const val UNMAPPED_STORE_GROUP = "(Unmapped/General)"

internal object RetailerAssistantProductRecordAssembler {
    fun toProduct(
        pageProduct: RetailerAssistantPageProduct,
        brand: LayoutBrand,
        localizedData: LocalizedData?,
        taxonomyType: TaxonomyType?,
        attributes: List<RetailerAssistantProduct.ProductAttribute>,
        categoryPathIdentifier: String?,
        pricing: RetailerAssistantOptionPricer.ProductPricing,
        leadTime: EffectiveLeadTime,
        preorderShipWindow: DayMonthYearPeriod?,
        maxOptionsPerProduct: Int,
        freeReturnsOnFirstOrder: Boolean,
        deliveryEstimate: RetailerAssistantProduct.DeliveryEstimate,
        badgeTypes: List<BadgeType>?,
        biSignals: ProductBISignalsEntry?,
    ): RetailerAssistantProduct {
        val (product, options) = pageProduct
        val allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true
        val counts = RetailerAssistantOptionStockCalculator.count(options, allowSalesWhenOutOfStock)
        val ranges = pricing.ranges

        return RetailerAssistantProduct(
            productToken = product.token,
            basic = toBasic(product, brand, localizedData, taxonomyType),
            ordering = toOrdering(product, preorderShipWindow, leadTime),
            freeReturnsOnFirstOrder = freeReturnsOnFirstOrder,
            deliveryEstimate = deliveryEstimate,
            options = options
                .take(maxOptionsPerProduct)
                .map { toOption(it, product, pricing, allowSalesWhenOutOfStock) },
            attributes = attributes,
            wholesalePriceRange = ranges?.wholesalePriceRange,
            wholesalePromoPriceRange = ranges?.wholesalePromoPriceRange,
            inStockWholesalePriceRange = ranges?.inStockWholesalePriceRange,
            inStockWholesalePromoPriceRange = ranges?.inStockWholesalePromoPriceRange,
            discountBps = ranges?.discountBps,
            retailPriceRange = ranges?.retailPriceRange,
            estimatedMarginBpsRange = ranges?.estimatedMarginBpsRange,
            optionCount = counts.optionCount,
            inStockOptionCount = counts.inStockOptionCount,
            hasPrePacksAvailable = RetailerAssistantOrderMinimums.hasPrePacks(options),
            preorderableOptionCount = counts.preorderableOptionCount,
            categoryPathIdentifier = categoryPathIdentifier,
            minOrderableUnits = ranges?.minOrderableUnits,
            minOrderableAmount = ranges?.minOrderableAmount,
            performance = toPerformance(badgeTypes, biSignals),
        )
    }

    private fun toPerformance(
        badgeTypes: List<BadgeType>?,
        biSignals: ProductBISignalsEntry?,
    ): RetailerAssistantProduct.Performance? {
        if (badgeTypes == null && biSignals == null) return null

        return RetailerAssistantProduct.Performance(
            isFaireBestSeller = badgeTypes?.let { BadgeType.FAIRE_BESTSELLER in it },
            isBrandBestSeller = badgeTypes?.let { BadgeType.BRAND_BESTSELLER in it },
            isTrending = biSignals?.isTrending,
            bestsellerStoreGroups = biSignals?.let {
                cleanBestsellerStoreGroups(it.bestsellerStoreGroups)
            }.orEmpty(),
        )
    }

    private fun cleanBestsellerStoreGroups(storeGroups: List<String>): List<String> {
        return storeGroups
            .asSequence()
            .mapNotNull { normalizeStoreGroup(it) }
            .distinct()
            .toList()
    }

    private fun normalizeStoreGroup(storeGroup: String): String? {
        val trimmed = storeGroup.trim()
        if (trimmed.isEmpty() || trimmed.equals(UNMAPPED_STORE_GROUP, ignoreCase = true)) {
            return null
        }
        return trimmed
    }

    private fun toBasic(
        product: LayoutProduct,
        brand: LayoutBrand,
        localizedData: LocalizedData?,
        taxonomyType: TaxonomyType?,
    ): RetailerAssistantProduct.Basic {
        return RetailerAssistantProduct.Basic(
            name = RetailerAssistantProductTextResolver.name(product, localizedData),
            description = RetailerAssistantProductTextResolver.description(product, localizedData),
            brandToken = brand.token,
            brandName = brand.name,
            taxonomyType = taxonomyType,
            madeInCountry = Country.fromIsoCode(product.madeInCountry ?: brand.madeInCountry)?.iso3166alpha3,
            brandBasedInCountry = Country.fromIsoCode(brand.basedInCountry)?.iso3166alpha3,
            primaryImage = product.selectProductPrimaryImage()?.let { image ->
                image.copy(width = image.width?.takeIf { it > 0 }, height = image.height?.takeIf { it > 0 })
            },
            createdAtMillis = product.createdAt,
            brandShipsFromCountry = Country.fromIsoCode(brand.shipsFromCountry)?.iso3166alpha3,
        )
    }

    private fun toOrdering(
        product: LayoutProduct,
        preorderShipWindow: DayMonthYearPeriod?,
        leadTime: EffectiveLeadTime,
    ): RetailerAssistantProduct.Ordering {
        return RetailerAssistantProduct.Ordering(
            minOrderQuantity = product.minOrderQuantity,
            perStyleMinOrderQuantity = RetailerAssistantOrderMinimums.perStyleMinOrderQuantity(product),
            unitMultiplier = product.unitMultiplier,
            preorderable = product.preorderable,
            preorderShipWindow = preorderShipWindow,
            leadTimeDaysRange = RetailerAssistantInt64Ranges.fromBounds(
                lowerBound = leadTime.lowerBoundLeadTimeDays,
                upperBound = leadTime.upperBoundLeadTimeDays,
            ) ?: RetailerAssistantInt64Ranges.single(leadTime.leadTimeDays),
            nonReturnableReason = product.nonReturnableReason,
        )
    }

    private fun toOption(
        option: ProductOption,
        product: LayoutProduct,
        pricing: RetailerAssistantOptionPricer.ProductPricing,
        allowSalesWhenOutOfStock: Boolean,
    ): RetailerAssistantProduct.Option {
        val prices = option.token?.let { pricing.optionPricesByToken[it.toToken<PRODUCT_OPTION>()] }
        return RetailerAssistantProduct.Option(
            productOptionToken = option.token,
            name = option.displayName?.takeIf { it.isNotBlank() }
                ?: option.name?.takeIf { it.isNotBlank() }
                ?: option.variations
                    .joinToString(VARIATION_SEPARATOR) { it.value_.orEmpty() }
                    .takeIf { it.isNotBlank() },
            variations = option.variations,
            wholesalePrice = prices?.wholesalePrice,
            wholesalePromoPrice = prices?.wholesalePromoPrice,
            retailPrice = prices?.retailPrice,
            estimatedMarginBps = prices?.estimatedMarginBps,
            unitCountPerCartItem = option.unitCountPerCartItem,
            inStock = RetailerAssistantOptionStockCalculator.isInStock(option, allowSalesWhenOutOfStock),
            availableUnits = option.availableUnits,
            unitMultiplier = option.unitMultiplier,
            minOrderQuantity = RetailerAssistantOrderMinimums.optionMinOrderQuantity(option, product),
            measurements = option.measurements?.withPositiveUnitValues(),
            brandCode = option.brandCode,
            gtin = option.gtin,
            preorderable = option.isPreorder(),
        )
    }

    private fun Measurements.withPositiveUnitValues(): Measurements? {
        val hasMassUnit = massUnit != null && massUnit != MassUnit.MASS_UNIT_UNKNOWN
        val hasDistanceUnit = distanceUnit != null && distanceUnit != DistanceUnit.DISTANCE_UNIT_UNKNOWN
        val weight = weight?.takeIf { hasMassUnit && it > 0 }
        val length = length?.takeIf { hasDistanceUnit && it > 0 }
        val width = width?.takeIf { hasDistanceUnit && it > 0 }
        val height = height?.takeIf { hasDistanceUnit && it > 0 }
        val hasDistance = length != null || width != null || height != null
        if (weight == null && !hasDistance) return null
        return Measurements(
            massUnit = massUnit.takeIf { weight != null },
            weight = weight,
            distanceUnit = distanceUnit.takeIf { hasDistance },
            length = length,
            width = width,
            height = height,
        )
    }
}
