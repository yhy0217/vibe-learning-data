package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.PrePackSpec
import com.faire.catalogs.bulk_products.service.PrepackProductCollectionBuilder
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.SizeAndQuantity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PrepackProductCollectionBuilderTest {
    @Test
    fun `defaults to PUBLISHED when the spec has no status`() {
        val collections = PrepackProductCollectionBuilder.build(
            product = productWithSizes("S", "M"),
            prePackSpecs = listOf(specWithSizes(status = null, sizes = listOf("S" to 1L, "M" to 2L))),
        )

        assertThat(collections.single().state).isEqualTo(ProductCollection.State.PUBLISHED)
    }

    @Test
    fun `propagates the spec status through toProductCollectionState`() {
        val collections = PrepackProductCollectionBuilder.build(
            product = productWithSizes("S", "M"),
            prePackSpecs = listOf(
                specWithSizes(status = ProductOrOptionStatus.UNPUBLISHED, sizes = listOf("S" to 1L, "M" to 2L)),
                specWithSizes(status = ProductOrOptionStatus.DELETED, sizes = listOf("S" to 1L, "M" to 2L)),
            ),
        )

        assertThat(collections.map { it.state }).containsExactly(
            ProductCollection.State.DRAFT,
            ProductCollection.State.DELETED,
        )
    }

    @Test
    fun `matches sizes case-insensitively when finding the corresponding option`() {
        val collections = PrepackProductCollectionBuilder.build(
            product = productWithSizes("S", "M"),
            prePackSpecs = listOf(specWithSizes(status = null, sizes = listOf("s" to 1L, "M" to 2L))),
        )

        assertThat(collections.single().items.map { it.quantity }).containsExactly(1L, 2L)
        assertThat(collections.single().items.map { it.productOptionToken })
            .containsExactly("po_S", "po_M")
    }

    @Test
    fun `throws when the product has no option matching the spec size`() {
        assertThatThrownBy {
            PrepackProductCollectionBuilder.build(
                product = productWithSizes("S", "M"),
                prePackSpecs = listOf(specWithSizes(status = null, sizes = listOf("XL" to 1L))),
            )
        }.isInstanceOf(NoSuchElementException::class.java)
    }

    private fun productWithSizes(vararg sizes: String): Product = Product(
        token = "p_test",
        brandToken = "b_test",
        options = sizes.map { size ->
            ProductOption(
                token = "po_$size",
                variations = listOf(ProductVariation(name = "Size", value_ = size)),
            )
        },
    )

    private fun specWithSizes(status: ProductOrOptionStatus?, sizes: List<Pair<String, Long>>): PrePackSpec =
        PrePackSpec(
            styleName = null,
            sizesAndQuantities = sizes.map { SizeAndQuantity(sizeValue = it.first, quantity = it.second) },
            status = status,
        )
}
