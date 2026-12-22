package com.faire.catalogs.prepack.service

import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate

/**
 * Classifies product updates by whether they can invalidate existing published prepacks.
 *
 * The classifier is intentionally conservative: broad masks, option creates, and unknown fields all require
 * validation so new product-update behavior does not silently bypass prepack invariants.
 */
internal object ProductPrepackValidationUpdateClassifier {
    fun requiresPublishedPrepackValidation(productUpdate: BrandProductUpdate): Boolean {
        val updatePaths = productUpdate.updateMask?.paths.orEmpty()
        if (updatePaths.isEmpty()) return true

        return updatePaths.any { path -> requiresPublishedPrepackValidation(productUpdate, path) }
    }

    private fun requiresPublishedPrepackValidation(
        productUpdate: BrandProductUpdate,
        path: String,
    ): Boolean {
        return when (path) {
            BrandProductUpdate::options.name -> productUpdate.options.isEmpty() ||
                productUpdate.options.any { optionUpdate -> optionUpdate.requiresPublishedPrepackValidation() }
            in SAFE_PRODUCT_UPDATE_FIELDS -> false
            else -> true
        }
    }

    private fun BrandProductOptionUpdate.requiresPublishedPrepackValidation(): Boolean {
        if (token == null) return true

        val updatePaths = updateMask?.paths.orEmpty()
        if (updatePaths.isEmpty()) return true

        return updatePaths.any { path -> path !in SAFE_OPTION_UPDATE_FIELDS }
    }

    private val SAFE_PRODUCT_UPDATE_FIELDS = setOf(
        BrandProductUpdate::attributeValues.name,
        BrandProductUpdate::createdWith.name,
        BrandProductUpdate::description.name,
        BrandProductUpdate::idempotenceToken.name,
        BrandProductUpdate::images.name,
        BrandProductUpdate::madeInCountry.name,
        BrandProductUpdate::makerBestSeller.name,
        BrandProductUpdate::makerRelativePosition.name,
        BrandProductUpdate::name.name,
        BrandProductUpdate::productInformation.name,
        BrandProductUpdate::shortDescription.name,
        BrandProductUpdate::taxonomyType.name,
        BrandProductUpdate::translationOverrides.name,
        BrandProductUpdate::url.name,
    )

    private val SAFE_OPTION_UPDATE_FIELDS = setOf(
        BrandProductOptionUpdate::availableUnits.name,
        BrandProductOptionUpdate::brandCode.name,
        BrandProductOptionUpdate::caseMeasurements.name,
        BrandProductOptionUpdate::gtin.name,
        BrandProductOptionUpdate::idempotenceToken.name,
        BrandProductOptionUpdate::images.name,
        BrandProductOptionUpdate::measurements.name,
        BrandProductOptionUpdate::tariffCode.name,
    )
}
