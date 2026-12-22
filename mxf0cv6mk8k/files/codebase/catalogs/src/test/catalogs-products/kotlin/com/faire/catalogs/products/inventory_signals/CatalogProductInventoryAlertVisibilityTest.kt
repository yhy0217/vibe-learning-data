package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.inventory_signals.service.isPublishedAndNotDeleted
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class CatalogProductInventoryAlertVisibilityTest {

    @Test
    fun `published and not deleted products are alertable`() {
        val product = mockk<DbCatalogProduct> {
            every { states } returns mockk {
                every { isDeleted } returns false
                every { isPublished } returns true
            }
        }
        assertThat(product.isPublishedAndNotDeleted()).isTrue()
    }

    @Test
    fun `deleted products are not alertable`() {
        val product = mockk<DbCatalogProduct> {
            every { states } returns mockk {
                every { isDeleted } returns true
                every { isPublished } returns true
            }
        }
        assertThat(product.isPublishedAndNotDeleted()).isFalse()
    }

    @Test
    fun `unpublished products are not alertable`() {
        val product = mockk<DbCatalogProduct> {
            every { states } returns mockk {
                every { isDeleted } returns false
                every { isPublished } returns false
            }
        }
        assertThat(product.isPublishedAndNotDeleted()).isFalse()
    }
}
