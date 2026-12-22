package com.faire.catalogs.taxonomy.service

import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.taxonomy.service.CatalogTaxonomyAttributeFetcher
import com.faire.common.toSlug
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeAndValues
import com.faire.proto.data.TaxonomyAttributeValue
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
class RequirableProductAttributesReader @Inject internal constructor(
    private val transactor: Transactor,
    private val taxonomyAttributeFetcher: CatalogTaxonomyAttributeFetcher,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) {
    fun getAttributesAndValuesBySlugs(slugs: Set<String>): List<TaxonomyAttributeAndValues> {
        if (slugs.isEmpty()) return listOf()
        val localeKey = localeKeyProvider.get()
        return transactor.callReplicaReadOnly { session ->
            val attributes = TaxonomyAttributeQueries.findActiveBySlugs(
                session = session,
                slugs = slugs.map { it.toSlug() },
            )

            val names = taxonomyAttributeFetcher.getLocalizedAttributeNames(session, attributes, localeKey)
            val valueTexts = taxonomyAttributeFetcher.getLocalizedValueTexts(
                session = session,
                values = attributes.flatMap { it.taxonomyAttributeValues },
                localeKey = localeKey,
            )

            attributes.map { attribute ->
                TaxonomyAttributeAndValues(
                    attribute = TaxonomyAttribute(
                        token = attribute.token.id,
                        slug = attribute.slug.id,
                        name = names.getValue(attribute.token),
                    ),
                    values = attribute.taxonomyAttributeValues.map { value ->
                        TaxonomyAttributeValue(
                            token = value.token.id,
                            slug = value.slug.id,
                            value_ = valueTexts.getValue(value.token),
                            taxonomyAttributeToken = value.taxonomyAttributeToken.id,
                        )
                    },
                )
            }
        }
    }
}
