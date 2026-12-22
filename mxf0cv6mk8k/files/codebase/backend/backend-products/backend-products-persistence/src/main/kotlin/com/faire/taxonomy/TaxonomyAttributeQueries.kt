package com.faire.taxonomy

import com.faire.common.TokenType
import com.faire.persistence.EntityWithTokenQueries

object TaxonomyAttributeQueries : EntityWithTokenQueries<DbBackendTaxonomyAttribute, TokenType.TAXONOMY_ATTRIBUTE>(
    DbBackendTaxonomyAttribute::class.java,
)
