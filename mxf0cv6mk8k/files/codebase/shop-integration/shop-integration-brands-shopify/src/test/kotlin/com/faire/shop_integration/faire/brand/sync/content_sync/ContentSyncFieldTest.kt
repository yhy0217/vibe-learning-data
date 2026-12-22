package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.address.Country
import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.proto.measurements.MassUnit
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KProperty

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ContentSyncFieldTest {
    private val posOptionId: Id<DbPosProductOption> = Id.generate()

    @Test
    fun `NAME is changed when the product name changes`() {
        val changeSet = productChangeSet(PropertyChange.Scalar(DbPosProduct::name, "Old", "New"))

        assertThat(ContentSyncField.NAME.hasChangedIn(changeSet)).isTrue()
    }

    @Test
    fun `NAME is unchanged when an unrelated product field changes`() {
        val changeSet = productChangeSet(PropertyChange.Scalar(DbPosProduct::description, "Old", "New"))

        assertThat(ContentSyncField.NAME.hasChangedIn(changeSet)).isFalse()
    }

    @Test
    fun `DESCRIPTION is changed when the product description changes`() {
        val changeSet = productChangeSet(PropertyChange.Scalar(DbPosProduct::description, "Old", "New"))

        assertThat(ContentSyncField.DESCRIPTION.hasChangedIn(changeSet)).isTrue()
    }

    @Test
    fun `IMAGES is changed when the product-level images change`() {
        val changeSet = productChangeSet(imagesChange(DbPosProduct::imagesV2))

        assertThat(ContentSyncField.IMAGES.hasChangedIn(changeSet)).isTrue()
    }

    @Test
    fun `IMAGES is changed when an option-level image changes`() {
        val changeSet = optionsChangeSet(imagesChange(DbPosProductOption::imagesV2))

        assertThat(ContentSyncField.IMAGES.hasChangedIn(changeSet)).isTrue()
    }

    @Test
    fun `IMAGES is unchanged when an unrelated option field changes`() {
        val changeSet = optionsChangeSet(PropertyChange.Scalar(DbPosProductOption::name, "Old", "New"))

        assertThat(ContentSyncField.IMAGES.hasChangedIn(changeSet)).isFalse()
    }

    @Test
    fun `SKU is changed when an option-level sku changes`() {
        val changeSet = optionsChangeSet(PropertyChange.Scalar(DbPosProductOption::sku, "Old", "New"))

        assertThat(ContentSyncField.SKU.hasChangedIn(changeSet)).isTrue()
    }

    @Test
    fun `SKU is unchanged when an unrelated option field changes`() {
        val changeSet = optionsChangeSet(PropertyChange.Scalar(DbPosProductOption::name, "Old", "New"))

        assertThat(ContentSyncField.SKU.hasChangedIn(changeSet)).isFalse()
    }

    @Test
    fun `UPC is changed when an option-level upc changes`() {
        val changeSet = optionsChangeSet(PropertyChange.Scalar(DbPosProductOption::upc, "Old", "New"))

        assertThat(ContentSyncField.UPC.hasChangedIn(changeSet)).isTrue()
    }

    @Test
    fun `HARMONIZED_SYSTEM_CODE is changed when an option-level harmonized system code changes`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::harmonized_system_code, "Old", "New"),
        )

        assertThat(ContentSyncField.HARMONIZED_SYSTEM_CODE.hasChangedIn(changeSet)).isTrue()
    }

    @Test
    fun `WEIGHT is changed when an option-level mass changes`() {
        val changeSet = optionsChangeSet(PropertyChange.Scalar(DbPosProductOption::mass, 1.0, 2.0))

        assertThat(ContentSyncField.WEIGHT.hasChangedIn(changeSet)).isTrue()
    }

    @Test
    fun `WEIGHT is changed when an option-level mass unit changes`() {
        val changeSet = optionsChangeSet(PropertyChange.Scalar(DbPosProductOption::mass_unit, MassUnit.POUNDS, MassUnit.KILOGRAMS))

        assertThat(ContentSyncField.WEIGHT.hasChangedIn(changeSet)).isTrue()
    }

    @Test
    fun `WEIGHT is unchanged when an unrelated option field changes`() {
        val changeSet = optionsChangeSet(PropertyChange.Scalar(DbPosProductOption::name, "Old", "New"))

        assertThat(ContentSyncField.WEIGHT.hasChangedIn(changeSet)).isFalse()
    }

    @Test
    fun `COUNTRY_OF_ORIGIN is changed when an option-level country of origin changes`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::countryOfOrigin, Country.USA, Country.CAN),
        )

        assertThat(ContentSyncField.COUNTRY_OF_ORIGIN.hasChangedIn(changeSet)).isTrue()
    }

    // Mirrors how ShopifyPosEntityUpdater represents image changes in production: imagesV2 is a
    // collection property, so an image add/remove/reorder is a PropertyChange.Collection, not a Scalar.
    private fun imagesChange(property: KProperty<*>): PropertyChange {
        return PropertyChange.Collection(
            property,
            MutableCollectionChangeSet.create<Id<DbPosImageV2>>().apply { trackAddedItem(Id.generate()) },
        )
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
                MutableCollectionChangeSet.create<Id<DbPosProductOption>>(updated = mapOf(posOptionId to optionChangeSet)),
            )
        }
    }
}
