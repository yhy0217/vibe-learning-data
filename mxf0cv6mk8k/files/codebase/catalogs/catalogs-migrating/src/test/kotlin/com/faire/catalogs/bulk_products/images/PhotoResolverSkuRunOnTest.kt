package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.images.PhotoMatchTier.EXACT
import com.faire.catalogs.bulk_products.images.PhotoMatchTier.LIKELY
import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.catalogs.bulk_products.settings.BulkImageMatcherConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private val ATTACH = BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.KEEP_TEMPLATE)
private val LOG_ONLY = BulkImageMatcherConfig(Delivery.LOG_ONLY, StatusBehaviour.KEEP_TEMPLATE)
private val ATTACH_ALL = BulkImageMatcher.entries.associateWith { ATTACH }
private val LOG_ONLY_ALL = BulkImageMatcher.entries.associateWith { LOG_ONLY }

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoResolverSkuRunOnTest {

    @ParameterizedTest
    @ValueSource(strings = ["AB1234front.jpg", "ab1234Front2.jpg", "ab1234front_left.jpg", "ab1234b.jpg"])
    fun `resolve should assign a photo whose name runs on from an option SKU as a likely SKU match`(key: String) {
        val resolution = resolve(listOf(product(1, skus = listOf("AB1234"))), setOf(key))

        assertThat(resolution).isEqualTo(assigned(1, key, BulkImageMatcher.SKU, LIKELY))
    }

    @Test
    fun `resolve should give a run-on photo to the longer option SKU over a shorter derived style`() {
        val products = listOf(
            product(1, skus = listOf("BLUELAGOON-RED", "BLUELAGOON-BLUE")),
            product(2, skus = listOf("BLUELAGOON123")),
        )

        val resolution = resolve(products, setOf("bluelagoon123a.jpg", "bluelagoonfront.jpg"))

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(PhotoAssignment("bluelagoonfront.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, false)),
                    2 to listOf(PhotoAssignment("bluelagoon123a.jpg", BulkImageMatcher.SKU, LIKELY, false)),
                ),
                listOf(),
            ),
        )
    }

    @Test
    fun `resolve should give a run-on photo to the longest option SKU it runs on from`() {
        val products = listOf(product(1, skus = listOf("AB123")), product(2, skus = listOf("AB1234")))

        val resolution = resolve(products, setOf("ab1234x.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "ab1234x.jpg", BulkImageMatcher.SKU, LIKELY))
    }

    @Test
    fun `resolve should give a photo named exactly by an option SKU to it over a shorter SKU run on into it`() {
        val products = listOf(product(1, skus = listOf("AB1234")), product(2, skus = listOf("AB1234FRONT")))

        val resolution = resolve(products, setOf("ab1234front.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "ab1234front.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(2)))
    }

    @Test
    fun `resolve should keep the style label for a run-on identifier that is both an option SKU and the style`() {
        val products = listOf(product(1, skus = listOf("AB123", "AB123-RED")))

        val resolution = resolve(products, setOf("ab123front.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ab123front.jpg", BulkImageMatcher.STYLE_CODE, LIKELY))
    }

    @Test
    fun `resolve should not attach a run-on photo whose option SKU two products share`() {
        val products = listOf(product(1, skus = listOf("AB-1234")), product(2, skus = listOf("ab_1234")))

        val resolution = resolve(products, setOf("ab-1234front.jpg"))

        assertThat(resolution).isEqualTo(unassigned("ab-1234front.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should attach text run on a digits-only SKU but not a digits-only stem`() {
        val resolution = resolve(listOf(product(1, skus = listOf("12345"))), setOf("12345front.jpg", "123456.jpg"))

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(1 to listOf(PhotoAssignment("12345front.jpg", BulkImageMatcher.SKU, LIKELY, stayDraft = false))),
                listOf(UnassignedPhoto("123456.jpg", UnassignedPhotoReason.DIGITS_ONLY, candidateCount = 1)),
            ),
        )
    }

    @Test
    fun `resolve should not attach a run-on photo to a product that has image cells`() {
        val products = listOf(product(1, skus = listOf("AB1234"), imageCells = listOf("other.jpg")))

        val resolution = resolve(products, setOf("ab1234front.jpg", "other.jpg"))

        assertThat(resolution)
            .isEqualTo(unassigned("ab1234front.jpg", UnassignedPhotoReason.CANDIDATE_HAS_IMAGE_CELLS, 1))
    }

    @Test
    fun `resolve should not attach a run-on photo while the SKU matcher only logs`() {
        val resolution = resolve(listOf(product(1, skus = listOf("AB1234"))), setOf("ab1234front.jpg"), LOG_ONLY_ALL)

        assertThat(resolution).isEqualTo(unassigned("ab1234front.jpg", UnassignedPhotoReason.LOG_ONLY_MATCHER, 1))
    }

    @Test
    fun `resolve should keep the legacy name match over a run-on SKU while every matcher only logs`() {
        val products = listOf(product(1, name = "AB1234Front", skus = listOf("AB1234")))

        val resolution = resolve(products, setOf("ab1234front.jpg"), LOG_ONLY_ALL, matchByProductName = true)

        assertThat(resolution).isEqualTo(assigned(1, "ab1234front.jpg", matcher = null, tier = EXACT))
    }

    @Test
    fun `resolve should order run-on photos with their option's exact photo, in option order`() {
        val products = listOf(product(1, skus = listOf("AB1235", "AB1234")))
        val listing = setOf("ab1234front.jpg", "ab12342.jpg", "ab1234.jpg", "ab1235back.jpg", "ab1235.jpg")

        val resolution = resolve(products, listing)

        assertThat(resolution.assignments.getValue(1)).containsExactly(
            PhotoAssignment("ab1235.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = false, optionRowNumbers = listOf(1)),
            PhotoAssignment("ab1235back.jpg", BulkImageMatcher.SKU, LIKELY, stayDraft = false),
            PhotoAssignment("ab1234.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = false, optionRowNumbers = listOf(2)),
            PhotoAssignment("ab12342.jpg", BulkImageMatcher.SKU, LIKELY, stayDraft = false),
            PhotoAssignment("ab1234front.jpg", BulkImageMatcher.SKU, LIKELY, stayDraft = false),
        )
        assertThat(resolution.unassigned).isEmpty()
    }

    private fun resolve(
        products: List<PhotoSheetProduct>,
        listing: Set<String>,
        behaviours: Map<BulkImageMatcher, BulkImageMatcherConfig> = ATTACH_ALL,
        matchByProductName: Boolean = false,
    ): PhotoResolution = PhotoResolver.resolve(PhotoSheetView(products), listing, behaviours, matchByProductName)

    private fun assigned(
        firstRowNumber: Int,
        key: String,
        matcher: BulkImageMatcher?,
        tier: PhotoMatchTier,
        optionRowNumbers: List<Int> = listOf(),
    ): PhotoResolution {
        val assignment = PhotoAssignment(key, matcher, tier, stayDraft = false, optionRowNumbers = optionRowNumbers)
        return PhotoResolution(mapOf(firstRowNumber to listOf(assignment)), listOf())
    }

    private fun unassigned(key: String, reason: UnassignedPhotoReason, candidateCount: Int): PhotoResolution {
        return PhotoResolution(mapOf(), listOf(UnassignedPhoto(key, reason, candidateCount)))
    }

    private fun product(
        firstRowNumber: Int,
        name: String? = "Product $firstRowNumber",
        skus: List<String?> = listOf(null),
        imageCells: List<String> = listOf(),
    ): PhotoSheetProduct {
        return PhotoSheetProduct(
            firstRowNumber = firstRowNumber,
            isUpdate = false,
            name = name,
            rows = skus.mapIndexed { index, sku ->
                PhotoSheetRow(
                    rowNumber = firstRowNumber + index,
                    sku = sku,
                    imageCells = if (index == 0) imageCells else listOf(),
                )
            },
            style = null,
        )
    }
}
