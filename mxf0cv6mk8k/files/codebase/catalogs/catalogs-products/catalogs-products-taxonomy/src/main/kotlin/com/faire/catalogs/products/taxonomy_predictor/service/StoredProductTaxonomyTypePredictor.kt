package com.faire.catalogs.products.taxonomy_predictor.service

import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
class StoredProductTaxonomyTypePredictor @Inject internal constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val wireAdapter: WireAdapter,
    private val productTaxonomyTypeUpdater: ProductTaxonomyTypeUpdater,
) {
    fun predictAndApply(
        productToken: Token<PRODUCT>,
        source: ProductCreationSource,
        overrideExistingTaxonomyType: Boolean,
    ) {
        val product = transactor.callPrimaryReadOnly { session ->
            val dbProduct = productFetcher.findByToken(session, productToken)

            TaxonomyTypePredictionProduct(
                token = dbProduct.token,
                // Get english name & description if available, otherwise get untranslated name & description.
                name = dbProduct.getNameForLocale(LocaleKey.ENGLISH),
                description = dbProduct.getDescriptionForLocale(LocaleKey.ENGLISH),
                taxonomyType = dbProduct.taxonomyType?.let { wireAdapter.toWire(it) },
                brandToken = dbProduct.brandToken,
                hasUserDefinedTaxonomyType = !overrideExistingTaxonomyType && dbProduct.taxonomyTypeToken != null,
                imageUrl = dbProduct.getWiredBestImage(wireAdapter)?.url,
            )
        }

        productTaxonomyTypeUpdater.applyPredictedTaxonomyType(
            product = product,
            productCreationSource = source,
        )
    }
}
