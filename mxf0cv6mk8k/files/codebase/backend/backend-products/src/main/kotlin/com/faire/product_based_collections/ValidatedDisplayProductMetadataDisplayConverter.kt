package com.faire.product_based_collections

import com.faire.address.toGeoConstraint
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.money.currencyUnit
import com.faire.core.money.times
import com.faire.product.GeoSpecificPricing
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DISPLAY_VALUE_RETAIL_PRICE_FACTOR = 2

@Singleton
internal class ValidatedDisplayProductMetadataDisplayConverter @Inject constructor(
    private val geoSpecificPricing: GeoSpecificPricing,
) {
    fun convert(
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        displayProductToCreate: ProductBasedCollectionPromoManager.ValidatedDisplayProductMetadata,
    ): DisplayProductCreateData {
        val displayCurrencyUnit = displayProductToCreate.value.currencyUnit()
        val priceGeoConstraint = geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(displayCurrencyUnit)

        return DisplayProductCreateData(
            brandToken = brandToken,
            collectionToken = collectionToken,
            name = displayProductToCreate.name,
            description = displayProductToCreate.description,
            price = ProductOption.Price(
                geoConstraint = priceGeoConstraint.toGeoConstraint(),
                wholesalePrice = displayProductToCreate.value,
                retailPrice = displayProductToCreate.value * DISPLAY_VALUE_RETAIL_PRICE_FACTOR,
            ),
            image = displayProductToCreate.image,
            measurements = displayProductToCreate.measurements,
            productSku = displayProductToCreate.sku,
        )
    }
}
