package com.faire.catalogs.product_change_history.reading.parsers

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldParseResult
import com.faire.catalogs.product_change_history.service.reading.parsers.LifecycleStateFieldParser
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class LifecycleStateFieldParserTest {

    private val gson = Gson()
    private val parser = LifecycleStateFieldParser(gson)

    @Test
    fun `buildFieldChange returns lifecycle state change with valid states`() {
        val entry = createEntry(
            beforeValue = DRAFT,
            afterValue = PUBLISHED,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.lifecycleStateChange).isNotNull()
        with(fieldChange.lifecycleStateChange!!) {
            assertThat(oldValue).isEqualTo(DRAFT)
            assertThat(newValue).isEqualTo(PUBLISHED)
        }
    }

    @Test
    fun `buildFieldChange handles null beforeValue`() {
        val entry = createEntry(
            beforeValue = null,
            afterValue = PUBLISHED,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        with(fieldChange.lifecycleStateChange!!) {
            assertThat(oldValue).isNull()
            assertThat(newValue).isEqualTo(PUBLISHED)
        }
    }

    @Test
    fun `buildFieldChange handles null afterValue`() {
        val entry = createEntry(
            beforeValue = PUBLISHED,
            afterValue = null,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        with(fieldChange.lifecycleStateChange!!) {
            assertThat(oldValue).isEqualTo(PUBLISHED)
            assertThat(newValue).isNull()
        }
    }

    @Test
    fun `buildFieldChange handles both null values`() {
        val entry = createEntry(
            beforeValue = null,
            afterValue = null,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        with(fieldChange.lifecycleStateChange!!) {
            assertThat(oldValue).isNull()
            assertThat(newValue).isNull()
        }
    }

    @Test
    fun `buildFieldChange returns failure when lifecycle state does not exist`() {
        val entry = ProductChangeHistoryEntryData(
            versionId = "test-version-id",
            fieldName = "lifecycleState",
            fieldType = LIFECYCLE_STATE,
            entityIdentifier = "product-123",
            beforeValue = gson.toJson("INVALID_STATE"),
            afterValue = gson.toJson(PUBLISHED),
            changeOperation = ChangeOperation.MODIFIED,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productOptionName = null,
            changeSource = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            changeUserToken = null,
            changeApiPartnerToken = null,
            changedAt = DateTime(2024, 1, 1, 0, 0),
            inventoryLocation = null,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Failure::class.java)
        val reason = (result as FieldParseResult.Failure).reason
        assertThat(reason).contains("INVALID_STATE")
    }

    @ParameterizedTest
    @EnumSource(Product.LifecycleState::class)
    fun `buildFieldChange handles all valid lifecycle states`(state: Product.LifecycleState) {
        val entry = createEntry(
            beforeValue = state,
            afterValue = state,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.lifecycleStateChange).isNotNull()
        with(fieldChange.lifecycleStateChange!!) {
            assertThat(oldValue).isEqualTo(state)
            assertThat(newValue).isEqualTo(state)
        }
    }

    private fun createEntry(
        beforeValue: Product.LifecycleState?,
        afterValue: Product.LifecycleState?,
    ): ProductChangeHistoryEntryData {
        return ProductChangeHistoryEntryData(
            versionId = "test-version-id",
            fieldName = "lifecycleState",
            fieldType = LIFECYCLE_STATE,
            entityIdentifier = "product-123",
            beforeValue = beforeValue?.let { gson.toJson(it) },
            afterValue = afterValue?.let { gson.toJson(it) },
            changeOperation = ChangeOperation.MODIFIED,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productOptionName = null,
            changeSource = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            changeUserToken = null,
            changeApiPartnerToken = null,
            changedAt = DateTime(2024, 1, 1, 0, 0),
            inventoryLocation = null,
        )
    }
}
