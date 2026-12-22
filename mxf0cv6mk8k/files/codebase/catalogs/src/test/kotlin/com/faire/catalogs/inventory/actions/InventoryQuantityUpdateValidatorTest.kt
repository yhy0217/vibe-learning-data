package com.faire.catalogs.inventory.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.inventory.endpoint.InventoryQuantityUpdateValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class InventoryQuantityUpdateValidatorTest {
    @Test
    fun `throws bad request when both available and on hand quantities are set`() {
        assertThatThrownBy {
            InventoryQuantityUpdateValidator.requireNotBothAvailableAndOnHandSet(
                availableQuantities = mapOf("po_1" to 1L),
                onHandQuantities = mapOf("po_1" to 1L),
            )
        }.isBadRequest("Cannot set both on hand and available quantities")
    }

    @Test
    fun `does not throw when only available quantities are set`() {
        assertThatCode {
            InventoryQuantityUpdateValidator.requireNotBothAvailableAndOnHandSet(
                availableQuantities = mapOf("po_1" to 1L),
                onHandQuantities = mapOf<String, Long>(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `does not throw when only on hand quantities are set`() {
        assertThatCode {
            InventoryQuantityUpdateValidator.requireNotBothAvailableAndOnHandSet(
                availableQuantities = mapOf<String, Long>(),
                onHandQuantities = mapOf("po_1" to 1L),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `does not throw when neither quantities are set`() {
        assertThatCode {
            InventoryQuantityUpdateValidator.requireNotBothAvailableAndOnHandSet(
                availableQuantities = mapOf<String, Long>(),
                onHandQuantities = mapOf<String, Long>(),
            )
        }.doesNotThrowAnyException()
    }
}
