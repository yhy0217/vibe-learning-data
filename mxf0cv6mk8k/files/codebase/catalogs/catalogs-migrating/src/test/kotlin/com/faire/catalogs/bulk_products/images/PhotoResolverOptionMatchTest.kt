package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.images.PhotoMatchTier.EXACT
import com.faire.catalogs.bulk_products.images.PhotoMatchTier.LIKELY
import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.catalogs.bulk_products.settings.BulkImageMatcherConfig
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

private const val MAX_OPTIONS_PER_PRODUCT = 1_500
private const val MAX_STYLE_LENGTH_FOR_KEY = 230
private const val SQS_MAX_MESSAGE_BYTES = 256 * 1024 - 512
private val CAP_VIEW_WORDS =
    listOf("front", "back", "side", "left", "right", "top", "bottom", "detail", "closeup", "flat")
private val ATTACH_ALL = BulkImageMatcher.entries.associateWith {
    BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.KEEP_TEMPLATE)
}

private data class SheetRow(val sku: String?, val optionValues: List<String?>)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoResolverOptionMatchTest {
    private val n41Product = product(
        1,
        style = "AB1234",
        rows = listOf(
            SheetRow("AB1234-BLACK", listOf("Black", "S")),
            SheetRow("AB1234-BLACK", listOf("Black", "M")),
            SheetRow("AB1234-RED", listOf("Red", "S")),
        ),
    )

