package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.protos.activeCustomizations
import com.faire.core.protos.customizationsV2OrConverted
import com.faire.core.protos.findPrice
import com.faire.core.protos.getPriceGeoConstraintOrNull
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ChangedRowsDetector @Inject constructor(
    private val transactor: Transactor,
    private val inventoryQuantityReader: InventoryQuantityReader,
) {
    // Note: it does not detect changes in prepacks
    fun detect(
        originalProduct: Product,
        parseResult: ProductOrOptionDataParser.ParseResult,
    ): Set<Int> {
        if (parseResult.productAttributesModified || isProductUpdated(old = originalProduct, new = parseResult.product)) {
            return (parseResult.productOptionMapping.values + parseResult.prepackMapping.values).toSet()
        }

        val originalOptionTokens = originalProduct.options.mapNotNullToSet { it.token?.toToken<PRODUCT_OPTION>() }
        val readsInventory = parseResult.inventoryMapping.isNotEmpty() && originalOptionTokens.isNotEmpty()
        val originalInventoryQuantities = if (readsInventory) {
            transactor.callReplicaReadOnly { session ->
                inventoryQuantityReader.getQuantitiesInSession(session, originalOptionTokens)
            }.mapValues { it.value.onHand }
        } else {
            mapOf()
        }

        val updatedProductOptions = parseResult.product.options.filter { newOption ->
            val oldOption = originalProduct.getFirstOptionWithMatchingKey(newOption.key())
            val newOptionToken = newOption.token?.toToken<PRODUCT_OPTION>()

            val newInventoryQuantity = parseResult.inventoryMapping[newOption.key()]
            val isInventoryUpdated =
                newInventoryQuantity != null && newInventoryQuantity != originalInventoryQuantities[newOptionToken]

            // The product is "updated" if it didn't exist OR one of the product option fields changed OR inventory changed
            oldOption == null || isProductOptionUpdated(old = oldOption, new = newOption) || isInventoryUpdated
        }
        return updatedProductOptions.mapToSet { parseResult.productOptionMapping.getValue(it.key()) }
    }

    // Checks if there are any product level changes by comparing the two product's editable fields
    private fun isProductUpdated(old: Product, new: Product): Boolean {
        return (new.name != null && old.name != new.name) ||
            (new.description != null && old.description != new.description) ||
            (new.taxonomyType != null && old.taxonomyType?.name != new.taxonomyType!!.name) ||
            (new.lifecycleState != null && old.lifecycleState != new.lifecycleState) ||
            (new.unitMultiplier != null && old.unitMultiplier != new.unitMultiplier) ||
            (new.minOrderQuantity != null && old.minOrderQuantity != new.minOrderQuantity) ||
            (new.perStyleMinOrderQuantity != null && old.perStyleMinOrderQuantity != new.perStyleMinOrderQuantity) ||
            (new.madeInCountry != null && old.madeInCountry != new.madeInCountry) ||
            (new.preorderable != null && old.preorderable != new.preorderable) ||
            (new.expectedShipDate != old.expectedShipDate) ||
            (new.expectedShipWindowDays != old.expectedShipWindowDays) ||
            (new.orderByDate != old.orderByDate) ||
            // Images order matters
            (new.images.sortedBy { it.sequence }.map { it.url } != old.images.sortedBy { it.sequence }.map { it.url }) ||
            (old.images.count { it.type == Image.Type.HERO } > 1) ||
            (new.testerPrice != null && new.testerPrice != old.testerPrice) ||
            (new.testerPrices != old.testerPrices) ||
            (new.options.firstOrNull()?.hasTesters != old.options.firstOrNull()?.hasTesters) ||
            areWrittenCustomizationsUpdated(old = old, new = new) ||
            (new.makerBestSeller != old.makerBestSeller) ||
            (new.allowSalesWhenOutOfStock != old.allowSalesWhenOutOfStock) ||
            (new.translationOverrides.toSet() != old.translationOverrides.toSet())
    }

    private fun areWrittenCustomizationsUpdated(old: Product, new: Product): Boolean {
        val newCustomizationsV2 = new.customizationsV2
            ?: return areWrittenLegacyCustomizationsUpdated(old = old, new = new)
        val writtenTokens = newCustomizationsV2.customizations.mapNotNullToSet { it.token }
        val writtenExistingCustomizations = old.customizationsV2OrConverted()
            ?.comparableWrittenValues { it.token in writtenTokens }
        return newCustomizationsV2.comparableWrittenValues { true } != writtenExistingCustomizations
    }

    private fun areWrittenLegacyCustomizationsUpdated(old: Product, new: Product): Boolean {
        val writtenTokens = new.customizations.mapNotNullToSet { it.token }
        val writtenExistingCustomizations = old.activeCustomizations().filter { it.token in writtenTokens }
        return new.activeCustomizations() != writtenExistingCustomizations
    }

    // Checks if there are any option level changes by comparing the editable fields of the two options
    private fun isProductOptionUpdated(old: ProductOption, new: ProductOption): Boolean {
        return (new.brandCode != null && old.brandCode != new.brandCode) ||
            (new.gtin != old.gtin) ||
            (new.lifecycleState != Product.LifecycleState.PUBLISHED && old.lifecycleState != new.lifecycleState) ||
            (new.images.isNotEmpty() && old.images.isNotEmpty() && new.images.firstOrNull() != old.images.firstOrNull()) ||
            (new.tariffCode != old.tariffCode) ||
            // do individual checks of the measurement fields so that empty measurements are treated the same as null
            (new.measurements?.massUnit != old.measurements?.massUnit) ||
            (new.measurements?.weight != old.measurements?.weight) ||
            (new.measurements?.distanceUnit != old.measurements?.distanceUnit) ||
            (new.measurements?.length != old.measurements?.length) ||
            (new.measurements?.width != old.measurements?.width) ||
            (new.measurements?.height != old.measurements?.height) ||
            // do individual checks of the measurement fields so that empty measurements are treated the same as null
            (new.caseMeasurements?.massUnit != old.caseMeasurements?.massUnit) ||
            (new.caseMeasurements?.weight != old.caseMeasurements?.weight) ||
            (new.caseMeasurements?.distanceUnit != old.caseMeasurements?.distanceUnit) ||
            (new.caseMeasurements?.length != old.caseMeasurements?.length) ||
            (new.caseMeasurements?.width != old.caseMeasurements?.width) ||
            (new.caseMeasurements?.height != old.caseMeasurements?.height) ||
            (new.backorderedUntilDate != old.backorderedUntilDate) ||
            (new.orderabilityType != null && old.orderabilityType != new.orderabilityType) ||
            (new.expectedShipDate != old.expectedShipDate) ||
            (new.expectedShipWindowDays != null && new.expectedShipWindowDays != old.expectedShipWindowDays) ||
            (new.stopSellingAt != old.stopSellingAt) ||
            hasUserUpdatedProductPrice(old, new)
    }

    private fun hasUserUpdatedProductPrice(old: ProductOption, new: ProductOption): Boolean {
        return new.prices.size != old.prices.size || new.prices.any { newPrice ->
            val oldPrice = old.findPrice(newPrice.getPriceGeoConstraintOrNull()!!) ?: return true

            (
                oldPrice.wholesalePrice?.withZeroDefault() != newPrice.wholesalePrice
                    || oldPrice.retailPrice?.withZeroDefault() != newPrice.retailPrice
                )
        }
    }
}

private fun FaireMoney.withZeroDefault(): FaireMoney {
    return this.takeUnless { it.amountCents == null } ?: copy(amountCents = 0L)
}

private fun ProductCustomizationsV2.comparableWrittenValues(
    isWritten: (ProductCustomizationV2) -> Boolean,
): ProductCustomizationsV2 = copy(
    brandToken = null,
    additionalPromoCharge = null,
    additionalCharge = null,
    customizations = customizations.filter { it.active != false && isWritten(it) },
)
