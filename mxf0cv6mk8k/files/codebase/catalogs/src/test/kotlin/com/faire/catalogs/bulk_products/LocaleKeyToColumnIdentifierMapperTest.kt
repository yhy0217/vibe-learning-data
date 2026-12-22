package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_DANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_POLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_DANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_POLISH
import com.faire.catalogs.bulk_products.service.LocaleKeyToColumnIdentifierMapper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class LocaleKeyToColumnIdentifierMapperTest {
    @Test
    fun `Polish maps to the Polish product name and description columns`() {
        assertThat(LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(LocaleKey.POLISH))
            .isEqualTo(PRODUCT_NAME_POLISH)
        assertThat(
            LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductDescriptionColumnIdentifier(LocaleKey.POLISH),
        ).isEqualTo(PRODUCT_DESCRIPTION_POLISH)
    }

    @Test
    fun `Danish still maps to the Danish product name and description columns`() {
        assertThat(LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(LocaleKey.DANISH))
            .isEqualTo(PRODUCT_NAME_DANISH)
        assertThat(
            LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductDescriptionColumnIdentifier(LocaleKey.DANISH),
        ).isEqualTo(PRODUCT_DESCRIPTION_DANISH)
    }

    @Test
    fun `locales without a localized column map to null`() {
        assertThat(LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(LocaleKey.RAW))
            .isNull()
        assertThat(LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductDescriptionColumnIdentifier(LocaleKey.RAW))
            .isNull()
    }
}
