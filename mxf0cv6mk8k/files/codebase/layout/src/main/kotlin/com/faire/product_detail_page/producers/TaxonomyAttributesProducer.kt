package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.session.CurrentUser
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.layout.taxonomy.LayoutLocalizedTaxonomyFetcher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.TaxonomyAttribute
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Produces the taxonomy attributes tagged on a product, keyed by attribute token.
 *
 * Unlike the monolith producer, which derives the attribute tokens from `Product.attributeValues` on the
 * already-wired product, `LayoutProduct` carries no attribute values, so this reads them from the layout
 * replica instead. Both reads happen in one replica transaction, so the result matches what the monolith's cached
 * lookup returns for every field the layout replica carries.
 */
@Singleton
internal class TaxonomyAttributesProducer @Inject constructor(
    private val transactor: Transactor,
    private val localizedTaxonomyFetcher: LayoutLocalizedTaxonomyFetcher,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>): Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute> {
        val localeKey = localeKeyProvider.get()

        return transactor.callReplicaReadOnly { session ->
            val attributeTokens = TaxonomyQueries.getBrandTaggedTaxonomyAttributeTokens(
                session = session,
                productTokens = listOf(productToken),
            )

            localizedTaxonomyFetcher.fetchTaxonomyAttributes(
                session = session,
                tokens = attributeTokens,
                localeKey = localeKey,
            )
        }
    }
}
