@file:TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)

package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.retailers.internal_service.InternalProductOption.Price

internal fun Product.toInternalProduct(): InternalProduct {
    return InternalProduct(
        token = token,
        createdAt = createdAt,
        updatedAt = updatedAt,
        idempotenceToken = idempotenceToken,
        name = name,
        description = description,
        lifecycleState = lifecycleState,
        variationMap = variationMap,
        images = images,
        unitMultiplier = unitMultiplier,
        madeInCountry = madeInCountry?.let { ISO3166Alpha3.valueOf(it) },
        options = options.map { option ->
            InternalProductOption(
                token = option.token,
                createdAt = option.createdAt,
                updatedAt = option.updatedAt,
                productToken = token,
                idempotenceToken = option.idempotenceToken,
                name = option.name,
                variations = option.variations.map { variation ->
                    InternalProductOption.Variation(
                        name = variation.name,
                        value_ = variation.value_,
                    )
                },
                images = option.images,
                sku = option.brandCode,
                lifecycleState = option.lifecycleState,
                prices = option.prices.map { price ->
                    Price(
                        wholesalePrice = price.wholesalePrice,
                        retailPrice = price.retailPrice,
                    )
                },
                tariffCode = option.tariffCode,
                hasTesters = option.hasTesters,
                weight = option.measurements?.weight,
                massUnit = option.measurements?.massUnit,
                orderabilityType = option.orderabilityType,
                expectedShipDate = option.expectedShipDate,
                expectedShipWindowDays = option.expectedShipWindowDays,
                stopSellingAt = option.stopSellingAt,
            )
        },
    )
}
