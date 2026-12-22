package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.CurrentUser
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.taxonomy.LayoutLocalizedTaxonomyFetcher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProductTaxonomyAttributeValues
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Produces the brand-tagged taxonomy attribute values for a product.
 *
 * This node has no monolith counterpart. In the monolith every info-section producer reads
 * `Product.attributeValues` straight off the already-wired product, but `LayoutProduct` does not carry attribute
 * values, so Layout must read them from the replicated `product_taxonomy_attribute_values` table instead — the
 * same substitution [TaxonomyAttributesProducer] already makes.
 *
 * It exists as its own producer rather than as a read inside each section so that the five sections which need
 * attribute values share one replica query instead of opening five identical ones.
 *
 * Brand-entered `strValue`s are translated into the viewer's locale, as the monolith's wired product carries them,
 * and keep the brand's text when no translation exists.
 */
@Singleton
internal class ProductTaxonomyAttributeValuesProducer @Inject constructor(
    private val transactor: Transactor,
    private val localizedProductDataProvider: LocalizedProductDataProvider,
    private val localizedTaxonomyFetcher: LayoutLocalizedTaxonomyFetcher,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>): List<ProductTaxonomyAttributeValues> {
        val localeKey = localeKeyProvider.get()

        val attributeValues = transactor.callReplicaReadOnly { session ->
            localizedTaxonomyFetcher.fetchProductTaxonomyAttributeValues(
                session = session,
                productTokens = listOf(productToken),
                localeKey = localeKey,
            )[productToken].orEmpty()
        }

        val translations = localizedProductDataProvider.fetchTaxonomyStrValueTranslations(
            productToken = productToken,
            stringIdentifiers = attributeValues.flatMap { it.strValueStringIdentifiers.filterNotNull() },
            localeKey = localeKey,
        )
        if (translations.isEmpty()) {
            return attributeValues.map { it.attributeValues }
        }

        return attributeValues.map {
            it.attributeValues.copy(values = it.translatedValues(translations))
        }
    }
}
