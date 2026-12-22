package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.attributes.ProductAttributeColumnIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class BulkProductsMigratingSharedSettingConfigurationModuleTest {

    @Test
    fun `staging and product configs have all the right keys`() {
        assertThat(BulkProductsMigratingSharedSettingConfigurationModule.PRODUCTION_ATTRIBUTE_MAP.keys)
            .containsExactlyElementsOf(BulkProductsMigratingSharedSettingConfigurationModule.STAGING_ATTRIBUTE_MAP.keys)

        assertThat(BulkProductsMigratingSharedSettingConfigurationModule.PRODUCTION_ATTRIBUTE_MAP.keys)
            .containsExactlyElementsOf(ProductAttributeColumnIdentifiers.IDENTIFIERS)
    }

    @Test
    fun `columns share an attribute in production exactly when they share one in staging`() {
        assertThat(columnsByAttribute(BulkProductsMigratingSharedSettingConfigurationModule.PRODUCTION_ATTRIBUTE_MAP))
            .containsExactlyInAnyOrderElementsOf(
                columnsByAttribute(BulkProductsMigratingSharedSettingConfigurationModule.STAGING_ATTRIBUTE_MAP),
            )
    }

    private fun columnsByAttribute(
        attributeMap: Map<ProductColumnIdentifier, Token<TAXONOMY_ATTRIBUTE>>,
    ): List<Set<ProductColumnIdentifier>> = attributeMap.entries
        .groupBy({ it.value }, { it.key })
        .values
        .map { it.toSet() }
}
