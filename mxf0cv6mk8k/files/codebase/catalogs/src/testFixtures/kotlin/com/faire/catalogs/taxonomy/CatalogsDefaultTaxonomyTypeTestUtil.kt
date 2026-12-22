package com.faire.catalogs.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.ServiceEventFixture
import com.faire.products.taxonomy.getTaxonomyTypeByEnglishNameOrNull
import com.faire.products.taxonomy.getTaxonomyTypeByToken
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.taxonomy.toTaxonomyType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class CatalogsDefaultTaxonomyTypeTestUtil @Inject internal constructor(
    private val taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils,
    private val serviceEventFixture: ServiceEventFixture,
) : DefaultTaxonomyTypeTestUtil {
    override fun getOrCreateDefaultTaxonomyType(createNonEnglishLocales: Boolean): Token<TAXONOMY_TYPE> {
        return taxonomyTypeTestUtils.createTaxonomyTypeWithName(
            taxonomyType = DefaultTaxonomyTypeTestUtil.Companion.DEFAULT_TAXONOMY_TYPE_NAME,
            taxonomyTypeGroupName = DefaultTaxonomyTypeTestUtil.Companion.DEFAULT_TAXONOMY_TYPE_GROUP_NAME,
            createNonEnglishLocales = createNonEnglishLocales,
        )
    }

    override fun getOrCreateTaxonomyTypeByEnglishName(englishName: String): TaxonomyType {
        val existingType = serviceEventFixture.getTaxonomyTypeByEnglishNameOrNull(englishName)?.toTaxonomyType()
        if (existingType != null) return existingType

        val createdTypeToken = taxonomyTypeTestUtils.createTaxonomyTypeWithName(
            taxonomyType = englishName,
            taxonomyTypeGroupName = DefaultTaxonomyTypeTestUtil.Companion.DEFAULT_TAXONOMY_TYPE_GROUP_NAME,
            createNonEnglishLocales = false,
        )
        return serviceEventFixture.getTaxonomyTypeByToken(createdTypeToken).toTaxonomyType()
    }
}
