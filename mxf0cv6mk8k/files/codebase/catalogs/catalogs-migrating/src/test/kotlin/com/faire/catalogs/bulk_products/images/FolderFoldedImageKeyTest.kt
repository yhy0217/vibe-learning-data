package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class FolderFoldedImageKeyTest {

    @ParameterizedTest
    @CsvSource(
        "shoot_a____img_1.jpg, img_1.jpg",
        "a____b____img_1.jpg, img_1.jpg",
        "shoot_a_____mg_1234.jpg, mg_1234.jpg _mg_1234.jpg",
        "img_1.jpg, img_1.jpg",
        "img___1.jpg, img___1.jpg",
        "shoot_a____, shoot_a____",
        "ab, ab",
    )
    fun `leavesOf should return every leaf after the last delimiter, or the whole key`(key: String, leaves: String) {
        assertThat(FolderFoldedImageKey.leavesOf(key)).containsExactlyElementsOf(leaves.split(' '))
        assertThat(FolderFoldedImageKey.leafOf(key)).isEqualTo(leaves.substringBefore(' '))
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "shoot_a____img_1.jpg other.jpg | img_1 | shoot_a____img_1.jpg | false",
            "shoot_a____img_1.jpg other.jpg | img_1.png | shoot_a____img_1.jpg | false",
            "a____b____img_1.jpg | img_1.jpg | a____b____img_1.jpg | true",
            "shoot_a____img_1.jpg | shoot_a_img_1.jpg | shoot_a____img_1.jpg | true",
            "b____img_1.jpg a____img_1.jpg | img_1.jpg | |",
            "a____a_b.jpg a____b.jpg | a_b.jpg | a____b.jpg | true",
            "shoot_a_____mg_1234.jpg | _MG_1234.JPG | shoot_a_____mg_1234.jpg | true",
            "shoot_a_____img_1.jpg | IMG_1.jpg | shoot_a_____img_1.jpg | true",
            "img_1.jpg | img_1.jpg | |",
        ],
    )
    fun `match should find the one folded key a name gives`(keys: String, name: String, key: String?, exact: Boolean?) {
        val match = FolderFoldedImageKeys(keys.split(' ')).match(name, productSkus = listOf())

        assertThat(match).isEqualTo(key?.let { FolderFoldedKeyMatch(it, exact!!) })
    }

    @Test
    fun `matchProductName should find a folded key whose leaf without its extension is the name`() {
        val keys = FolderFoldedImageKeys(setOf("b____blue_mug.jpg", "cv5000-red____blue_mug.png"))

        assertThat(keys.matchProductName("blue_mug", listOf("CV5000-RED", "CV5000-BLUE"))).isEqualTo("cv5000-red____blue_mug.png")
        assertThat(keys.matchProductName("blue_mug", listOf())).isNull()
    }
}
