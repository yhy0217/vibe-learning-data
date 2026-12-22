package com.faire.catalogs.products

import com.faire.catalogs.products.entities.ProductOptionUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatus.HasUpdates
import com.faire.catalogs.products.entities.ProductOptionUpdateStatus.NoUpdates
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductOptionUpdateStatusTest {
    @Test
    fun `from returns correct values`() {
        assertThat(ProductOptionUpdateStatus.from(hasUpdates = true)).isEqualTo(HasUpdates)
        assertThat(ProductOptionUpdateStatus.from(hasUpdates = false)).isEqualTo(NoUpdates)
    }

    @Test
    fun `NoUpdates merge always returns right`() {
        assertThat(ProductOptionUpdateStatus.entries).allSatisfy { expected ->
            assertThat(NoUpdates + expected)
                .isEqualTo(expected)
        }
    }

    @Test
    fun `HasUpdates merge always returns HasUpdates`() {
        assertThat(ProductOptionUpdateStatus.entries).allSatisfy { right ->
            assertThat(HasUpdates + right)
                .isEqualTo(HasUpdates)
        }
    }
}
