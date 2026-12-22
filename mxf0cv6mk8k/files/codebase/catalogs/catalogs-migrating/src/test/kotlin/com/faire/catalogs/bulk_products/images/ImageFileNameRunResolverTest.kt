package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageFileNameRunResolverTest {

    @Test
    fun `resolve should return a run without a space as itself`() {
        assertThat(resolve("IMG_001.jpg", uploadedFileNames = setOf())).containsExactly("IMG_001.jpg")
    }

    @Test
    fun `resolve should keep pieces that each match an uploaded file separate`() {
        assertThat(resolve("front.jpg back.jpg", setOf("front.jpg", "back.jpg")))
            .containsExactly("front.jpg", "back.jpg")
    }

    @Test
    fun `resolve should join two pieces whose joined name matches when neither matches alone`() {
        assertThat(resolve("Blue Mug.jpg", setOf("blue_mug.jpg"))).containsExactly("Blue Mug.jpg")
    }

    @Test
    fun `resolve should not join pieces when one of them matches on its own`() {
        assertThat(resolve("blue mug.jpg", setOf("blue_mug.jpg", "mug.jpg"))).containsExactly("blue", "mug.jpg")
    }

    @Test
    fun `resolve should join three or more pieces`() {
        assertThat(resolve("Blue Mug Front View.jpg", setOf("blue_mug_front_view.jpg")))
            .containsExactly("Blue Mug Front View.jpg")
    }

    @Test
    fun `resolve should join the longest matching stretch`() {
        assertThat(resolve("blue mug front.jpg", setOf("blue_mug", "blue_mug_front.jpg")))
            .containsExactly("blue mug front.jpg")
    }

    @Test
    fun `resolve should keep a matching piece and join the two pieces after it`() {
        assertThat(resolve("logo.png Blue Mug.jpg", setOf("logo.png", "blue_mug.jpg")))
            .containsExactly("logo.png", "Blue Mug.jpg")
    }

    @Test
    fun `resolve should not join a stretch across a piece that matches on its own`() {
        assertThat(resolve("blue mug.jpg red", setOf("blue_mug.jpg_red", "mug.jpg")))
            .containsExactly("blue", "mug.jpg", "red")
    }

    @Test
    fun `resolve should join pieces whose joined name matches an uploaded file without its extension`() {
        assertThat(resolve("Blue Mug", setOf("blue_mug.jpg"))).containsExactly("Blue Mug")
    }

    @Test
    fun `resolve should join pieces when both names match without their extensions`() {
        assertThat(resolve("Blue Mug.jpeg", setOf("blue_mug.jpg"))).containsExactly("Blue Mug.jpeg")
    }

    @Test
    fun `resolve should ignore case and read spaces as underscores when matching`() {
        assertThat(resolve("BLUE Mug.JPG", setOf("blue_mug.jpg"))).containsExactly("BLUE Mug.JPG")
    }

    @Test
    fun `resolve should normalize uploaded names the same way as the run`() {
        assertThat(resolve("red mug.jpg", setOf("Red Mug.jpg"))).containsExactly("red mug.jpg")
    }

    @Test
    fun `resolve should keep every piece separate when no files were uploaded`() {
        assertThat(resolve("Blue Mug Front.jpg", uploadedFileNames = setOf()))
            .containsExactly("Blue", "Mug", "Front.jpg")
    }

    @Test
    fun `resolve should keep every piece separate when no joined name matches`() {
        assertThat(resolve("Blue Mug.jpg", setOf("red_cup.jpg"))).containsExactly("Blue", "Mug.jpg")
    }

    @Test
    fun `resolve should join pieces with a single space when the run has several spaces between them`() {
        assertThat(resolve("Blue  Mug.jpg", setOf("blue_mug.jpg"))).containsExactly("Blue Mug.jpg")
    }

    @Test
    fun `resolve should not join a word after a file name with an extension into that name`() {
        assertThat(resolve("Blue Mug.jpg Red Cup.jpg", setOf("blue_mug.jpg")))
            .containsExactly("Blue Mug.jpg", "Red", "Cup.jpg")
    }

    @Test
    fun `resolve should drop placeholder pieces between file names`() {
        assertThat(resolve("IMG_1.jpg - IMG_2.jpg #N/A", uploadedFileNames = setOf()))
            .containsExactly("IMG_1.jpg", "IMG_2.jpg")
    }

    @Test
    fun `resolve should not drop a placeholder piece to join the pieces around it`() {
        assertThat(resolve("Blue - Mug.jpg", setOf("blue_mug.jpg"))).containsExactly("Blue", "Mug.jpg")
    }

    @Test
    fun `resolve should keep a dash piece inside an uploaded file name`() {
        assertThat(resolve("Product - Blue.jpg", setOf("product_-_blue.jpg"))).containsExactly("Product - Blue.jpg")
    }

    @Test
    fun `resolve should keep a bare digit piece inside an uploaded file name`() {
        assertThat(resolve("Item 1 front.jpg", setOf("item_1_front.jpg"))).containsExactly("Item 1 front.jpg")
    }

    @Test
    fun `resolve should keep a bare digit piece when a file with that name was uploaded`() {
        assertThat(resolve("front.jpg 1", setOf("1.jpg"))).containsExactly("front.jpg", "1")
    }

    @Test
    fun `resolve should stop looking up a stretch once its earlier pieces are longer than every uploaded name`() {
        val lookedUp = mutableListOf<String>()
        val lookup = object : ImageFileNameLookup {
            override val longestNameLength = 3

            override fun matches(candidate: String): Boolean {
                lookedUp += candidate
                return false
            }
        }

        val resolved = ImageFileNameRunResolver.resolve(List(1000) { "x" }.joinToString(separator = " "), lookup)

        assertThat(resolved).hasSize(1000)
        assertThat(lookedUp.maxOf { it.length }).isEqualTo("x x x".length)
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "Blue Mug.jpg | shoot_a____blue_mug.jpg | Blue Mug.jpg",
            "Shoot A    IMG_1.jpg | img_1.jpg shoot_a____img_1.jpg | Shoot A IMG_1.jpg",
            "front.jpg Shoot A IMG_1.jpg | front.jpg img_1.jpg shoot_a____img_1.jpg | front.jpg, Shoot A IMG_1.jpg",
            "IMG_1.jpg | img_1.jpg shoot_a____img_1.jpg | IMG_1.jpg",
            "IMG_1.jpg IMG_2.jpg | a____img_1.jpg a____img_2.jpg | IMG_1.jpg, IMG_2.jpg",
            "front.jpg 1 | shoot_a____1.jpg | front.jpg, 1",
        ],
    )
    fun `resolve should read folded uploads by full name first, then by leaf`(run: String, keys: String, names: String) {
        assertThat(resolve(run, keys.split(' ').toSet())).containsExactlyElementsOf(names.split(", "))
    }

    private fun resolve(run: String, uploadedFileNames: Set<String>): List<String> {
        return ImageFileNameRunResolver.resolve(run, UploadedImageFileNames(uploadedFileNames))
    }
}
