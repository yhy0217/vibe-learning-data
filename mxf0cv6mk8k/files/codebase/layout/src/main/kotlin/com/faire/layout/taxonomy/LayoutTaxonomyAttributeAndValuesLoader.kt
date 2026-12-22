package com.faire.layout.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.layout.persistence.DbTaxonomyAttribute
import com.faire.layout.persistence.DbTaxonomyAttributeValue
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandTooltip
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeAndValues
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.taxonomy.TaxonomyAttributeAndValuesLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Values are mapped untranslated, matching the monolith's `RealTaxonomyLoader.getAttributeAndValues`, which uses the
 * plain wire adapter rather than the locale-specific one. `DbTaxonomyAttributeValue.localizedData` is deliberately
 * not consulted.
 */
@Singleton
internal class LayoutTaxonomyAttributeAndValuesLoader @Inject constructor(
    private val transactor: Transactor,
) : TaxonomyAttributeAndValuesLoader {
    override fun getAttributeAndValues(attributeToken: Token<TAXONOMY_ATTRIBUTE>): TaxonomyAttributeAndValues {
        return transactor.callReplicaReadOnly { session ->
            val dbAttribute = TaxonomyQueries.getAttributesByToken(
                session = session,
                tokens = listOf(attributeToken),
                eagerLoadAttributeValues = true,
            )
                .single()

            TaxonomyAttributeAndValues(
                attribute = dbAttribute.toProto(),
                // Already filtered to non-deleted and ordered by sequence on the association.
                values = dbAttribute.taxonomyAttributeValues.map { it.toProto() },
            )
        }
    }

    private fun DbTaxonomyAttribute.toProto(): TaxonomyAttribute {
        return TaxonomyAttribute(
            token = token.id,
            slug = slug.id,
            name = name,
            isFilterable = isFilterable,
            type = type,
            supportedTargets = supportedTargets,
            productVariationType = productVariationType,
            displayOnProductPage = displayOnProductPage,
            displayAsPill = displayAsPill,
            maxNumberOfValues = maxNumberOfValues,
            valueUpperLimit = valueUpperLimit,
            valueLowerLimit = valueLowerLimit,
            numberOfFractionalDigits = numberOfFractionalDigits,
            uniqueAdminDisplayName = uniqueAdminDisplayName,
            dataSource = dataSource,
            brandTooltip = brandTooltipMessage?.let { BrandTooltip(message = it) },
        )
    }

    private fun DbTaxonomyAttributeValue.toProto(): TaxonomyAttributeValue {
        return TaxonomyAttributeValue(
            token = token.id,
            slug = slug.id,
            value_ = value,
            taxonomyAttributeToken = taxonomyAttributeToken.id,
            sequence = sequence.toLong(),
        )
    }
}
