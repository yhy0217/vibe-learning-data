package com.faire.catalogs.products.taxonomy_predictor.service

import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.products.taxonomy_predictor.ProductTaxonomyTypePredictor
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsProductTaxonomyTypePredictorDataLoader @Inject constructor(
    private val transactor: Transactor,
) : ProductTaxonomyTypePredictor.DataLoader {
    override fun getEnglishBrandData(brandToken: Token<BRAND>): TaxonomyTypePredictionBrand {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)

            // maxByOrNull will select the English description if available, otherwise use any available translation.
            val description = dbBrand.localizedData
                .filter { it.descriptionTranslation != null }
                .maxByOrNull { it.localeKey == LocaleKey.ENGLISH }
                ?.descriptionTranslation?.text.orEmpty()

            TaxonomyTypePredictionBrand(
                name = dbBrand.name,
                description = description,
            )
        }
    }
}
