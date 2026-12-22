package com.faire.catalogs.products

import com.faire.catalogs.products.service.UnchangedLifecycleStateUpdateClassifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.product.BrandProductUpdate
import com.google.protobuf.faire.FieldMask
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class UnchangedLifecycleStateUpdateClassifierTest {
    @Test
    fun `lifecycle-only update to the current state is unchanged`() {
        val productUpdate = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            updateMask = FieldMask(paths = listOf(BrandProductUpdate::lifecycleState.name)),
        )

        assertThat(UnchangedLifecycleStateUpdateClassifier.onlySetsCurrentLifecycleState(productUpdate, PUBLISHED))
            .isTrue()
    }

    @Test
    fun `update that changes the state or touches other fields is not unchanged`() {
        val newState = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            updateMask = FieldMask(paths = listOf(BrandProductUpdate::lifecycleState.name)),
        )
        val otherFields = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            name = "New name",
            updateMask = FieldMask(
                paths = listOf(BrandProductUpdate::lifecycleState.name, BrandProductUpdate::name.name),
            ),
        )

        assertThat(UnchangedLifecycleStateUpdateClassifier.onlySetsCurrentLifecycleState(newState, DRAFT)).isFalse()
        assertThat(UnchangedLifecycleStateUpdateClassifier.onlySetsCurrentLifecycleState(otherFields, PUBLISHED))
            .isFalse()
    }
}
