package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val IMAGE_KEY = "image_1"
private const val OTHER_IMAGE_KEY = "image_2"

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ImageReadyTransitionDetectorTest {

    @Test
    fun `returns false when there is no imagesV2 change`() {
        val changeSet = MutableChangeSet()
        changeSet += PropertyChange.Scalar(DbPosProduct::status, "draft", "active")

        assertThat(ImageReadyTransitionDetector.hasImageTransitionedToReady(changeSet)).isFalse()
    }

    @Test
    fun `returns true when an updated image transitioned to READY`() {
        val changeSet = imagesV2ChangeSet(
            updated = mapOf(
                IMAGE_KEY to imageStatusChange(DbPosImageV2.Status.NOT_READY, DbPosImageV2.Status.READY),
            ),
        )

        assertThat(ImageReadyTransitionDetector.hasImageTransitionedToReady(changeSet)).isTrue()
    }

    @Test
    fun `returns false when an updated image only changed its url`() {
        val urlChange = MutableChangeSet()
        urlChange += PropertyChange.Scalar(DbPosImageV2::externalUrl, "old-url", "new-url")

        val changeSet = imagesV2ChangeSet(updated = mapOf(IMAGE_KEY to urlChange))

        assertThat(ImageReadyTransitionDetector.hasImageTransitionedToReady(changeSet)).isFalse()
    }

    @Test
    fun `returns false when an updated image transitioned to a non-READY status`() {
        val changeSet = imagesV2ChangeSet(
            updated = mapOf(
                IMAGE_KEY to imageStatusChange(DbPosImageV2.Status.NOT_READY, DbPosImageV2.Status.FAILED),
            ),
        )

        assertThat(ImageReadyTransitionDetector.hasImageTransitionedToReady(changeSet)).isFalse()
    }

    @Test
    fun `returns true when at least one of multiple updated images transitioned to READY`() {
        val changeSet = imagesV2ChangeSet(
            updated = mapOf(
                IMAGE_KEY to imageStatusChange(DbPosImageV2.Status.NOT_READY, DbPosImageV2.Status.FAILED),
                OTHER_IMAGE_KEY to imageStatusChange(DbPosImageV2.Status.NOT_READY, DbPosImageV2.Status.READY),
            ),
        )

        assertThat(ImageReadyTransitionDetector.hasImageTransitionedToReady(changeSet)).isTrue()
    }

    @Test
    fun `returns false when images were only added, removed or reordered`() {
        val changeSet = imagesV2ChangeSet(
            added = setOf(IMAGE_KEY),
            removed = setOf(OTHER_IMAGE_KEY),
            wasReordered = true,
        )

        assertThat(ImageReadyTransitionDetector.hasImageTransitionedToReady(changeSet)).isFalse()
    }

    private fun imageStatusChange(
        oldStatus: DbPosImageV2.Status,
        newStatus: DbPosImageV2.Status,
    ): MutableChangeSet {
        val itemChangeSet = MutableChangeSet()
        itemChangeSet += PropertyChange.Scalar(DbPosImageV2::status, oldStatus, newStatus)
        return itemChangeSet
    }

    private fun imagesV2ChangeSet(
        added: Set<String> = setOf(),
        removed: Set<String> = setOf(),
        updated: Map<String, MutableChangeSet> = mapOf(),
        wasReordered: Boolean = false,
    ): MutableChangeSet {
        val collectionChangeSet = MutableCollectionChangeSet.create(
            added = added,
            removed = removed,
            updated = updated,
            wasReordered = wasReordered,
        )
        val changeSet = MutableChangeSet()
        changeSet += PropertyChange.Collection(DbPosProduct::imagesV2, collectionChangeSet)
        return changeSet
    }
}
