package com.faire.catalogs.client.fake.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyAttributeValueEvent

/**
 * Interface for accessing taxonomy attribute values in tests.
 * This abstraction allows different implementations:
 * - Backend tests: read from database
 * - Other service tests: read from ServiceEventFixture
 */
interface TaxonomyAttributeValueProvider {
    /**
     * Get all non-deleted taxonomy attribute values.
     */
    fun getAllTaxonomyAttributeValues(): Map<Token<TAXONOMY_ATTRIBUTE_VALUE>, TaxonomyAttributeValueEvent>

    fun getAllTaxonomyAttributes(): Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttributeEvent>
}
