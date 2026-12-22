// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.taxonomy_predictor

import com.faire.brand.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.products.taxonomy_predictor.ProductTaxonomyTypePredictor
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BackendProductTaxonomyTypePredictorDataLoader @Inject constructor(
    private val transactor: Transactor,
) : ProductTaxonomyTypePredictor.DataLoader {
    override fun getEnglishBrandData(brandToken: Token<BRAND>): TaxonomyTypePredictionBrand {
        return transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            val localizedData = dbBrand.getDataForLocale(LocaleKey.ENGLISH)
            TaxonomyTypePredictionBrand(
                name = dbBrand.name,
                description = localizedData?.descriptionTranslation?.text ?: dbBrand.description,
            )
        }
    }
}
