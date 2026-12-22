package com.faire.catalogs.products.jobs

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.seedMap
import com.faire.localization.LocaleKey
import com.faire.product.ProductCreationSource
import com.faire.proto.data.BrandProductTag
import com.faire.proto.data.Image
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.Measurements
import com.google.inject.Key

/**
 * Job for updating a product and its options in a batch operation.
 */
@TagProductArea(ProductArea.BULK_ACTIONS)
internal data class ProductBatchUpdateItemJob(
    val batchOperationToken: Token<BATCH_OPERATION>,
    val validatedProductUpdate: ValidatedProductUpdate,
    val localeKey: LocaleKey?,
    val productCreationSource: ProductCreationSource?,
) : MqJob {
    override fun seedMap(): Map<Key<*>, Any> = localeKey?.seedMap() ?: mapOf()

    /**
     * The queued patch for a product and its options. The Gson data-class adapter applies constructor
     * defaults so jobs queued by the old reflective adapter leave geo restrictions untouched.
     */
    data class ValidatedProductUpdate(
        val token: Token<PRODUCT>,
        val options: List<ValidatedProductOptionUpdate>,

        /** Cannot patch nulls */
        val name: String?,
        val patchName: Boolean,

        /** Cannot patch nulls */
        val description: String?,
        val patchDescription: Boolean,

        /** Can patch nulls */
        val madeInCountry: String?,
        val patchMadeInCountry: Boolean,

        /** Cannot patch nulls */
        val taxonomyTypeToken: String?,
        val patchTaxonomyTypeToken: Boolean,

        /** Cannot patch nulls */
        val makerBestSeller: Boolean?,
        val patchMakerBestSeller: Boolean,

        /** Cannot patch nulls */
        val unitMultiplier: Long?,
        val patchUnitMultiplier: Boolean,

        /** Cannot patch nulls */
        val allowSalesWhenOutOfStock: Boolean?,
        val patchAllowSalesWhenOutOfStock: Boolean,

        /** Cannot patch nulls */
        val minOrderQuantity: Long?,
        val patchMinOrderQuantity: Boolean,

        /** Cannot patch nulls */
        val preorderable: Boolean?,
        val patchPreorderable: Boolean,

        /** Can patch nulls */
        val expectedShipDate: Long?,
        val patchExpectedShipDate: Boolean,

        /** Can patch nulls */
        val expectedShipWindowDays: Long?,
        val patchExpectedShipWindowDays: Boolean,

        /** Can patch nulls */
        val orderByDate: Long?,
        val patchOrderByDate: Boolean,

        /** Cannot patch empty list */
        val productInformation: List<ProductInformation>?,
        val patchProductInformation: Boolean,

        /** Can patch empty list */
        val attributeValues: List<ProductTaxonomyAttributeValues>,
        val patchAttributeValues: Boolean,

        /** Cannot patch empty list */
        val variationAttributeValues: List<ProductVariationMapTaxonomyAttributes>?,
        val patchVariationAttributeValues: Boolean,

        /** Cannot patch empty images */
        val images: List<Image>,
        val patchImages: Boolean,

        /** Cannot patch nulls */
        val patchPerStyleMinOrderQuantity: Boolean,
        val perStyleMinOrderQuantity: Long?,

        /** Can patch empty list */
        val productTags: List<BrandProductTag>,
        val patchProductTags: Boolean,

        /** Can patch empty list */
        val customizations: List<ProductCustomization> = listOf(),
        val patchCustomizations: Boolean = false,
        val customizationsV2: ProductCustomizationsV2? = null,

        /** Can patch nulls */
        val leadTimeConfig: ProductLeadTimeConfig? = null,
        val patchLeadTimeConfig: Boolean = false,

        /** The flag distinguishes a request to clear the list from an older job with no geo patch. */
        val geoRestrictions: List<GeoConstraint> = listOf(),
        val patchGeoRestrictions: Boolean = false,
    ) {
        init {
            requireNonNullPatch(patchName, name) { "name" }
            requireNonNullPatch(patchDescription, description) { "description" }
            requireNullablePatch(patchMadeInCountry, madeInCountry) { "madeInCountry" }
            requireNonNullPatch(patchTaxonomyTypeToken, taxonomyTypeToken) { "taxonomyTypeToken" }
            requireNonNullPatch(patchMakerBestSeller, makerBestSeller) { "makerBestSeller" }
            requireNonNullPatch(patchUnitMultiplier, unitMultiplier) { "unitMultiplier" }
            requireNonNullPatch(patchAllowSalesWhenOutOfStock, allowSalesWhenOutOfStock) { "allowSalesWhenOutOfStock" }
            requireNonNullPatch(patchMinOrderQuantity, minOrderQuantity) { "minOrderQuantity" }
            requireNonNullPatch(patchPreorderable, preorderable) { "preorderable" }
            requireNullablePatch(patchExpectedShipDate, expectedShipDate) { "expectedShipDate" }
            requireNullablePatch(patchExpectedShipWindowDays, expectedShipWindowDays) { "expectedShipWindowDays" }
            requireNullablePatch(patchOrderByDate, orderByDate) { "orderByDate" }
            requireNonEmptyListPatch(patchProductInformation, productInformation) { "productInformation" }
            requireEmptyListPatch(patchProductTags, productTags) { "productTags" }
            requireEmptyListPatch(patchAttributeValues, attributeValues) { "attributeValues" }
            requireNonNullPatch(patchVariationAttributeValues, variationAttributeValues) { "variationAttributeValues" }
            requireNonNullPatch(patchPerStyleMinOrderQuantity, perStyleMinOrderQuantity) { "perStyleMinOrderQuantity" }
            requireEmptyListPatch(patchCustomizations, customizations) { "customizations" }
            requireNullablePatch(patchCustomizations, customizationsV2) { "customizationsV2" }
            requireNullablePatch(patchLeadTimeConfig, leadTimeConfig) { "leadTimeConfig" }
            requireEmptyListPatch(patchGeoRestrictions, geoRestrictions) { "geoRestrictions" }
            requireMutuallyExclusivePatching(patchMinOrderQuantity, patchPerStyleMinOrderQuantity) {
                "Cannot update both MOQ and open sizing MOQ"
            }
            requireMutuallyExclusivePatching(patchPerStyleMinOrderQuantity, patchUnitMultiplier) {
                "Cannot update both open sizing MOQ and unit multiplier"
            }
        }

        // Job logging uses toString(); keep the contents of the patch out of it.
        override fun toString(): String = "ValidatedProductUpdate(token=$token)"
    }

    /**
     * Contains all the validated updates for a product option.
     */
    class ValidatedProductOptionUpdate(
        val token: Token<PRODUCT_OPTION>,

        /** Cannot patch empty list, data is merged by geo constraint */
        val prices: List<ProductOption.Price>?,
        val patchPrices: Boolean,

        /** Cannot patch nulls */
        val measurements: Measurements?,
        val patchMeasurements: Boolean,

        /** Can patch nulls */
        val onHandUnits: Long? = null,
        val patchOnHandUnits: Boolean = false,

        /** Cannot patch nulls */
        val brandCode: String?,
        val patchBrandCode: Boolean,

        /** Can patch nulls */
        val gtin: String?,
        val patchGtin: Boolean = false,

        /** Can patch nulls */
        val fulfillmentBarcodes: List<String> = listOf(),
        val patchFulfillmentBarcodes: Boolean = false,

        /** Can patch nulls */
        val tariffCode: String?,
        val patchTariffCode: Boolean,

        /** Cannot patch nulls */
        val orderabilityType: ProductOption.OrderabilityType?,
        val patchOrderabilityType: Boolean,

        /** Can patch nulls */
        val expectedShipDate: Long?,
        val patchExpectedShipDate: Boolean,

        /** Can patch nulls */
        val expectedShipWindowDays: Long?,
        val patchExpectedShipWindowDays: Boolean,

        /** Can patch nulls */
        val stopSellingAt: Long?,
        val patchStopSellingAt: Boolean,

        /** Can patch nulls */
        val backorderedUntilDate: Long?,
        val patchBackorderedUntilDate: Boolean,

        /** Cannot patch nulls */
        val caseMeasurements: Measurements?,
        val patchCaseMeasurements: Boolean,

        /** Empty list results in deletion of all images */
        val images: List<Image>,
        val patchImages: Boolean,
    ) {
        init {
            requireNonEmptyListPatch(patchPrices, prices) { "prices" }
            requireNonNullPatch(patchMeasurements, measurements) { "measurements" }
            requireNullablePatch(patchOnHandUnits, onHandUnits) { "onHandUnits" }
            requireNonNullPatch(patchBrandCode, brandCode) { "brandCode" }
            requireNullablePatch(patchGtin, gtin) { "gtin" }
            requireEmptyListPatch(patchFulfillmentBarcodes, fulfillmentBarcodes) { "fulfillmentBarcodes" }
            requireNullablePatch(patchTariffCode, tariffCode) { "tariffCode" }
            requireNonNullPatch(patchOrderabilityType, orderabilityType) { "orderabilityType" }
            requireNullablePatch(patchExpectedShipDate, expectedShipDate) { "expectedShipDate" }
            requireNullablePatch(patchExpectedShipWindowDays, expectedShipWindowDays) { "expectedShipWindowDays" }
            requireNullablePatch(patchStopSellingAt, stopSellingAt) { "stopSellingAt" }
            requireNullablePatch(patchBackorderedUntilDate, backorderedUntilDate) { "backorderedUntilDate" }
            requireNonNullPatch(patchCaseMeasurements, caseMeasurements) { "caseMeasurements" }
        }
    }
}

private fun requireNonNullPatch(patchFlag: Boolean, value: Any?, name: () -> String) {
    if (patchFlag) {
        requireRequest(value != null) { "${name()} cannot be null when patching" }
    } else {
        requireRequest(value == null) { "${name()} must be null when not patching" }
    }
}

private fun requireNullablePatch(patchFlag: Boolean, value: Any?, name: () -> String) {
    if (!patchFlag) {
        requireRequest(value == null) { "${name()} must be null when not patching" }
    }
}

private fun requireNonEmptyListPatch(patchFlag: Boolean, value: List<*>?, name: () -> String) {
    if (patchFlag) {
        requireRequest(value != null && value.isNotEmpty()) { "${name()} cannot be empty when patching" }
    } else {
        requireRequest(value == null) { "${name()} must be null when not patching" }
    }
}

private fun requireEmptyListPatch(patchFlag: Boolean, value: List<*>, name: () -> String) {
    if (!patchFlag) {
        requireRequest(value.isEmpty()) { "${name()} must be empty when not patching" }
    }
}

private fun requireMutuallyExclusivePatching(patchFlag: Boolean, otherPatchFlag: Boolean, errorMessage: () -> String) {
    requireRequest(!(patchFlag && otherPatchFlag), errorMessage)
}
