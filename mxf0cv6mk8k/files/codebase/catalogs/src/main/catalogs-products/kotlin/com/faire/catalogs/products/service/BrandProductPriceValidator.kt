package com.faire.catalogs.products.service

import com.faire.catalogs.products.validation.service.ValidatedOptionPrice
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.product.BrandProductOptionUpdate

internal interface BrandProductPriceValidator {
    /**
     * Custom products are created in Brand Invoicing tool to create customizable line items.
     * They need very little validation.
     */
    fun validateCustomProductOptionPrice(
        productOption: BrandProductOptionUpdate,
        updateMask: FieldMaskTree<BrandProductOptionUpdate>,
    ): Map<PriceGeoConstraint, ValidatedOptionPrice>

    fun validateProductOptionPrices(
        productOption: BrandProductOptionUpdate,
        validatePriceContents: ValidatePriceContents,
        updateMask: FieldMaskTree<BrandProductOptionUpdate>,
    ): Map<PriceGeoConstraint, ValidatedOptionPrice>

    fun validateCustomizationCharges(customization: ProductCustomization)

    fun validatePrices(
        prices: List<Price>,
        validatePriceContents: ValidatePriceContents,
    ): Map<PriceGeoConstraint, ValidatedOptionPrice>

    /**
     * Validates the structure of the price, and that prices are within our min/max price bounds
     * If [validateContents] is true, it also validates that this is a supported GeoConstraint for this [brandToken]
     */
    fun validatePrice(
        price: Price,
        validatePriceContents: ValidatePriceContents,
    ): ValidatedOptionPrice
}
