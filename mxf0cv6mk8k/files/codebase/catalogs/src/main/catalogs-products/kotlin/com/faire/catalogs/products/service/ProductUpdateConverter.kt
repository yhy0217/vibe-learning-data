@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.api.requireRequest
import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob
import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob.ValidatedProductUpdate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.SubmitProductBatchUpdateRequest

/**
 * Converts a [SubmitProductBatchUpdateRequest.ProductUpdate] proto into a validated
 * [ValidatedProductUpdate].
 *
 * The product token is supplied as [productToken] rather than read from
 * [SubmitProductBatchUpdateRequest.ProductUpdate.token] so this can be shared by callers where the
 * product is determined by a selection (e.g. the bulk-edit path) rather than carried on the proto.
 */
internal object ProductUpdateConverter {
    fun SubmitProductBatchUpdateRequest.ProductUpdate.toValidatedProductUpdate(
        productToken: Token<PRODUCT>,
    ): ValidatedProductUpdate {
        return ValidatedProductUpdate(
            token = productToken,
            options = options.map { optionUpdateProto ->
                requireRequest(optionUpdateProto.token != null) { "product option token cannot be null" }
                ProductBatchUpdateItemJob.ValidatedProductOptionUpdate(
                    token = optionUpdateProto.token!!.toToken(),
                    prices = optionUpdateProto.prices.ifEmpty { null },
                    patchPrices = optionUpdateProto.patchPrices == true,
                    measurements = optionUpdateProto.measurements,
                    patchMeasurements = optionUpdateProto.patchMeasurements == true,
                    onHandUnits = optionUpdateProto.onHandUnits,
                    patchOnHandUnits = optionUpdateProto.patchOnHandUnits == true,
                    brandCode = optionUpdateProto.brandCode,
                    patchBrandCode = optionUpdateProto.patchBrandCode == true,
                    gtin = optionUpdateProto.gtin,
                    patchGtin = optionUpdateProto.patchGtin == true,
                    fulfillmentBarcodes = optionUpdateProto.fulfillmentBarcodes,
                    patchFulfillmentBarcodes = optionUpdateProto.patchFulfillmentBarcodes == true,
                    tariffCode = optionUpdateProto.tariffCode,
                    patchTariffCode = optionUpdateProto.patchTariffCode == true,
                    orderabilityType = optionUpdateProto.orderabilityType,
                    patchOrderabilityType = optionUpdateProto.patchOrderabilityType == true,
                    expectedShipDate = optionUpdateProto.expectedShipDate,
                    patchExpectedShipDate = optionUpdateProto.patchExpectedShipDate == true,
                    expectedShipWindowDays = optionUpdateProto.expectedShipWindowDays,
                    patchExpectedShipWindowDays = optionUpdateProto.patchExpectedShipWindowDays == true,
                    stopSellingAt = optionUpdateProto.stopSellingAt,
                    patchStopSellingAt = optionUpdateProto.patchStopSellingAt == true,
                    backorderedUntilDate = optionUpdateProto.backorderedUntilDate,
                    patchBackorderedUntilDate = optionUpdateProto.patchBackorderedUntilDate == true,
                    caseMeasurements = optionUpdateProto.caseMeasurements,
                    patchCaseMeasurements = optionUpdateProto.patchCaseMeasurements == true,
                    images = optionUpdateProto.images,
                    patchImages = optionUpdateProto.patchImages == true,
                )
            },
            name = name,
            patchName = patchName == true,
            description = description,
            patchDescription = patchDescription == true,
            madeInCountry = madeInCountry,
            patchMadeInCountry = patchMadeInCountry == true,
            taxonomyTypeToken = taxonomyTypeToken,
            patchTaxonomyTypeToken = patchTaxonomyTypeToken == true,
            makerBestSeller = makerBestSeller,
            patchMakerBestSeller = patchMakerBestSeller == true,
            unitMultiplier = unitMultiplier,
            patchUnitMultiplier = patchUnitMultiplier == true,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            patchAllowSalesWhenOutOfStock = patchAllowSalesWhenOutOfStock == true,
            minOrderQuantity = minOrderQuantity,
            patchMinOrderQuantity = patchMinOrderQuantity == true,
            preorderable = preorderable,
            patchPreorderable = patchPreorderable == true,
            expectedShipDate = expectedShipDate,
            patchExpectedShipDate = patchExpectedShipDate == true,
            expectedShipWindowDays = expectedShipWindowDays,
            patchExpectedShipWindowDays = patchExpectedShipWindowDays == true,
            orderByDate = orderByDate,
            patchOrderByDate = patchOrderByDate == true,
            productInformation = productInformation.ifEmpty { null },
            patchProductInformation = patchProductInformation == true,
            attributeValues = attributeValues,
            patchAttributeValues = patchAttributeValues == true,
            variationAttributeValues = variationAttributeValues.ifEmpty { null },
            patchVariationAttributeValues = patchVariationAttributeValues == true,
            images = images,
            patchImages = patchImages == true,
            patchPerStyleMinOrderQuantity = patchPerStyleMinOrderQuantity == true,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            patchProductTags = patchProductTags == true,
            productTags = productTags,
            customizations = customizations,
            patchCustomizations = patchCustomizations == true,
            customizationsV2 = customizationsV2,
            leadTimeConfig = leadTimeConfig,
            patchLeadTimeConfig = patchLeadTimeConfig == true,
            geoRestrictions = geoRestrictions.takeIf { patchGeoRestrictions == true }.orEmpty(),
            patchGeoRestrictions = patchGeoRestrictions == true,
        )
    }
}
