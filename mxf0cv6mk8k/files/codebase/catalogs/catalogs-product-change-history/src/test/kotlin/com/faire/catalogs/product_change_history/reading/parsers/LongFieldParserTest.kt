package com.faire.catalogs.product_change_history.reading.parsers

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldParseResult
import com.faire.catalogs.product_change_history.service.reading.parsers.LongFieldParser
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class LongFieldParserTest {

    private val gson = Gson()
    private val parser = LongFieldParser(gson)

    @Test
    fun `parseFieldChange returns long change with valid values`() {
        val entry = createEntry(
            beforeValue = 100,
            afterValue = 150,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.longChange).isNotNull()
        assertThat(fieldChange.longChange!!.oldValue).isEqualTo(100L)
        assertThat(fieldChange.longChange!!.newValue).isEqualTo(150L)
    }

    @Test
    fun `parseFieldChange handles null beforeValue`() {
        val entry = createEntry(
            beforeValue = null,
            afterValue = 50,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.longChange!!.oldValue).isNull()
        assertThat(fieldChange.longChange!!.newValue).isEqualTo(50L)
    }

    @Test
    fun `parseFieldChange handles null afterValue`() {
        val entry = createEntry(
            beforeValue = 75,
            afterValue = null,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.longChange!!.oldValue).isEqualTo(75L)
        assertThat(fieldChange.longChange!!.newValue).isNull()
    }

    @Test
    fun `parseFieldChange returns failure for invalid long format`() {
        val entry = createEntry(
            beforeValue = "not-a-number",
            afterValue = "100",
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Failure::class.java)
        val reason = (result as FieldParseResult.Failure).reason
        assertThat(reason).contains("Failed to parse value")
    }

    @Test
    fun `parseFieldChange handles zero values`() {
        val entry = createEntry(
            beforeValue = 0,
            afterValue = 0,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.longChange!!.oldValue).isEqualTo(0L)
        assertThat(fieldChange.longChange!!.newValue).isEqualTo(0L)
    }

    @Test
    fun `parseFieldChange handles negative values`() {
        val entry = createEntry(
            beforeValue = -10,
            afterValue = -5,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.longChange!!.oldValue).isEqualTo(-10L)
        assertThat(fieldChange.longChange!!.newValue).isEqualTo(-5L)
    }

    @Test
    fun `parseFieldChange handles extreme values`() {
        val entry = createEntry(
            beforeValue = Long.MAX_VALUE,
            afterValue = Long.MIN_VALUE,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.longChange!!.oldValue).isEqualTo(Long.MAX_VALUE)
        assertThat(fieldChange.longChange!!.newValue).isEqualTo(Long.MIN_VALUE)
    }

    @Test
    fun `parseFieldChange returns failure for decimal values`() {
        val entry = createEntry(
            beforeValue = "100.5",
            afterValue = "150.9",
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Failure::class.java)
        val reason = (result as FieldParseResult.Failure).reason
        assertThat(reason).contains("Failed to parse value")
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
