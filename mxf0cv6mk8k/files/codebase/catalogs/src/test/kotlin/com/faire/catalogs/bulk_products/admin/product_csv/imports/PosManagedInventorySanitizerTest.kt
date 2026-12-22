package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.PosManagedInventorySanitizer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CSV_IMPORT)
internal class PosManagedInventorySanitizerTest {

    @Test
    fun `hasImportedInventory is true when any option carries available units`() {
        val product = Product(
            options = listOf(
                ProductOption(token = "po_1", availableUnits = null),
                ProductOption(token = "po_2", availableUnits = 5L),
            ),
        )

        assertThat(PosManagedInventorySanitizer.hasImportedInventory(product)).isTrue()
    }

    @Test
    fun `hasImportedInventory is false when no option carries available units`() {
        val product = Product(
            options = listOf(
                ProductOption(token = "po_1", availableUnits = null),
                ProductOption(token = "po_2", availableUnits = null),
            ),
        )

        assertThat(PosManagedInventorySanitizer.hasImportedInventory(product)).isFalse()
    }

    @Test
    fun `stripImportedInventory clears available units on existing options to leave POS inventory untouched`() {
        val product = Product(
            token = "p_1",
            options = listOf(ProductOption(token = "po_existing", availableUnits = 9L)),
        )

        val sanitized = PosManagedInventorySanitizer.stripImportedInventory(product)

        assertThat(sanitized.options.single().availableUnits).isNull()
    }

    @Test
    fun `stripImportedInventory forces zero available units on new options to avoid untracked inventory`() {
        val product = Product(
            options = listOf(ProductOption(token = null, availableUnits = 9L)),
        )

        val sanitized = PosManagedInventorySanitizer.stripImportedInventory(product)

        // New options (no token) become tracked-but-out-of-stock rather than null (which catalogs
        // would treat as "untracked" / always purchasable).
        assertThat(sanitized.options.single().availableUnits).isEqualTo(0L)
    }

    @Test
    fun `stripImportedInventory handles a mix of new and existing options`() {
        val product = Product(
            token = "p_1",
            options = listOf(
                ProductOption(token = "po_existing", availableUnits = 9L),
                ProductOption(token = null, availableUnits = 3L),
            ),
        )

        val sanitized = PosManagedInventorySanitizer.stripImportedInventory(product)

        assertThat(sanitized.options.first { it.token == "po_existing" }.availableUnits).isNull()
        assertThat(sanitized.options.first { it.token == null }.availableUnits).isEqualTo(0L)
    }
}
