package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.service.EffectiveLifecycleStateOrder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class EffectiveLifecycleStateOrderTest {
    @Test
    fun `CASE SQL ranks option-product pairs by effective lifecycle state`() {
        val optionColumn = "po_lifecycle_state"
        val productColumn = "p_lifecycle_state"

        // Rank 1 = PUBLISHED, 2 = UNPUBLISHED, 3 = DRAFT, 4 = SOFT_DELETED.
        // A PUBLISHED option under an UNPUBLISHED/DRAFT parent is demoted to that parent state.
        val expectedCase = """
            CASE
              WHEN ($optionColumn = 'PUBLISHED' AND $productColumn = 'PUBLISHED')
                OR ($optionColumn = 'PUBLISHED' AND $productColumn = 'SOFT_DELETED')
                THEN 1
              WHEN ($optionColumn = 'PUBLISHED' AND $productColumn = 'UNPUBLISHED')
                OR ($optionColumn = 'UNPUBLISHED' AND $productColumn = 'DRAFT')
                OR ($optionColumn = 'UNPUBLISHED' AND $productColumn = 'PUBLISHED')
                OR ($optionColumn = 'UNPUBLISHED' AND $productColumn = 'SOFT_DELETED')
                OR ($optionColumn = 'UNPUBLISHED' AND $productColumn = 'UNPUBLISHED')
                THEN 2
              WHEN ($optionColumn = 'DRAFT' AND $productColumn = 'DRAFT')
                OR ($optionColumn = 'DRAFT' AND $productColumn = 'PUBLISHED')
                OR ($optionColumn = 'DRAFT' AND $productColumn = 'SOFT_DELETED')
                OR ($optionColumn = 'DRAFT' AND $productColumn = 'UNPUBLISHED')
                OR ($optionColumn = 'PUBLISHED' AND $productColumn = 'DRAFT')
                THEN 3
              WHEN ($optionColumn = 'SOFT_DELETED' AND $productColumn = 'DRAFT')
                OR ($optionColumn = 'SOFT_DELETED' AND $productColumn = 'PUBLISHED')
                OR ($optionColumn = 'SOFT_DELETED' AND $productColumn = 'SOFT_DELETED')
                OR ($optionColumn = 'SOFT_DELETED' AND $productColumn = 'UNPUBLISHED')
                THEN 4
            END
        """.trimIndent()

        assertThat(
            EffectiveLifecycleStateOrder.buildOrderByCaseSql(
                optionColumn = optionColumn,
                productColumn = productColumn,
                ascending = true,
            ).normalizedSql(),
        ).isEqualTo("$expectedCase\nASC".normalizedSql())

        assertThat(
            EffectiveLifecycleStateOrder.buildOrderByCaseSql(
                optionColumn = optionColumn,
                productColumn = productColumn,
                ascending = false,
            ).normalizedSql(),
        ).isEqualTo("$expectedCase\nDESC".normalizedSql())
    }

    private fun String.normalizedSql(): String = trim().replace(Regex("\\s+"), " ")
}
