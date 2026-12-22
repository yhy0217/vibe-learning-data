package com.faire.catalogs.taxonomy

import com.faire.core.event.ServiceEventFixture
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.getTaxonomyTypeByEnglishNameOrNull
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.toTaxonomyType

private const val FAKE_TAXONOMY_TYPE_NAME = "Fake Taxonomy"

fun ServiceEventFixture.fakeTaxonomyType(): TaxonomyType {
    val event = getTaxonomyTypeByEnglishNameOrNull(FAKE_TAXONOMY_TYPE_NAME)
        ?: createTaxonomyType(name = FAKE_TAXONOMY_TYPE_NAME, groupName = "Fake Taxonomy Group")

    return event.toTaxonomyType()
}
