package com.faire.taxonomy

import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.persistence.EntityWithTokenQueries

object TaxonomyAttributeValueQueries :
    EntityWithTokenQueries<DbBackendTaxonomyAttributeValue, TAXONOMY_ATTRIBUTE_VALUE>(
        DbBackendTaxonomyAttributeValue::class.java,
    )
