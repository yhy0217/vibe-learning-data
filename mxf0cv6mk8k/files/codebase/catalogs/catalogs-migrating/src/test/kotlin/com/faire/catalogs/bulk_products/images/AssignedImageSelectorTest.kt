package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIRST_ROW_NUMBER = 4
private const val SECOND_ROW_NUMBER = 5
private const val THIRD_ROW_NUMBER = 6
private const val VARIANT_IMAGE = "variant.jpg"

private val SKU_IMAGE = assignedImage(key = "bc-01.jpg", matcherName = "SKU")
private val STYLE_IMAGE = assignedImage(key = "bc_2.jpg", matcherName = "STYLE_CODE")
private val UNKNOWN_MATCHER_IMAGE = assignedImage(key = "bc-ai.jpg", matcherName = "A_LATER_MATCHER")
private val PRODUCT_NAME_IMAGE = assignedImage(key = "red_cape.jpg", matcherName = AssignedImage.PRODUCT_NAME_MATCHER_NAME)
private val SKU_FIRST_OPTION_IMAGE = SKU_IMAGE.copy(slot = AssignedImage.OPTION_SLOT)
private val SKU_SECOND_OPTION_IMAGE = SKU_FIRST_OPTION_IMAGE.copy(rowNumber = SECOND_ROW_NUMBER)
private val NO_NAMES = listOf("", " ")
private val TEN_MATCHED_IMAGES = (1..10).map { assignedImage(key = "bc-01_$it.jpg", matcherName = "SKU") }
private val EMPTY_FIRST_ROW = row(FIRST_ROW_NUMBER)
private val EMPTY_SECOND_ROW = row(SECOND_ROW_NUMBER)
private val EMPTY_THIRD_ROW = row(THIRD_ROW_NUMBER)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class AssignedImageSelectorTest {
    @Test
    fun `should attach every assigned image in order to a new product with no image names`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(SKU_IMAGE, PRODUCT_NAME_IMAGE, STYLE_IMAGE, UNKNOWN_MATCHER_IMAGE),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW, row(SECOND_ROW_NUMBER, productImageNames = listOf())),
        )

        assertThat(images).containsExactly(SKU_IMAGE, PRODUCT_NAME_IMAGE, STYLE_IMAGE, UNKNOWN_MATCHER_IMAGE)
    }

    @Test
    fun `should attach nothing to a product whose first row has product image names`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(SKU_IMAGE, PRODUCT_NAME_IMAGE, SKU_FIRST_OPTION_IMAGE),
            isEdit = false,
            rows = listOf(row(FIRST_ROW_NUMBER, productImageNames = listOf("hero.jpg")), EMPTY_SECOND_ROW),
        )

        assertThat(images).isEmpty()
    }

    @Test
    fun `should attach only the product-name image when only an option row has product image names`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(SKU_IMAGE, PRODUCT_NAME_IMAGE, SKU_FIRST_OPTION_IMAGE),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW, row(SECOND_ROW_NUMBER, productImageNames = listOf(VARIANT_IMAGE))),
        )

        assertThat(images).containsExactly(PRODUCT_NAME_IMAGE)
    }

    @Test
    fun `should skip the product-name image when the first row has an option image`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(PRODUCT_NAME_IMAGE),
            isEdit = false,
            rows = listOf(row(FIRST_ROW_NUMBER, optionImage = VARIANT_IMAGE)),
        )

        assertThat(images).isEmpty()
    }

    @Test
    fun `should attach only the product-name image to an update with no image names`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(SKU_IMAGE, PRODUCT_NAME_IMAGE, STYLE_IMAGE, SKU_FIRST_OPTION_IMAGE),
            isEdit = true,
            rows = listOf(EMPTY_FIRST_ROW),
        )

        assertThat(images).containsExactly(PRODUCT_NAME_IMAGE)
    }

    @Test
    fun `should skip an image for a slot this job does not know`() {
        val laterSlotImage = SKU_IMAGE.copy(key = "bc-01_red.jpg", slot = "A_LATER_SLOT")

        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(laterSlotImage, SKU_IMAGE),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW),
        )

        assertThat(images).containsExactly(SKU_IMAGE)
    }

    @Test
    fun `should attach a key assigned twice only once`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(SKU_IMAGE, SKU_IMAGE.copy(matcherName = "STYLE_CODE")),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW),
        )

        assertThat(images).containsExactly(SKU_IMAGE)
    }

    @Test
    fun `should attach the option entries of an attached photo after the product entries`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(SKU_IMAGE, SKU_FIRST_OPTION_IMAGE, SKU_SECOND_OPTION_IMAGE, STYLE_IMAGE),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW, EMPTY_SECOND_ROW, EMPTY_THIRD_ROW),
        )

        assertThat(images).containsExactly(SKU_IMAGE, STYLE_IMAGE, SKU_FIRST_OPTION_IMAGE, SKU_SECOND_OPTION_IMAGE)
    }

    @Test
    fun `should keep a filled option image and still attach the product's rule images`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(SKU_IMAGE, SKU_FIRST_OPTION_IMAGE, SKU_SECOND_OPTION_IMAGE),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW, row(SECOND_ROW_NUMBER, optionImage = VARIANT_IMAGE)),
        )

        assertThat(images).containsExactly(SKU_IMAGE, SKU_FIRST_OPTION_IMAGE)
    }

    @Test
    fun `should skip an option entry whose photo has no product entry`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(STYLE_IMAGE, SKU_FIRST_OPTION_IMAGE),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW),
        )

        assertThat(images).containsExactly(STYLE_IMAGE)
    }

    @Test
    fun `should skip an option entry for a row the product does not have`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(SKU_IMAGE, SKU_SECOND_OPTION_IMAGE),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW),
        )

        assertThat(images).containsExactly(SKU_IMAGE)
    }

    @Test
    fun `should skip an option entry of a product-name photo`() {
        val productNameOptionImage = PRODUCT_NAME_IMAGE.copy(slot = AssignedImage.OPTION_SLOT)

        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(PRODUCT_NAME_IMAGE, productNameOptionImage),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW),
        )

        assertThat(images).containsExactly(PRODUCT_NAME_IMAGE)
    }

    @Test
    fun `should attach only the first option entry of a row`() {
        val styleFirstOptionImage = STYLE_IMAGE.copy(slot = AssignedImage.OPTION_SLOT)

        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = listOf(SKU_IMAGE, STYLE_IMAGE, SKU_FIRST_OPTION_IMAGE, styleFirstOptionImage),
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW),
        )

        assertThat(images).containsExactly(SKU_IMAGE, STYLE_IMAGE, SKU_FIRST_OPTION_IMAGE)
    }

    @Test
    fun `should keep the product within ten images counting a filled option image`() {
        val cutImage = TEN_MATCHED_IMAGES.last()
        val cutOptionImage = cutImage.copy(rowNumber = FIRST_ROW_NUMBER, slot = AssignedImage.OPTION_SLOT)

        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = TEN_MATCHED_IMAGES + cutOptionImage,
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW, row(SECOND_ROW_NUMBER, optionImage = VARIANT_IMAGE)),
        )

        assertThat(images).containsExactlyElementsOf(TEN_MATCHED_IMAGES.dropLast(1))
        assertThat((images.map { it.key } + VARIANT_IMAGE).distinct()).hasSize(10)
    }

    @Test
    fun `should not count a filled option image that names a matched photo`() {
        val images = AssignedImageSelector.imagesToAttach(
            assignedImages = TEN_MATCHED_IMAGES,
            isEdit = false,
            rows = listOf(EMPTY_FIRST_ROW, row(SECOND_ROW_NUMBER, optionImage = TEN_MATCHED_IMAGES.last().key)),
        )

        assertThat(images).containsExactlyElementsOf(TEN_MATCHED_IMAGES)
    }
}

private fun row(
    rowNumber: Int,
    productImageNames: List<String> = NO_NAMES,
    optionImage: String? = null,
): AssignedImageSelector.Row {
    return AssignedImageSelector.Row(rowNumber, productImageNames, optionImage)
}

private fun assignedImage(key: String, matcherName: String): AssignedImage {
    return AssignedImage(
        key = key,
        rowNumber = FIRST_ROW_NUMBER,
        slot = AssignedImage.PRODUCT_SLOT,
        matcherName = matcherName,
        stayDraft = false,
    )
}
