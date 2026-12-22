package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.proto.data.TaxonomyType

internal object CleanProductTypeValuesResolver {
    fun resolve(
        taxonomyTypes: List<TaxonomyType>,
        filterTokens: Set<Token<TAXONOMY_TYPE>>?,
    ): List<String> {
        return taxonomyTypes.asSequence()
            .filter { filterTokens.isNullOrEmpty() || filterTokens.contains(it.token!!.toToken()) }
            .mapNotNull { it.cleanName?.trim() }
            .distinct()
            .toList()
    }
}
