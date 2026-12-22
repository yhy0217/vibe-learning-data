package com.faire.catalogs.product_change_history.backfills

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.product_change_history.backfill.WipeProductChangeHistoryEntriesForFieldTypesBackfill
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFieldChange.FieldType
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class WipeProductChangeHistoryEntriesForFieldTypesBackfillParametersTest {

    @Test
    fun `empty parameters throws exception`() {
        assertThatThrownBy {
            WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters()
        }.isIllegalArgumentException("fieldTypes parameter must not be empty, and must be a valid enum of ProductFieldChange.FieldType")
    }

    @Test
    fun `invalid field type parameter throws exception`() {
        assertThatThrownBy {
            WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters("INVALID_ENUM_FIELD_TYPE")
        }.isIllegalArgumentException("fieldTypes parameter must not be empty, and must be a valid enum of ProductFieldChange.FieldType")
    }

    @Test
    fun `parameter parsing handles whitespace and commas`() {
        val params1 = WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters(
            "  WHOLESALE_PRICE  ,   RETAIL_PRICE    ",
        )
        assertThat(params1.fieldTypes).containsExactlyInAnyOrder(
            FieldType.WHOLESALE_PRICE,
            FieldType.RETAIL_PRICE,
        )

        val params2 = WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters("  LIFECYCLE_STATE    ")
        assertThat(params2.fieldTypes).containsExactly(FieldType.LIFECYCLE_STATE)

        assertThatThrownBy {
            WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters("")
        }.isIllegalArgumentException("fieldTypes parameter must not be empty, and must be a valid enum of ProductFieldChange.FieldType")
    }

    @Test
    fun `invalid date string throws exception`() {
        assertThatThrownBy {
            WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters(
                fieldTypesString = "LIFECYCLE_STATE",
                changedAtBeforeString = "invalid-date",
            )
        }.isIllegalArgumentException("changedAtBeforeString must be a valid ISO 8601 date (e.g., '2024-01-01T00:00:00Z', '2024-01-01')")
    }

    @Test
    fun `parameter parsing handles ISO 8601 date formats`() {
        val params1 = WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters(
            fieldTypesString = "LIFECYCLE_STATE",
            changedAtBeforeString = "2024-01-15",
        )
        assertThat(params1.changedAtBefore).isNotNull()
        assertThat(params1.changedAtBefore?.year).isEqualTo(2024)
        assertThat(params1.changedAtBefore?.monthOfYear).isEqualTo(1)
        assertThat(params1.changedAtBefore?.dayOfMonth).isEqualTo(15)

        val params2 = WipeProductChangeHistoryEntriesForFieldTypesBackfill.Parameters(
            fieldTypesString = "LIFECYCLE_STATE",
            changedAtBeforeString = "",
        )
        assertThat(params2.changedAtBefore).isNull()
    }
}
