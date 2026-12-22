package com.faire.catalogs.bulk_products.admin.product_csv.export

import com.faire.catalogs.bulk_products.admin.product_csv.export.service.CsvImageColumnCountResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CsvImageColumnCountResolverTest {

    @Test
    fun `needs no image columns for an empty catalog`() {
        assertThat(CsvImageColumnCountResolver.countImageColumnsIn(listOf())).isEqualTo(0)
    }

    @Test
    fun `needs no image columns when nothing in the catalog carries an image`() {
        val catalog = listOf(Product(options = listOf(ProductOption())))

        assertThat(CsvImageColumnCountResolver.countImageColumnsIn(catalog)).isEqualTo(0)
    }

    @Test
    fun `needs one image column per image of the widest option`() {
        val catalog = listOf(
            Product(
                options = listOf(
                    ProductOption(images = listOf(image("ts-h.jpg"))),
                    ProductOption(images = listOf(image("ts-h.jpg"), image("ts-p1.jpg"), image("ts-p2.jpg"))),
                ),
            ),
        )

        assertThat(CsvImageColumnCountResolver.countImageColumnsIn(catalog)).isEqualTo(3)
    }

    @Test
    fun `counts a product's own images alongside its options'`() {
        val catalog = listOf(
            Product(
                images = listOf(image("vc-h.jpg"), image("vc-p1.jpg")),
                options = listOf(ProductOption(images = listOf(image("vc-s.jpg")))),
            ),
        )

        assertThat(CsvImageColumnCountResolver.countImageColumnsIn(catalog)).isEqualTo(2)
    }

    @Test
    fun `takes the widest product in the catalog, wherever it appears`() {
        val narrow = Product(options = listOf(ProductOption(images = listOf(image("n-h.jpg")))))
        val wide = Product(
            options = listOf(ProductOption(images = listOf(image("w-h.jpg"), image("w-p1.jpg"), image("w-p2.jpg")))),
        )

        assertThat(CsvImageColumnCountResolver.countImageColumnsIn(listOf(wide, narrow))).isEqualTo(3)
        assertThat(CsvImageColumnCountResolver.countImageColumnsIn(listOf(narrow, wide))).isEqualTo(3)
    }

    private fun image(fileName: String): Image = Image(url = "http://i/$fileName")
}
