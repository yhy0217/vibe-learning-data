@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate

/**
 * Classifies product updates by whether they can change product sale state, orderability, or availability.
 *
 * The classifier is intentionally conservative: broad masks, option creates, and unknown fields all require
 * recomputation so only narrow metadata updates skip the product-wide option and prepack reads.
 */
internal object ProductUpdateRecomputationClassifier {
    fun requiresProductStateRecomputation(productUpdate: BrandProductUpdate): Boolean {
        val updatePaths = productUpdate.updateMask?.paths.orEmpty()
        if (updatePaths.isEmpty()) return true

        return updatePaths.any { path -> requiresProductStateRecomputation(productUpdate, path) }
    }

    private fun requiresProductStateRecomputation(
        productUpdate: BrandProductUpdate,
        path: String,
    ): Boolean {
        return when (path) {
            BrandProductUpdate::options.name -> productUpdate.options.isEmpty() ||
                productUpdate.options.any { optionUpdate -> optionUpdate.requiresProductStateRecomputation() }
            in SAFE_PRODUCT_UPDATE_FIELDS -> false
            else -> true
        }
    }

    private fun BrandProductOptionUpdate.requiresProductStateRecomputation(): Boolean {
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
        BrandProductOptionUpdate::brandCode.name,
        BrandProductOptionUpdate::caseMeasurements.name,
        BrandProductOptionUpdate::gtin.name,
        BrandProductOptionUpdate::idempotenceToken.name,
        BrandProductOptionUpdate::images.name,
        BrandProductOptionUpdate::measurements.name,
        BrandProductOptionUpdate::tariffCode.name,
    )
}
