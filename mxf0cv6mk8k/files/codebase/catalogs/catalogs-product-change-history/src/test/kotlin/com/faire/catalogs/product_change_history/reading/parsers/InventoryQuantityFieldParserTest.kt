package com.faire.catalogs.product_change_history.reading.parsers

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldParseResult
import com.faire.catalogs.product_change_history.service.reading.parsers.InventoryQuantityFieldParser
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class InventoryQuantityFieldParserTest {

    private val gson = Gson()
    private val parser = InventoryQuantityFieldParser(gson)

    @Test
    fun `parseFieldChange returns inventory quantity change with UNTRACKED type`() {
        val untrackedQuantity = InventoryQuantity(
            type = InventoryQuantity.Type.UNTRACKED,
        )
        val entry = createEntry(
            beforeValue = untrackedQuantity,
            afterValue = untrackedQuantity,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.inventoryQuantityChange).isNotNull()
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.type).isEqualTo(InventoryQuantity.Type.UNTRACKED)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.type).isEqualTo(InventoryQuantity.Type.UNTRACKED)
    }

    @Test
    fun `parseFieldChange returns inventory quantity change with QUANTITY type`() {
        val quantity = InventoryQuantity(
            type = InventoryQuantity.Type.QUANTITY,
            quantity = 42,
        )
        val entry = createEntry(
            beforeValue = quantity,
            afterValue = quantity,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.inventoryQuantityChange).isNotNull()
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.quantity).isEqualTo(42L)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.quantity).isEqualTo(42L)
    }

    @Test
    fun `parseFieldChange handles null beforeValue`() {
        val quantity = InventoryQuantity(
            type = InventoryQuantity.Type.QUANTITY,
            quantity = 50,
        )
        val entry = createEntry(
            beforeValue = null,
            afterValue = quantity,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue).isNull()
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.quantity).isEqualTo(50L)
    }

    @Test
    fun `parseFieldChange handles null afterValue`() {
        val quantity = InventoryQuantity(
            type = InventoryQuantity.Type.QUANTITY,
            quantity = 75,
        )
        val entry = createEntry(
            beforeValue = quantity,
            afterValue = null,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.quantity).isEqualTo(75L)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue).isNull()
    }

    @Test
    fun `parseFieldChange handles both null values`() {
        val entry = createEntry(
            beforeValue = null,
            afterValue = null,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue).isNull()
        assertThat(fieldChange.inventoryQuantityChange!!.newValue).isNull()
    }

    @Test
    fun `parseFieldChange returns failure for invalid JSON`() {
        val entry = createEntry(
            beforeValue = "not-valid-json",
            afterValue = "also-invalid",
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Failure::class.java)
        val reason = (result as FieldParseResult.Failure).reason
        assertThat(reason).contains("Failed to parse value")
    }

    @Test
    fun `parseFieldChange handles transition from UNTRACKED to QUANTITY`() {
        val untrackedQuantity = InventoryQuantity(
            type = InventoryQuantity.Type.UNTRACKED,
        )
        val quantity = InventoryQuantity(
            type = InventoryQuantity.Type.QUANTITY,
            quantity = 100,
        )
        val entry = createEntry(
            beforeValue = untrackedQuantity,
            afterValue = quantity,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.type).isEqualTo(InventoryQuantity.Type.UNTRACKED)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.quantity).isEqualTo(100L)
    }

    @Test
    fun `parseFieldChange handles transition from QUANTITY to UNTRACKED`() {
        val quantity = InventoryQuantity(
            type = InventoryQuantity.Type.QUANTITY,
            quantity = 50,
        )
        val untrackedQuantity = InventoryQuantity(
            type = InventoryQuantity.Type.UNTRACKED,
        )
        val entry = createEntry(
            beforeValue = quantity,
            afterValue = untrackedQuantity,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.quantity).isEqualTo(50L)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.type).isEqualTo(InventoryQuantity.Type.UNTRACKED)
    }

    @Test
    fun `parseFieldChange handles zero quantity`() {
        val quantity = InventoryQuantity(
            type = InventoryQuantity.Type.QUANTITY,
            quantity = 0,
        )
        val entry = createEntry(
            beforeValue = quantity,
            afterValue = quantity,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.quantity).isEqualTo(0L)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.quantity).isEqualTo(0L)
    }

    @Test
    fun `parseFieldChange handles negative quantity for oversold inventory`() {
        val quantity = InventoryQuantity(
            type = InventoryQuantity.Type.QUANTITY,
            quantity = -5,
        )
        val entry = createEntry(
            beforeValue = quantity,
            afterValue = quantity,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.quantity).isEqualTo(-5L)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.type).isEqualTo(InventoryQuantity.Type.QUANTITY)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.quantity).isEqualTo(-5L)
    }

    private fun createEntry(
        beforeValue: Any?,
        afterValue: Any?,
    ): ProductChangeHistoryEntryData {
        return ProductChangeHistoryEntryData(
            versionId = "test-version-id",
            fieldName = "onHandInventory",
            fieldType = ON_HAND_INVENTORY,
            entityIdentifier = "inventory-123",
            beforeValue = beforeValue?.let { gson.toJson(it) },
            afterValue = afterValue?.let { gson.toJson(it) },
            changeOperation = ChangeOperation.MODIFIED,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productOptionName = "Size M",
            changeSource = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            changeUserToken = null,
            changeApiPartnerToken = null,
            changedAt = DateTime(2024, 1, 1, 0, 0),
            inventoryLocation = null,
        )
    }
}
