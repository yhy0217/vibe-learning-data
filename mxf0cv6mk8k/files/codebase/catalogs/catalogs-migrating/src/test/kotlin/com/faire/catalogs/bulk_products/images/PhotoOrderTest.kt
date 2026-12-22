package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val IDENTIFIERS = ProductIdentifierDeriver.derive(listOf("AD2477-BLACK", "AD2477-RED"))

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoOrderTest {

    @Test
    fun `comparator should order numeric suffixes by value`() {
        val placements = listOf(
            placement("a_10.jpg", listOf("10")),
            placement("a_9.jpg", listOf("9")),
            placement("a_100.jpg", listOf("100")),
        )

        assertThat(placements.sortedWith(PhotoOrder.comparator).map { it.key })
            .containsExactly("a_9.jpg", "a_10.jpg", "a_100.jpg")
    }

    @Test
    fun `comparator should treat leading zeros as equal in value and break the tie by file name`() {
        val placements = listOf(
            placement("b_2.jpg", listOf("2")),
            placement("a_002.jpg", listOf("002")),
            placement("c_1.jpg", listOf("01")),
        )

        assertThat(placements.sortedWith(PhotoOrder.comparator).map { it.key })
            .containsExactly("c_1.jpg", "a_002.jpg", "b_2.jpg")
    }

    @Test
    fun `comparator should treat a number in parentheses as the same number`() {
        val placements = listOf(
            placement("a_3.jpg", listOf("3")),
            placement("a_(2).jpg", listOf("(2)")),
            placement("a_2.jpg", listOf("2")),
        )

        assertThat(placements.sortedWith(PhotoOrder.comparator).map { it.key })
            .containsExactly("a_(2).jpg", "a_2.jpg", "a_3.jpg")
    }

    @Test
    fun `comparator should put no suffix first, then numbers, then words by file name`() {
        val placements = listOf(
            placement("a_side.jpg", listOf("side")),
            placement("a_2.jpg", listOf("2")),
            placement("a_back.jpg", listOf("back")),
            placement("a.jpg"),
            placement("a_(2.jpg", listOf("(2")),
            placement("a_2_3.jpg", listOf("2", "3")),
        )

        assertThat(placements.sortedWith(PhotoOrder.comparator).map { it.key })
            .containsExactly("a.jpg", "a_2.jpg", "a_(2.jpg", "a_2_3.jpg", "a_back.jpg", "a_side.jpg")
    }

    @Test
    fun `comparator should order groups before suffixes`() {
        val placements = listOf(
            PhotoPlacement("option.jpg", group = 2, suffix = listOf()),
            PhotoPlacement("style_back.jpg", group = 0, suffix = listOf("back")),
            PhotoPlacement("name.jpg", group = 1, suffix = listOf()),
        )

        assertThat(placements.sortedWith(PhotoOrder.comparator).map { it.key })
            .containsExactly("style_back.jpg", "name.jpg", "option.jpg")
    }

    @Test
    fun `placementOf should put style photos, then name photos, then option photos in option order`() {
        val placements = listOf(
            placementOf("red.jpg", "ad2477 red", BulkImageMatcher.SKU),
            placementOf("black.jpg", "ad2477 black", BulkImageMatcher.SKU),
            placementOf("name.jpg", "kraft bag", BulkImageMatcher.NORMALISED_PRODUCT_NAME),
            placementOf("legacy.jpg", stem = null, matcher = null),
            placementOf("style.jpg", "ad2477", BulkImageMatcher.STYLE_CODE),
        )

        assertThat(placements.map { it.group }).containsExactly(3, 2, 1, 1, 0)
        assertThat(placements.map { it.suffix }).containsOnly(listOf())
    }

    @Test
    fun `placementOf should read a suffix match by its longest identifier`() {
        assertThat(placementOf("a.jpg", "ad2477 red back 2", BulkImageMatcher.IDENTIFIER_SUFFIX))
            .isEqualTo(PhotoPlacement("a.jpg", group = 3, suffix = listOf("back", "2")))
        assertThat(placementOf("b.jpg", "ad2477 front", BulkImageMatcher.IDENTIFIER_SUFFIX))
            .isEqualTo(PhotoPlacement("b.jpg", group = 0, suffix = listOf("front")))
    }

    @Test
    fun `placementOf should read a suffix of more than three tokens by the identifier it starts with`() {
        assertThat(placementOf("a.jpg", "ad2477 red front left top view", BulkImageMatcher.IDENTIFIER_SUFFIX))
            .isEqualTo(PhotoPlacement("a.jpg", group = 3, suffix = listOf("front", "left", "top", "view")))
        assertThat(placementOf("b.jpg", "ad2477 a b c d e", BulkImageMatcher.IDENTIFIER_SUFFIX))
            .isEqualTo(PhotoPlacement("b.jpg", group = 0, suffix = listOf("a", "b", "c", "d", "e")))
    }

    @Test
    fun `placementOf should read a run-on style match by the style and the tokens run on after it`() {
        assertThat(placementOf("a.jpg", "ad2477front 2", BulkImageMatcher.STYLE_CODE))
            .isEqualTo(PhotoPlacement("a.jpg", group = 0, suffix = listOf("front", "2")))
        assertThat(placementOf("b.jpg", "ad24773", BulkImageMatcher.STYLE_CODE))
            .isEqualTo(PhotoPlacement("b.jpg", group = 0, suffix = listOf("3")))
    }

    @Test
    fun `placementOf should read a run-on SKU match by its longest option SKU and the tokens run on after it`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("AB123", "AB1234"))

        assertThat(PhotoOrder.placementOf("a.jpg", "ab1234front 2", BulkImageMatcher.SKU, identifiers))
            .isEqualTo(PhotoPlacement("a.jpg", group = 3, suffix = listOf("front", "2")))
        assertThat(PhotoOrder.placementOf("b.jpg", "ab123x", BulkImageMatcher.SKU, identifiers))
            .isEqualTo(PhotoPlacement("b.jpg", group = 2, suffix = listOf("x")))
        assertThat(placementOf("c.jpg", "ad2477 redback", BulkImageMatcher.SKU))
            .isEqualTo(PhotoPlacement("c.jpg", group = 3, suffix = listOf("back")))
    }

    @Test
    fun `placementOf should read a run-on match on a multi-token style`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("X-DARK-RED", "X-DARK-BLUE"))

        val placement = PhotoOrder.placementOf("a.jpg", "x darkfront left", BulkImageMatcher.STYLE_CODE, identifiers)

        assertThat(placement).isEqualTo(PhotoPlacement("a.jpg", group = 0, suffix = listOf("front", "left")))
    }

    @Test
    fun `placementOf should sort an identifier that is both an option SKU and the style with its option`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("CV5000", "CV5000-RED"))

        val placement = PhotoOrder.placementOf("a.jpg", "cv5000 2", BulkImageMatcher.IDENTIFIER_SUFFIX, identifiers)

        assertThat(placement).isEqualTo(PhotoPlacement("a.jpg", group = 2, suffix = listOf("2")))
    }

    @Test
    fun `placementOf should place a first-part match in the style group, exactly or by suffix`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("AD2477-VR-BLACK"))

        assertThat(PhotoOrder.placementOf("a.jpg", "ad2477", BulkImageMatcher.STYLE_CODE, identifiers))
            .isEqualTo(PhotoPlacement("a.jpg", group = 0, suffix = listOf()))
        assertThat(PhotoOrder.placementOf("b.jpg", "ad2477 2", BulkImageMatcher.IDENTIFIER_SUFFIX, identifiers))
            .isEqualTo(PhotoPlacement("b.jpg", group = 0, suffix = listOf("2")))
        assertThat(PhotoOrder.placementOf("c.jpg", "ad2477 a b c", BulkImageMatcher.IDENTIFIER_SUFFIX, identifiers))
            .isEqualTo(PhotoPlacement("c.jpg", group = 0, suffix = listOf("a", "b", "c")))
    }

    private fun placement(key: String, suffix: List<String> = listOf()): PhotoPlacement {
        return PhotoPlacement(key, group = 0, suffix = suffix)
    }

    private fun placementOf(key: String, stem: String?, matcher: BulkImageMatcher?): PhotoPlacement {
        return PhotoOrder.placementOf(key, stem, matcher, IDENTIFIERS)
    }
}
