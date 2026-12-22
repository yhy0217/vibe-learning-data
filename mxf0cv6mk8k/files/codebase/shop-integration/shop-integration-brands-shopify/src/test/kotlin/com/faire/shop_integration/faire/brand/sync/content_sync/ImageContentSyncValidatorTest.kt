package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ImageContentSyncValidatorTest {
    private val validator = ImageContentSyncValidator()

    @Test
    fun `hasAnyRelevantFieldEnabled returns true when pushImages is enabled`() {
        val result = validator.hasAnyRelevantFieldEnabled(ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true))

        assertThat(result).isTrue()
    }

    @Test
    fun `hasAnyRelevantFieldEnabled returns false when pushImages is disabled`() {
        val result = validator.hasAnyRelevantFieldEnabled(ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true))

        assertThat(result).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns false when changeSet is null`() {
        val result = validator.hasAnyEnabledFieldChanged(
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
            changeSet = null,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns false when pushImages is disabled even if images changed`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::imagesV2, oldValue = null, newValue = "new-images"),
        )

        val result = validator.hasAnyEnabledFieldChanged(
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED,
            changeSet = changeSet,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns false when the changeSet is empty`() {
        val result = validator.hasAnyEnabledFieldChanged(
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
            changeSet = ChangeSet.EMPTY,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns false when only unrelated fields changed`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
        )

        val result = validator.hasAnyEnabledFieldChanged(
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
            changeSet = changeSet,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns true when the product-level imagesV2 changed`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::imagesV2, oldValue = null, newValue = "new-images"),
        )

        val result = validator.hasAnyEnabledFieldChanged(
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
            changeSet = changeSet,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `hasAnyEnabledFieldChanged returns true when an option-level imagesV2 changed`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::imagesV2, oldValue = null, newValue = "new-images"),
        )

        val result = validator.hasAnyEnabledFieldChanged(
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
            changeSet = changeSet,
        )

        assertThat(result).isTrue()
    }

    private fun productChangeSet(vararg changes: PropertyChange): ChangeSet {
        return MutableChangeSet().apply {
            for (change in changes) { this += change }
        }
    }

    private fun optionsChangeSet(vararg optionChanges: PropertyChange): ChangeSet {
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
