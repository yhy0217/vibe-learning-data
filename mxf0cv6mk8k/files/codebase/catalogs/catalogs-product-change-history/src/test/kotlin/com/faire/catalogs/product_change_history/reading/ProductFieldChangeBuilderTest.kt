package com.faire.catalogs.product_change_history.reading

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.service.reading.ProductFieldChangeBuilder
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldParseResult
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldValueParser
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductFieldChangeBuilderTest {
    private val lifecycleStateParser = mockk<FieldValueParser>()
    private val builder = ProductFieldChangeBuilder(
        fieldChangeParsers = mapOf(LIFECYCLE_STATE to lifecycleStateParser),
    )

    @AfterEach
    fun tearDown() {
        TestErrorAppender.removeMessagesContaining("Unsupported field type for entry")
        TestErrorAppender.removeMessagesContaining("Failed to parse field change")
    }

    @Test
    fun `returns null when no parser is registered for the field type`() {
        val entry = entry(fieldType = ON_HAND_INVENTORY)

        assertThat(builder.buildFieldChange(entry)).isNull()
    }

    @Test
    fun `returns null when the parser fails to parse the field change`() {
        val entry = entry(fieldType = LIFECYCLE_STATE)
        every { lifecycleStateParser.parseFieldChange(entry) } returns FieldParseResult.Failure("bad value")

        assertThat(builder.buildFieldChange(entry)).isNull()
    }

    @Test
    fun `builds a field change with the operation and field type from the entry`() {
        val entry = entry(fieldType = LIFECYCLE_STATE, changeOperation = ChangeOperation.ADDED)
        every { lifecycleStateParser.parseFieldChange(entry) } returns FieldParseResult.Success(ProductFieldChange())

        val fieldChange = builder.buildFieldChange(entry)

        assertThat(fieldChange).isNotNull()
        assertThat(fieldChange!!.operation).isEqualTo(ChangeOperation.ADDED)
        assertThat(fieldChange.fieldType).isEqualTo(LIFECYCLE_STATE)
        assertThat(fieldChange.optionDetails).isNull()
    }

    @Test
    fun `builds option details when the entry has a product option token`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val entry = entry(fieldType = LIFECYCLE_STATE, productOptionToken = optionToken, productOptionName = "Size: Large")
        every { lifecycleStateParser.parseFieldChange(entry) } returns FieldParseResult.Success(ProductFieldChange())

        val fieldChange = builder.buildFieldChange(entry)

        assertThat(fieldChange).isNotNull()
        assertThat(fieldChange!!.optionDetails).isNotNull()
        assertThat(fieldChange.optionDetails!!.optionToken).isEqualTo(optionToken.id)
        assertThat(fieldChange.optionDetails!!.displayName).isEqualTo("Size: Large")
    }

    private fun entry(
        fieldType: ProductFieldChange.FieldType,
        changeOperation: ChangeOperation = ChangeOperation.MODIFIED,
        productOptionToken: Token<PRODUCT_OPTION>? = null,
        productOptionName: String? = null,
    ): ProductChangeHistoryEntryData = ProductChangeHistoryEntryData(
        versionId = "version-1",
        fieldName = fieldType.name,
        fieldType = fieldType,
        entityIdentifier = "entity-123",
        beforeValue = "old",
        afterValue = "new",
        changeOperation = changeOperation,
        productOptionToken = productOptionToken,
        productOptionName = productOptionName,
        changeSource = null,
        changeUserToken = null,
        changeApiPartnerToken = null,
        changedAt = DateTime(2024, 1, 1, 0, 0),
        inventoryLocation = null,
    )
}
