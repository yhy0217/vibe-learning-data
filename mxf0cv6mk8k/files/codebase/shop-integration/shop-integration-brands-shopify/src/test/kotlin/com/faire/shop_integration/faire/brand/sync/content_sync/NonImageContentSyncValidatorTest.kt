package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.proto.measurements.MassUnit
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class NonImageContentSyncValidatorTest {
    private val validator = NonImageContentSyncValidator()

    @Test
    fun `hasAnyRelevantFieldEnabled returns true when a text field is enabled`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true)

        assertThat(validator.hasAnyRelevantFieldEnabled(settings)).isTrue()
    }

    @Test
    fun `hasAnyRelevantFieldEnabled returns false when no text fields are enabled`() {
        assertThat(validator.hasAnyRelevantFieldEnabled(ContentSyncSettings.FULLY_DISABLED)).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns false when changeSet is null`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true)

        assertThat(validator.hasAnyEnabledFieldChanged(settings, null)).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns false when changeSet is empty`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true)

        assertThat(validator.hasAnyEnabledFieldChanged(settings, ChangeSet.EMPTY)).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns true when name changed and enabled`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true)
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
        )

        assertThat(validator.hasAnyEnabledFieldChanged(settings, changeSet)).isTrue()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns false when name changed but not enabled`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
        )

        assertThat(validator.hasAnyEnabledFieldChanged(ContentSyncSettings.FULLY_DISABLED, changeSet)).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns true when description changed and enabled`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushDescriptions = true)
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::description, oldValue = "Old Description", newValue = "New Description"),
        )

        assertThat(validator.hasAnyEnabledFieldChanged(settings, changeSet)).isTrue()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns true when country of origin changed and enabled`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushCountryOfOrigin = true)
        val changeSet = optionChangeSet(
            PropertyChange.Scalar(DbPosProductOption::countryOfOrigin, oldValue = "US", newValue = "CA"),
        )

        assertThat(validator.hasAnyEnabledFieldChanged(settings, changeSet)).isTrue()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns false when country of origin changed but not enabled`() {
        val changeSet = optionChangeSet(
            PropertyChange.Scalar(DbPosProductOption::countryOfOrigin, oldValue = "US", newValue = "CA"),
        )

        assertThat(validator.hasAnyEnabledFieldChanged(ContentSyncSettings.FULLY_DISABLED, changeSet)).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns false when only a non-tracked option field changes`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true)
        val changeSet = optionChangeSet(
            PropertyChange.Scalar(DbPosProductOption::external_id, oldValue = "old-external-id", newValue = "new-external-id"),
        )

        assertThat(validator.hasAnyEnabledFieldChanged(settings, changeSet)).isFalse()
    }

    @Test
    fun `hasAnyEnabledOptionLevelFieldChanged returns true when sku changed and enabled`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true)
        val changeSet = optionChangeSet(
            PropertyChange.Scalar(DbPosProductOption::sku, oldValue = "OLD-SKU", newValue = "NEW-SKU"),
        )

        assertThat(validator.hasAnyEnabledOptionLevelFieldChanged(changeSet, settings)).isTrue()
    }

    @Test
    fun `hasAnyEnabledOptionLevelFieldChanged returns true when upc changed and enabled`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushUpc = true)
        val changeSet = optionChangeSet(
            PropertyChange.Scalar(DbPosProductOption::upc, oldValue = "111111111111", newValue = "222222222222"),
        )

        assertThat(validator.hasAnyEnabledOptionLevelFieldChanged(changeSet, settings)).isTrue()
    }

    @Test
    fun `hasAnyEnabledOptionLevelFieldChanged returns true when harmonized system code changed and enabled`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushHarmonizedSystemCode = true)
        val changeSet = optionChangeSet(
            PropertyChange.Scalar(DbPosProductOption::harmonized_system_code, oldValue = "1234.56", newValue = "7890.12"),
        )

        assertThat(validator.hasAnyEnabledOptionLevelFieldChanged(changeSet, settings)).isTrue()
    }

    @Test
    fun `hasAnyEnabledOptionLevelFieldChanged returns true when mass changed and enabled`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushWeight = true)
        val changeSet = optionChangeSet(
            PropertyChange.Scalar(DbPosProductOption::mass, oldValue = 1.0, newValue = 2.5),
        )

        assertThat(validator.hasAnyEnabledOptionLevelFieldChanged(changeSet, settings)).isTrue()
    }

    @Test
    fun `hasAnyEnabledOptionLevelFieldChanged returns true when mass unit changed and enabled`() {
        val settings = ContentSyncSettings.FULLY_DISABLED.copy(pushWeight = true)
        val changeSet = optionChangeSet(
            PropertyChange.Scalar(DbPosProductOption::mass_unit, oldValue = MassUnit.GRAMS, newValue = MassUnit.KILOGRAMS),
        )

        assertThat(validator.hasAnyEnabledOptionLevelFieldChanged(changeSet, settings)).isTrue()
    }

    @Test
    fun `hasAnyEnabledOptionLevelFieldChanged returns false when option field changed but setting disabled`() {
        val changeSet = optionChangeSet(
            PropertyChange.Scalar(DbPosProductOption::sku, oldValue = "OLD-SKU", newValue = "NEW-SKU"),
        )

        assertThat(validator.hasAnyEnabledOptionLevelFieldChanged(changeSet, ContentSyncSettings.FULLY_DISABLED)).isFalse()
    }

    private fun productChangeSet(vararg changes: PropertyChange): ChangeSet {
        return MutableChangeSet().apply {
            for (change in changes) { this += change }
        }
    }

    private fun optionChangeSet(vararg optionChanges: PropertyChange): ChangeSet {
        val optionChangeSet = MutableChangeSet().apply {
            for (optionChange in optionChanges) { this += optionChange }
        }
        return MutableChangeSet().apply {
            this += PropertyChange.Collection(
                DbPosProduct::options,
                MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
                    updated = mapOf(Id.generate<DbPosProductOption>() to optionChangeSet),
                ),
            )
        }
    }
}