    @Test
    fun `resolve should give a photo named by an option SKU to its product and to every option with that SKU`() {
        val resolution = resolve(listOf(n41Product), setOf("AB1234-BLACK.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "AB1234-BLACK.jpg", BulkImageMatcher.SKU, listOf(1, 2)))
    }

    @Test
    fun `resolve should give a photo named by the style and a colour to the product and the options of that colour`() {
        val rows = listOf(SheetRow(null, listOf("Black")), SheetRow(null, listOf("Red")))
        val products = listOf(product(1, style = "AB1234", rows = rows))

        val resolution = resolve(products, setOf("ab1234 red.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ab1234 red.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, listOf(2)))
    }

    @ParameterizedTest
    @ValueSource(strings = ["AB1234_front.jpg", "AB1234_2.jpg", "AB1234-(3).jpg"])
    fun `resolve should give a photo named by the style and a view word to the product alone, exactly`(key: String) {
        val resolution = resolve(listOf(n41Product), setOf(key))

        assertThat(resolution).isEqualTo(assigned(1, key, BulkImageMatcher.IDENTIFIER_SUFFIX, listOf()))
    }

    @Test
    fun `resolve should give a photo named by the style, a colour and a view word to the options of that colour`() {
        val resolution = resolve(listOf(n41Product), setOf("AB1234_Black_front.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "AB1234_Black_front.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, listOf(1, 2)))
    }

    @Test
    fun `resolve should only guess a photo whose colour is not written as one of the product's colours`() {
        val resolution = resolve(listOf(n41Product), setOf("AB1234_BLK_front.jpg"))

        assertThat(resolution).isEqualTo(
            assigned(1, "AB1234_BLK_front.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, listOf(), LIKELY),
        )
    }

    @Test
    fun `resolve should refuse a style and a view word when the style is under five letters and digits`() {
        val products = listOf(product(1, style = "AB12", rows = listOf(SheetRow("AB12-RED", listOf("Red")))))

        val resolution = resolve(products, setOf("AB12_front.jpg"))

        assertThat(resolution).isEqualTo(unassigned("AB12_front.jpg", UnassignedPhotoReason.IDENTIFIER_TOO_SHORT, 1))
    }

    @Test
    fun `resolve should give a photo named by the product name and an option value to the options with that value`() {
        val rows = listOf(SheetRow(null, listOf("Red")), SheetRow(null, listOf("Blue")))
        val products = listOf(product(1, name = "Rose Mug", rows = rows))

        val resolution = resolve(products, setOf("Rose Mug_blue.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "Rose Mug_blue.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, listOf(2)))
    }

    @Test
    fun `resolve should give a photo named by the full option key to that option only`() {
        val resolution = resolve(listOf(n41Product), setOf("AB1234_black_m.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "AB1234_black_m.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, listOf(2)))
    }

    @Test
    fun `resolve should give a photo whose option value is in two option dimensions to the product only`() {
        val rows = listOf(SheetRow("MUG100-A", listOf("Natural", "Gloss")), SheetRow("MUG100-B", listOf("Red", "Natural")))
        val products = listOf(product(1, style = "MUG100", rows = rows))

        val resolution = resolve(products, setOf("MUG100_natural.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "MUG100_natural.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, listOf()))
    }

    @Test
    fun `resolve should never read a digits-only or one-character value as an option value`() {
        val products = listOf(product(1, style = "AB1234", rows = listOf(SheetRow(null, listOf("2")), SheetRow(null, listOf("S")))))

        val resolution = resolve(products, setOf("AB1234_2.jpg", "AB1234_s.jpg"))

        assertThat(resolution.assignments.getValue(1)).containsExactly(
            PhotoAssignment("AB1234_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, EXACT, stayDraft = false),
            PhotoAssignment("AB1234_s.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
        )
    }

    @Test
    fun `resolve should give an option to the first photo in the product's photo order that names it`() {
        val resolution = resolve(listOf(n41Product), setOf("AB1234-RED.jpg", "AB1234_red_front.jpg"))

        assertThat(resolution.assignments.getValue(1)).containsExactly(
            PhotoAssignment("AB1234-RED.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = false, optionRowNumbers = listOf(3)),
            PhotoAssignment("AB1234_red_front.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, EXACT, stayDraft = false),
        )
    }

    @Test
    fun `resolve should give a photo to the product whose whole SKU is its name over one it names with an option`() {
        val products = listOf(
            product(1, rows = listOf(SheetRow("ROSEBUD-RED", listOf()))),
            product(2, rows = listOf(SheetRow("ROSEBUD", listOf("Red")))),
        )

        val resolution = resolve(products, setOf("rosebud_red.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "rosebud_red.jpg", BulkImageMatcher.SKU, listOf(1)))
    }

    @Test
    fun `resolve should leave a photo to nobody when two products own the identifier it names with an option`() {
        val products = listOf(
            product(1, style = "AB1234", rows = listOf(SheetRow("X1", listOf("Red")))),
            product(2, style = "AB1234", rows = listOf(SheetRow("X2", listOf("Red")))),
        )

        val resolution = resolve(products, setOf("AB1234_red.jpg"))

        assertThat(resolution).isEqualTo(unassigned("AB1234_red.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should keep an exact option photo off an update row with today's reason`() {
        val products = listOf(n41Product.copy(isUpdate = true))

        val resolution = resolve(products, setOf("AB1234_red.jpg"))

        assertThat(resolution).isEqualTo(unassigned("AB1234_red.jpg", UnassignedPhotoReason.UPDATE_ROW_ONLY, 1))
    }

    @Test
    fun `resolve should keep a style and a view word under the suffix matcher's behaviour, not the style matcher's`() {
        val behaviours = mapOf(
            BulkImageMatcher.STYLE_CODE to BulkImageMatcherConfig(Delivery.LOG_ONLY, StatusBehaviour.KEEP_TEMPLATE),
            BulkImageMatcher.IDENTIFIER_SUFFIX to BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.STAY_DRAFT),
        )

        val resolution = resolve(listOf(n41Product), setOf("AB1234_front.jpg"), behaviours)

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(1 to listOf(PhotoAssignment("AB1234_front.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, EXACT, true))),
                listOf(),
            ),
        )
    }

    @Test
    fun `resolve should read a view word that is also an option value as the option value`() {
        val rows = listOf(SheetRow(null, listOf("Left")), SheetRow(null, listOf("Right")))
        val products = listOf(product(1, style = "AB1234", rows = rows))

        val resolution = resolve(products, setOf("AB1234_left.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "AB1234_left.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, listOf(1)))
    }

    @Test
    fun `resolve should give a product at the option cap one option entry per row, small enough for the job queue`() {
        val style = "S".repeat(MAX_STYLE_LENGTH_FOR_KEY)
        val rows = (1..MAX_OPTIONS_PER_PRODUCT).map { SheetRow(sku = null, optionValues = listOf("Black", "Size $it")) }
        val listing = CAP_VIEW_WORDS.mapToSet { "${style}_black_$it.jpg" }

        val resolution = resolve(listOf(product(1, style = style, rows = rows)), listing)

        val assignedImages = PhotoAssignmentAudit.of(resolution).assignedImagesByRowNumber.getValue(1)
        assertThat(assignedImages.filter { it.slot == AssignedImage.PRODUCT_SLOT }).hasSize(CAP_VIEW_WORDS.size)
        assertThat(assignedImages.filter { it.slot == AssignedImage.OPTION_SLOT }).hasSize(MAX_OPTIONS_PER_PRODUCT)
        assertThat(gzippedSize(Gson().toJson(assignedImages))).isLessThan(SQS_MAX_MESSAGE_BYTES)
    }

    private fun gzippedSize(json: String): Int {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(json.toByteArray()) }
        return bytes.size()
    }

    private fun resolve(
        products: List<PhotoSheetProduct>,
        listing: Set<String>,
        behaviours: Map<BulkImageMatcher, BulkImageMatcherConfig> = ATTACH_ALL,
    ): PhotoResolution {
        return PhotoResolver.resolve(PhotoSheetView(products), listing, behaviours, matchByProductName = false)
    }

    private fun assigned(
        firstRowNumber: Int,
        key: String,
        matcher: BulkImageMatcher,
        optionRowNumbers: List<Int>,
        tier: PhotoMatchTier = EXACT,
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
        style: String? = null,
        rows: List<SheetRow>,
    ): PhotoSheetProduct {
        return PhotoSheetProduct(
            firstRowNumber = firstRowNumber,
            isUpdate = false,
            name = name,
            rows = rows.mapIndexed { index, row ->
                PhotoSheetRow(firstRowNumber + index, row.sku, imageCells = listOf(), optionValues = row.optionValues)
            },
            style = style,
        )
    }
}
