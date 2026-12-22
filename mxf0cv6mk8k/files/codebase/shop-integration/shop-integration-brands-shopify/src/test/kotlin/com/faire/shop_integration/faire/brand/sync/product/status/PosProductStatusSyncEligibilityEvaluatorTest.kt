package com.faire.shop_integration.faire.brand.sync.product.status

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class PosProductStatusSyncEligibilityEvaluatorTest {
    private val imageId = 1.toId<DbPosImageV2>()
    private val optionId = 1.toId<DbPosProductOption>()

    @Test
    fun `is eligible when the deleted field changes to false regardless of active state`() {
        val changeSet = undeletedChangeSet()

        val isEligible = evaluate(
            changeSet = changeSet,
            posProductStatus = ShopifyProduct.Status.draft.name,
            posProductDeleted = true,
        )

        assertThat(isEligible).isTrue()
    }

    @Test
    fun `is not eligible when the deleted field does not change and no relevant property changed`() {
        val isEligible = evaluate(
            changeSet = ChangeSet.EMPTY,
            posProductStatus = ShopifyProduct.Status.active.name,
            posProductDeleted = false,
        )

        assertThat(isEligible).isFalse()
    }

    @Test
    fun `is not eligible when the product is not active even if images and options changed`() {
        val changeSet = MutableChangeSet()
        changeSet += optionsChangedPropertyChange()
        changeSet += imagesAddedPropertyChange()

        val isEligible = evaluate(
            changeSet = changeSet,
            posProductStatus = ShopifyProduct.Status.draft.name,
            posProductDeleted = false,
        )

        assertThat(isEligible).isFalse()
    }

    @Test
    fun `is eligible when the product is active and options changed`() {
        val isEligible = evaluate(
            changeSet = optionsChangedPropertyChange().toSingletonChangeSet(),
            posProductStatus = ShopifyProduct.Status.active.name,
            posProductDeleted = false,
        )

        assertThat(isEligible).isTrue()
    }

    @Test
    fun `is eligible when the product is active and images were added`() {
        val isEligible = evaluate(
            changeSet = imagesAddedPropertyChange().toSingletonChangeSet(),
            posProductStatus = ShopifyProduct.Status.active.name,
            posProductDeleted = false,
        )

        assertThat(isEligible).isTrue()
    }

    @Test
    fun `is not eligible when the product is active and images were only updated or removed`() {
        val updatedImageId = 2.toId<DbPosImageV2>()
        val updatedImageChanges = MutableChangeSet()
        updatedImageChanges += PropertyChange.Scalar(
            property = DbPosImageV2::externalUrl,
            oldValue = OLD_IMAGE_URL,
            newValue = NEW_IMAGE_URL,
        )
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>(
            removed = setOf(imageId),
            updated = mapOf(updatedImageId to updatedImageChanges),
        )
        val changeSet = collectionChangeSet.toChangeSet(DbPosProduct::imagesV2)

        val isEligible = evaluate(
            changeSet = changeSet,
            posProductStatus = ShopifyProduct.Status.active.name,
            posProductDeleted = false,
        )

        assertThat(isEligible).isFalse()
    }

    @Test
    fun `treats the product as active when status is null and deleted is true`() {
        val isEligible = evaluate(
            changeSet = optionsChangedPropertyChange().toSingletonChangeSet(),
            posProductStatus = null,
            posProductDeleted = true,
        )

        assertThat(isEligible).isTrue()
    }

    @Test
    fun `treats the product as not active when status is null and deleted is false`() {
        val isEligible = evaluate(
            changeSet = optionsChangedPropertyChange().toSingletonChangeSet(),
            posProductStatus = null,
            posProductDeleted = false,
        )

        assertThat(isEligible).isFalse()
    }

    private fun evaluate(
        changeSet: ChangeSet,
        posProductStatus: String?,
        posProductDeleted: Boolean,
    ): Boolean {
        return PosProductStatusSyncEligibilityEvaluator.isEligibleForStatusSync(
            posProductChangeSet = changeSet,
            posProductStatus = posProductStatus,
            posProductDeleted = posProductDeleted,
            log = {},
        )
    }

    private fun undeletedChangeSet(): ChangeSet {
        val changeSet = MutableChangeSet()
        changeSet += PropertyChange.Scalar(property = DbPosProduct::deleted, oldValue = true, newValue = false)
        return changeSet
    }

    private fun optionsChangedPropertyChange(): PropertyChange {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
            added = setOf(optionId),
        )
        return PropertyChange.Collection(DbPosProduct::options, collectionChangeSet)
    }

    private fun imagesAddedPropertyChange(): PropertyChange {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>(added = setOf(imageId))
        return PropertyChange.Collection(DbPosProduct::imagesV2, collectionChangeSet)
    }
}

private const val OLD_IMAGE_URL = "http://example.com/old.png"
private const val NEW_IMAGE_URL = "http://example.com/new.png"

private fun PropertyChange.toSingletonChangeSet(): ChangeSet {
    val changeSet = MutableChangeSet()
    changeSet += this
    return changeSet
}
