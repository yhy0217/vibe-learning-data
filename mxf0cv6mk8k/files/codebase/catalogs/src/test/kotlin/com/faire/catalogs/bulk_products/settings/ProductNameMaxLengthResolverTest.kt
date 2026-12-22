package com.faire.catalogs.bulk_products.settings

import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductNameMaxLengthResolverTest {
    private val settings: Settings = mockk()
    private val resolver = ProductNameMaxLengthResolver(settings)
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `returns catalog max length when core improvements are enabled`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true

        assertThat(resolver.maxLength(brandToken)).isEqualTo(NAME_MAX_LENGTH)
    }

    @Test
    fun `returns legacy max length when core improvements are disabled`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns false

        assertThat(resolver.maxLength(brandToken)).isEqualTo(ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH)
    }

    @Test
    fun `returns legacy max length when brand token is missing`() {
        assertThat(resolver.maxLength(null)).isEqualTo(ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH)
    }
}
