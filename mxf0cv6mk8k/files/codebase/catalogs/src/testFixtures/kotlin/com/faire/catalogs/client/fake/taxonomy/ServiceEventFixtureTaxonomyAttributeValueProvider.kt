package com.faire.catalogs.client.fake.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.ServiceEventFixture
import com.faire.products.taxonomy.getAllTaxonomyAttributeValues
import com.faire.products.taxonomy.getAllTaxonomyAttributes
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * ServiceEventFixture-based implementation of TaxonomyAttributeValueProvider.
 * This is used in service tests where taxonomy data is managed through events.
 */
@Singleton
internal class ServiceEventFixtureTaxonomyAttributeValueProvider @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
) : TaxonomyAttributeValueProvider {
    override fun getAllTaxonomyAttributeValues(): Map<Token<TAXONOMY_ATTRIBUTE_VALUE>, TaxonomyAttributeValueEvent> {
        return serviceEventFixture.getAllTaxonomyAttributeValues()
            .filter { !it.deleted }
            .associateBy { it.token }
    }

    override fun getAllTaxonomyAttributes(): Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttributeEvent> {
        return serviceEventFixture.getAllTaxonomyAttributes()
            .filter { !it.deleted }
            .associateBy { it.token }
    }
}
