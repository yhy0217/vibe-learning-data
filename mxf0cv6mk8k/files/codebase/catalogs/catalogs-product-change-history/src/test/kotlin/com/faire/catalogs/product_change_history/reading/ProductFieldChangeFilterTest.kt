package com.faire.catalogs.product_change_history.reading

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.service.reading.ProductFieldChangeFilter
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductFieldChangeFilterTest {
    private val filter = ProductFieldChangeFilter()

    @Test
    fun `excludes option lifecycle state changes on default product options`() {
        val entry = entry(
            fieldType = OPTION_LIFECYCLE_STATE,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productOptionName = null,
        )

        assertThat(filter.shouldIncludeEntry(entry)).isFalse()
    }

    @Test
    fun `includes option lifecycle state changes on named product options`() {
        val entry = entry(
            fieldType = OPTION_LIFECYCLE_STATE,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productOptionName = "Size: Large",
        )

        assertThat(filter.shouldIncludeEntry(entry)).isTrue()
    }

    @Test
    fun `includes option lifecycle state changes with no product option token`() {
        val entry = entry(
            fieldType = OPTION_LIFECYCLE_STATE,
            productOptionToken = null,
            productOptionName = null,
        )

        assertThat(filter.shouldIncludeEntry(entry)).isTrue()
    }

    @Test
    fun `includes non-option-lifecycle field changes regardless of product option name`() {
        val entry = entry(
            fieldType = LIFECYCLE_STATE,
            productOptionToken = null,
            productOptionName = null,
        )

        assertThat(filter.shouldIncludeEntry(entry)).isTrue()
    }

    private fun entry(
        fieldType: ProductFieldChange.FieldType,
        productOptionToken: Token<PRODUCT_OPTION>?,
        productOptionName: String?,
    ): ProductChangeHistoryEntryData = ProductChangeHistoryEntryData(
        versionId = "version-1",
        fieldName = fieldType.name,
        fieldType = fieldType,
        entityIdentifier = "entity-123",
        beforeValue = "old",
        afterValue = "new",
        changeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
        productOptionToken = productOptionToken,
        productOptionName = productOptionName,
        changeSource = null,
        changeUserToken = null,
        changeApiPartnerToken = null,
        changedAt = DateTime(2024, 1, 1, 0, 0),
        inventoryLocation = null,
    )
}
