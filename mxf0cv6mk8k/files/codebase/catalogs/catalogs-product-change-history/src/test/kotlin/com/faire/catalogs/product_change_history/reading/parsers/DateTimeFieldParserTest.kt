package com.faire.catalogs.product_change_history.reading.parsers

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.service.reading.parsers.DateTimeFieldParser
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldParseResult
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.registerTypeAdapter
import com.faire.core.gson.adapters.DateTimeTypeAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType.BACKORDERED_UNTIL_DATE
import com.google.gson.GsonBuilder
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val RESTOCK_DATE = DateTime(2026, 11, 1, 12, 59, 59, DateTimeZone.UTC)
private val LATER_RESTOCK_DATE = DateTime(2026, 12, 24, 0, 0, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class DateTimeFieldParserTest {

    private val gson = GsonBuilder().registerTypeAdapter(DateTimeTypeAdapter()).create()
    private val parser = DateTimeFieldParser(gson)

    @Test
    fun `parseFieldChange returns epoch millis for both values`() {
        val entry = createEntry(beforeValue = RESTOCK_DATE, afterValue = LATER_RESTOCK_DATE)

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val longChange = (result as FieldParseResult.Success).fieldChange.longChange!!
        with(longChange) {
            assertThat(oldValue).isEqualTo(RESTOCK_DATE.millis)
            assertThat(newValue).isEqualTo(LATER_RESTOCK_DATE.millis)
        }
    }

    @Test
    fun `parseFieldChange handles a restock date being set for the first time`() {
        val entry = createEntry(beforeValue = null, afterValue = RESTOCK_DATE)

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val longChange = (result as FieldParseResult.Success).fieldChange.longChange!!
        with(longChange) {
            assertThat(oldValue).isNull()
            assertThat(newValue).isEqualTo(RESTOCK_DATE.millis)
        }
    }

    @Test
    fun `parseFieldChange handles a restock date being cleared`() {
        val entry = createEntry(beforeValue = RESTOCK_DATE, afterValue = null)

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val longChange = (result as FieldParseResult.Success).fieldChange.longChange!!
        with(longChange) {
            assertThat(oldValue).isEqualTo(RESTOCK_DATE.millis)
            assertThat(newValue).isNull()
        }
    }

    @Test
    fun `parseFieldChange returns failure for a value that is not a date`() {
        val entry = createRawEntry(beforeValue = null, afterValue = "\"not-a-date\"")

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Failure::class.java)
        assertThat((result as FieldParseResult.Failure).reason).contains("Failed to parse value")
    }

    private fun createEntry(
        beforeValue: DateTime?,
        afterValue: DateTime?,
    ): ProductChangeHistoryEntryData = createRawEntry(
        beforeValue = beforeValue?.let { gson.toJson(it) },
        afterValue = afterValue?.let { gson.toJson(it) },
    )

    private fun createRawEntry(
        beforeValue: String?,
        afterValue: String?,
    ): ProductChangeHistoryEntryData {
        return ProductChangeHistoryEntryData(
            versionId = "test-version-id",
            fieldName = "backorderedUntilDate",
            fieldType = BACKORDERED_UNTIL_DATE,
            entityIdentifier = "option-123",
            beforeValue = beforeValue,
            afterValue = afterValue,
            changeOperation = ChangeOperation.MODIFIED,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productOptionName = "Size M",
            changeSource = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            changeUserToken = null,
            changeApiPartnerToken = null,
            changedAt = DateTime(2026, 9, 22, 0, 0, DateTimeZone.UTC),
            inventoryLocation = null,
        )
    }
}
