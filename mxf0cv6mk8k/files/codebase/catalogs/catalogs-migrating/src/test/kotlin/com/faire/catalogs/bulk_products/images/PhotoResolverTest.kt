package com.faire.catalogs.bulk_products.images

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.bulk_products.images.PhotoMatchTier.EXACT
import com.faire.catalogs.bulk_products.images.PhotoMatchTier.LIKELY
import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.catalogs.bulk_products.settings.BulkImageMatcherConfig
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

private val ATTACH = BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.KEEP_TEMPLATE)
private val ATTACH_ALL = BulkImageMatcher.entries.associateWith { ATTACH }
private const val LARGE_LISTING_SIZE = 5_000

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoResolverTest {

    @Test
    fun `resolve should assign a photo named by a product's option SKU`() {
        val resolution = resolve(listOf(product(1, skus = listOf("AD2477-VR-BLACK"))), setOf("ad2477-vr_black.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ad2477-vr_black.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(1)))
    }

    @Test
    fun `resolve should assign a photo named by a product's style identifier`() {
        val products = listOf(product(1, skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED")))

        val resolution = resolve(products, setOf("ad2477-vr.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ad2477-vr.jpg", BulkImageMatcher.STYLE_CODE, LIKELY))
    }

    @Test
    fun `resolve should assign a photo named by a product's normalised name`() {
        val resolution = resolve(listOf(product(1, name = "200g Kraft Bag")), setOf("200g-kraft-bag.png"))

        assertThat(resolution).isEqualTo(assigned(1, "200g-kraft-bag.png", BulkImageMatcher.NORMALISED_PRODUCT_NAME, LIKELY))
    }

    @Test
    fun `resolve should label a photo with the first rule that matched when rules agree on one product`() {
        val products = listOf(product(1, name = "AD2477", skus = listOf("AD2477", "AD2477-RED")))

        val resolution = resolve(products, setOf("ad2477.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ad2477.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(1)))
    }

    @Test
    fun `resolve should assign every photo whose stem names the product`() {
        val resolution = resolve(listOf(product(1, skus = listOf("CV5000"))), setOf("cv5000.png", "cv5000.jpg"))

        assertThat(resolution.assignments.getValue(1).map { it.key }).containsExactly("cv5000.jpg", "cv5000.png")
    }

    @Test
    fun `resolve should mark assignments stayDraft when the matcher's status behaviour is STAY_DRAFT`() {
        val stayDraft = ATTACH.copy(statusBehaviour = StatusBehaviour.STAY_DRAFT)
        val behaviours = ATTACH_ALL + (BulkImageMatcher.SKU to stayDraft)

        val resolution = resolve(listOf(product(1, skus = listOf("CV5000"))), setOf("cv5000.jpg"), behaviours)

        assertThat(resolution)
            .isEqualTo(assigned(1, "cv5000.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = true, optionRowNumbers = listOf(1)))
    }

    @Test
    fun `resolve should leave a photo named in another product's image cell to that cell`() {
        val products = listOf(
            product(1, skus = listOf("CV5000")),
            product(2, isUpdate = true, imageCells = listOf("CV5000.jpg")),
        )

        val resolution = resolve(products, setOf("cv5000.jpg"))

        assertThat(resolution).isEqualTo(PhotoResolution(mapOf(), listOf()))
    }

    @ParameterizedTest
    @ValueSource(strings = ["cv5000.jpg", "CV5000", "Cv5000.PNG", "other.jpg, CV5000.jpg", "CV5000.jpg other.jpg"])
    fun `resolve should treat every key an image cell reference can resolve to as named`(cell: String) {
        val products = listOf(
            product(1, skus = listOf("CV5000")),
            product(2, imageCells = listOf(cell)),
        )

        val resolution = resolve(products, setOf("cv5000.jpg", "cv5000.png"))

        assertThat(resolution).isEqualTo(PhotoResolution(mapOf(), listOf()))
    }

    @Test
    fun `resolve should treat a file name with spaces in an image cell as named`() {
        val products = listOf(product(1, name = "Blue Mug"), product(2, imageCells = listOf("Blue Mug.jpg")))

        val resolution = resolve(products, setOf("blue_mug.jpg"))

        assertThat(resolution).isEqualTo(PhotoResolution(mapOf(), listOf()))
    }

    @Test
    fun `resolve should not assign a photo whose SKU folds equal on two products`() {
        val products = listOf(product(1, skus = listOf("AB-123")), product(2, skus = listOf("ab_123")))

        val resolution = resolve(products, setOf("ab-123.jpg"))

        assertThat(resolution).isEqualTo(unassigned("ab-123.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should give a photo to an exact SKU over a likely name match of the same length`() {
        val products = listOf(product(1, skus = listOf("TOTE-BAG")), product(2, name = "Tote Bag"))

        val resolution = resolve(products, setOf("tote-bag.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "tote-bag.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(1)))
    }

    @Test
    fun `resolve should give a photo to an exact SKU over another product's derived style`() {
        val products = listOf(
            product(1, skus = listOf("AD2477-VR")),
            product(2, skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED")),
        )

        val resolution = resolve(products, setOf("ad2477-vr.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ad2477-vr.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(1)))
    }

    @Test
    fun `resolve should count an update row as a competing candidate`() {
        val products = listOf(product(1, skus = listOf("CV5000")), product(2, isUpdate = true, skus = listOf("CV5000")))

        val resolution = resolve(products, setOf("cv5000.jpg"))

        assertThat(resolution).isEqualTo(unassigned("cv5000.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should give an update row nothing from the automatic rules`() {
        val products = listOf(
            product(1, isUpdate = true, name = "Mug", skus = listOf("CV5000", "CV5000-RED", "CV5000-BLUE")),
        )

        val resolution = resolve(products, setOf("cv5000.jpg", "cv5000_red.jpg", "mug.jpg"))

        assertThat(resolution.assignments).isEmpty()
        assertThat(resolution.unassigned.map { it.reason }).containsOnly(UnassignedPhotoReason.UPDATE_ROW_ONLY)
    }

    @Test
    fun `resolve should not assign a photo to a product that has image cells`() {
        val products = listOf(product(1, skus = listOf("CV5000"), imageCells = listOf("other.jpg")))

        val resolution = resolve(products, setOf("cv5000.jpg", "other.jpg"))

        assertThat(resolution).isEqualTo(unassigned("cv5000.jpg", UnassignedPhotoReason.CANDIDATE_HAS_IMAGE_CELLS, 1))
    }

    @ParameterizedTest
    @ValueSource(strings = ["N/A", "-", "none"])
    fun `resolve should assign a photo to a product whose only image cell is a placeholder`(cell: String) {
        val products = listOf(product(1, skus = listOf("CV5000"), imageCells = listOf(cell)))

        val resolution = resolve(products, setOf("cv5000.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "cv5000.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(1)))
    }

    @Test
    fun `resolve should not assign a photo through a LOG_ONLY matcher`() {
        val behaviours = ATTACH_ALL + (BulkImageMatcher.SKU to ATTACH.copy(delivery = Delivery.LOG_ONLY))

        val resolution = resolve(listOf(product(1, skus = listOf("CV5000"))), setOf("cv5000.jpg"), behaviours)

        assertThat(resolution).isEqualTo(unassigned("cv5000.jpg", UnassignedPhotoReason.LOG_ONLY_MATCHER, 1))
    }

    @Test
    fun `resolve should not assign a photo through a matcher missing from the behaviours`() {
        val behaviours = ATTACH_ALL - BulkImageMatcher.SKU

        val resolution = resolve(listOf(product(1, skus = listOf("CV5000"))), setOf("cv5000.jpg"), behaviours)

        assertThat(resolution).isEqualTo(unassigned("cv5000.jpg", UnassignedPhotoReason.LOG_ONLY_MATCHER, 1))
    }

    @Test
    fun `resolve should not assign a photo whose first matching rule only logs even if a later rule attaches`() {
        val behaviours = ATTACH_ALL + (BulkImageMatcher.SKU to ATTACH.copy(delivery = Delivery.LOG_ONLY))
        val products = listOf(product(1, name = "AD2477", skus = listOf("AD2477", "AD2477-RED")))

        val resolution = resolve(products, setOf("ad2477.jpg"), behaviours)

        assertThat(resolution).isEqualTo(unassigned("ad2477.jpg", UnassignedPhotoReason.LOG_ONLY_MATCHER, 1))
    }

    @Test
    fun `resolve should not pass a photo a LOG_ONLY matcher wins to a weaker offer`() {
        val behaviours = ATTACH_ALL + (BulkImageMatcher.SKU to ATTACH.copy(delivery = Delivery.LOG_ONLY))
        val products = listOf(product(1, skus = listOf("Blue-Mug")), product(2, name = "Blue Mug"))

        val resolution = resolve(products, setOf("blue_mug.jpg"), behaviours)

        assertThat(resolution).isEqualTo(unassigned("blue_mug.jpg", UnassignedPhotoReason.LOG_ONLY_MATCHER, 1))
    }

    @ParameterizedTest
    @ValueSource(strings = ["123", "1-2-3"])
    fun `resolve should not match a digits-only stem of fewer than four digits exactly`(sku: String) {
        val resolution = resolve(listOf(product(1, skus = listOf(sku))), setOf("$sku.jpg"))

        assertThat(resolution).isEqualTo(unassigned("$sku.jpg", UnassignedPhotoReason.DIGITS_ONLY, 1))
    }

    @Test
    fun `resolve should match a digits-only stem of four digits exactly and label it digits-only`() {
        val products = listOf(product(1, name = "2024"), product(2, skus = listOf("12345")))

        val resolution = resolve(products, setOf("12345.jpg", "2024.png"))

        assertThat(resolution.assignments).isEqualTo(
            mapOf(
                1 to listOf(
                    PhotoAssignment("2024.png", BulkImageMatcher.NORMALISED_PRODUCT_NAME, LIKELY, false, digitsOnly = true),
                ),
                2 to listOf(
                    PhotoAssignment("12345.jpg", BulkImageMatcher.SKU, EXACT, false, digitsOnly = true, optionRowNumbers = listOf(2)),
                ),
            ),
        )
    }

    @Test
    fun `resolve should match a four-digit SKU by its exact name`() {
        val resolution = resolve(listOf(product(1, skus = listOf("1234"))), setOf("1234.jpg"))

        assertThat(resolution.assignments).isEqualTo(
            mapOf(
                1 to listOf(
                    PhotoAssignment("1234.jpg", BulkImageMatcher.SKU, EXACT, false, digitsOnly = true, optionRowNumbers = listOf(1)),
                ),
            ),
        )
    }

    @Test
    fun `resolve should match a digits-only stem through a five-digit identifier suffix in photo order`() {
        val resolution = resolve(
            listOf(product(1, skus = listOf("12345"))),
            setOf("12345_10.jpg", "12345_2.jpg", "12345.jpg"),
        )

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(
                        PhotoAssignment("12345.jpg", BulkImageMatcher.SKU, EXACT, false, digitsOnly = true, optionRowNumbers = listOf(1)),
                        PhotoAssignment("12345_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, false, digitsOnly = true),
                        PhotoAssignment("12345_10.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, false, true),
                    ),
                ),
                listOf(),
            ),
        )
    }

    @Test
    fun `resolve should place a digits-only suffix match by the digits-only identifier it starts with`() {
        val products = listOf(product(1, skus = listOf("12345-1", "12345-2")))

        val resolution = resolve(products, setOf("12345-2-1.jpg", "12345-3.jpg"))

        assertThat(resolution.assignments.getValue(1).map { it.key }).containsExactly("12345-3.jpg", "12345-2-1.jpg")
        assertThat(resolution.assignments.getValue(1)).allMatch { it.digitsOnly }
    }

    @ParameterizedTest
    @CsvSource(
        "1234, 1234_2.jpg, IDENTIFIER_TOO_SHORT",
        "123, 123_1.jpg, DIGITS_ONLY",
    )
    fun `resolve should not match a digits-only stem by suffix below five digits`(
        sku: String,
        key: String,
        reason: UnassignedPhotoReason,
    ) {
        val resolution = resolve(listOf(product(1, skus = listOf(sku))), setOf(key))

        assertThat(resolution).isEqualTo(unassigned(key, reason, 1))
    }

    @Test
    fun `resolve should not assign a digits-only stem two products share`() {
        val products = listOf(product(1, skus = listOf("5555")), product(2, skus = listOf("5555")))

        val resolution = resolve(products, setOf("5555.jpg"))

        assertThat(resolution).isEqualTo(unassigned("5555.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should assign a photo named by an option SKU and a numeric suffix`() {
        val resolution = resolve(listOf(product(1, skus = listOf("CV5000"))), setOf("CV5000-2.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "CV5000-2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should assign a photo named by an option SKU and a word suffix`() {
        val products = listOf(product(1, skus = listOf("X-DARK-RED", "X-DARK-BLUE")))

        val resolution = resolve(products, setOf("X-DARK-RED-front.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "X-DARK-RED-front.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should assign a photo named by a style identifier and a suffix`() {
        val products = listOf(product(1, skus = listOf("AD2477-BLACK", "AD2477-RED")))

        val resolution = resolve(products, setOf("ad2477_(3).jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ad2477_(3).jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should match an option SKU followed by a suffix of any length and order it by the existing rules`() {
        val listing = setOf(
            "ab123_front_left.jpg",
            "ab123_a_b_c_d.jpg",
            "ab123-front.jpg",
            "ab123 (2).jpg",
            "ab123_01.jpg",
            "ab123_b.jpg",
            "ab123.jpg",
        )

        val resolution = resolve(listOf(product(1, skus = listOf("ab123"))), listing)

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(
                        PhotoAssignment("ab123.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = false, optionRowNumbers = listOf(1)),
                        PhotoAssignment("ab123_01.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ab123 (2).jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ab123-front.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ab123_a_b_c_d.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ab123_b.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ab123_front_left.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, false),
                    ),
                ),
                listOf(),
            ),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["cd456_01.jpg", "cd456_b.jpg", "cd456-front.jpg", "cd456_front_left_top_view.jpg"])
    fun `resolve should match a style identifier followed by a suffix of any shape`(key: String) {
        val products = listOf(product(1, skus = listOf("CD456-RED", "CD456-BLUE")))

        val resolution = resolve(products, setOf(key))

        assertThat(resolution).isEqualTo(assigned(1, key, BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should reach an option SKU through a suffix of four tokens and place it in its option`() {
        val products = listOf(product(1, skus = listOf("AB1234-BLUE", "AB1234-RED")))
        val listing = setOf("AB1234-RED-front-view-left-2.jpg", "AB1234-RED.jpg", "AB1234-BLUE-2.jpg", "AB1234-3.jpg")

        val resolution = resolve(products, listing)

        assertThat(resolution.assignments.getValue(1)).containsExactly(
            PhotoAssignment("AB1234-3.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
            PhotoAssignment("AB1234-BLUE-2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
            PhotoAssignment("AB1234-RED.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = false, optionRowNumbers = listOf(2)),
            PhotoAssignment("AB1234-RED-front-view-left-2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
        )
        assertThat(resolution.unassigned).isEmpty()
    }

    @Test
    fun `resolve should give a long-suffix photo to the longer SKU it starts with over a shorter one`() {
        val products = listOf(product(1, skus = listOf("ab123")), product(2, skus = listOf("ab123-red")))

        val resolution = resolve(products, setOf("ab123-red-front.jpg", "ab123-red-front-left-top.jpg"))

        assertThat(resolution.assignments.mapValues { (_, photos) -> photos.map { it.key } })
            .isEqualTo(mapOf(2 to listOf("ab123-red-front-left-top.jpg", "ab123-red-front.jpg")))
        assertThat(resolution.unassigned).isEmpty()
    }

    @Test
    fun `resolve should not attach a suffix match two products share`() {
        val products = listOf(product(1, skus = listOf("ab123")), product(2, skus = listOf("ab123")))

        val resolution = resolve(products, setOf("ab123_front.jpg"))

        assertThat(resolution).isEqualTo(unassigned("ab123_front.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should match a suffix up to a stem of sixteen tokens and nothing beyond`() {
        val sixteen = "ab123-" + (1..15).joinToString("-") { "s$it" }
        val seventeen = "$sixteen-s16"

        val resolution = resolve(listOf(product(1, skus = listOf("ab123"))), setOf("$sixteen.jpg", "$seventeen.jpg"))

        assertThat(resolution.assignments).isEqualTo(
            mapOf(1 to listOf(PhotoAssignment("$sixteen.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, false))),
        )
        assertThat(resolution.unassigned)
            .containsExactly(UnassignedPhoto("$seventeen.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0))
    }

    @Test
    fun `resolve should not match a suffix in a file name longer than the bound`() {
        val atBound = "ab123_" + "a".repeat(256 - "ab123_.jpg".length) + ".jpg"
        val overBound = "ab123_" + "a".repeat(257 - "ab123_.jpg".length) + ".jpg"

        val resolution = resolve(listOf(product(1, skus = listOf("ab123"))), setOf(atBound, overBound))

        assertThat(resolution.assignments)
            .isEqualTo(mapOf(1 to listOf(PhotoAssignment(atBound, BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, false))))
        assertThat(resolution.unassigned)
            .containsExactly(UnassignedPhoto(overBound, UnassignedPhotoReason.NO_CANDIDATE, 0))
    }

    @Test
    fun `resolve should match and order a digits-only stem with several numeric suffix parts`() {
        val listing = setOf("12345-1-2-3-4.jpg", "12345-2.jpg", "12345.jpg")

        val resolution = resolve(listOf(product(1, skus = listOf("12345"))), listing)

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(
                        PhotoAssignment("12345.jpg", BulkImageMatcher.SKU, EXACT, false, digitsOnly = true, optionRowNumbers = listOf(1)),
                        PhotoAssignment("12345-2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, false, digitsOnly = true),
                        PhotoAssignment("12345-1-2-3-4.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, false, true),
                    ),
                ),
                listOf(),
            ),
        )
    }

    @ParameterizedTest
    @CsvSource(
        "1234, 1234-1-2-3-4.jpg, IDENTIFIER_TOO_SHORT",
        "123, 123-1-2-3-4.jpg, DIGITS_ONLY",
    )
    fun `resolve should not match a digits-only stem with several suffix parts below five digits`(
        sku: String,
        key: String,
        reason: UnassignedPhotoReason,
    ) {
        val resolution = resolve(listOf(product(1, skus = listOf(sku))), setOf(key))

        assertThat(resolution).isEqualTo(unassigned(key, reason, 1))
    }

    @ParameterizedTest
    @ValueSource(strings = ["AB", "st"])
    fun `resolve should not let a short identifier claim a photo by suffix`(sku: String) {
        val resolution = resolve(listOf(product(1, skus = listOf(sku))), setOf("$sku-9.jpg"))

        assertThat(resolution).isEqualTo(unassigned("$sku-9.jpg", UnassignedPhotoReason.IDENTIFIER_TOO_SHORT, 1))
    }

    @ParameterizedTest
    @CsvSource(
        "123456.jpg, DIGITS_ONLY, 1",
        "20261118_001.jpg, NO_CANDIDATE, 0",
        "12345-6.jpg, , ",
        "12345_front.jpg, , ",
    )
    fun `resolve should match an identifier suffix only after a whole-token identifier`(
        key: String,
        reason: UnassignedPhotoReason?,
        candidateCount: Int?,
    ) {
        val resolution = resolve(listOf(product(1, skus = listOf("12345"))), setOf(key))

        val expected = if (reason == null) {
            val digitsOnly = PhotoNameNormalizer.isDigitsOnly(PhotoNameNormalizer.normalize(key)!!)
            assigned(1, key, BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, digitsOnly = digitsOnly)
        } else {
            unassigned(key, reason, candidateCount!!)
        }
        assertThat(resolution).isEqualTo(expected)
    }

    @ParameterizedTest
    @CsvSource(
        "ABCD, abcd-2.jpg, IDENTIFIER_TOO_SHORT",
        "ABCDE, abcde-2.jpg, ",
        "AB-12, AB-12-3.jpg, IDENTIFIER_TOO_SHORT",
    )
    fun `resolve should let an identifier claim by suffix only from five letters and digits`(
        sku: String,
        key: String,
        reason: UnassignedPhotoReason?,
    ) {
        val resolution = resolve(listOf(product(1, skus = listOf(sku))), setOf(key))

        val expected = if (reason == null) {
            assigned(1, key, BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY)
        } else {
            unassigned(key, reason, candidateCount = 1)
        }
        assertThat(resolution).isEqualTo(expected)
    }

    @Test
    fun `resolve should not read an identifier that is a character prefix of another as a suffix match`() {
        val products = listOf(product(1, skus = listOf("ABC12")), product(2, skus = listOf("ABC123")))

        val resolution = resolve(products, setOf("ABC123_1.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "ABC123_1.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should give a photo to a longer identifier over a short one it starts with`() {
        val products = listOf(product(1, skus = listOf("ST")), product(2, skus = listOf("ST-BLUE")))

        val resolution = resolve(products, setOf("st-blue-2.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "st-blue-2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should still attach an exact match on a short identifier`() {
        val resolution = resolve(listOf(product(1, skus = listOf("AB"))), setOf("ab.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ab.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(1)))
    }

    @Test
    fun `resolve should send a stem equal to an identifier to the SKU rule, not the suffix rule`() {
        val products = listOf(product(1, skus = listOf("CV5000", "CV5000-2")))

        val resolution = resolve(products, setOf("cv5000-2.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "cv5000-2.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(2)))
    }

    @Test
    fun `resolve should give a suffix photo to the longest identifier, not to a shorter prefix's product`() {
        val products = listOf(product(1, skus = listOf("CV5000")), product(2, skus = listOf("CV5000-RED")))

        val resolution = resolve(products, setOf("cv5000-red-2.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "cv5000-red-2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should not attach a photo whose prefix is one product's style and another's SKU`() {
        val products = listOf(
            product(1, skus = listOf("X-DARK-RED", "X-DARK-BLUE")),
            product(2, skus = listOf("X-DARK")),
        )

        val resolution = resolve(products, setOf("X-DARK-3.jpg"))

        assertThat(resolution).isEqualTo(unassigned("X-DARK-3.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should compare likely offers of different rules by the length of their identifiers`() {
        val products = listOf(product(1, skus = listOf("CV5000")), product(2, name = "CV5000 front"))

        val resolution = resolve(products, setOf("cv5000_front.jpg"))

        assertThat(resolution)
            .isEqualTo(assigned(2, "cv5000_front.jpg", BulkImageMatcher.NORMALISED_PRODUCT_NAME, LIKELY))
    }

    @Test
    fun `resolve should let a LOG_ONLY suffix matcher's winning offer keep a photo from a weaker offer`() {
        val behaviours = ATTACH_ALL + (BulkImageMatcher.IDENTIFIER_SUFFIX to ATTACH.copy(delivery = Delivery.LOG_ONLY))
        val products = listOf(product(1, skus = listOf("CV5000-RED")), product(2, skus = listOf("CV5000")))

        val alone = resolve(listOf(products.first()), setOf("cv5000-red-2.jpg"), behaviours)
        val competing = resolve(products, setOf("cv5000-red-2.jpg"), behaviours)

        assertThat(alone).isEqualTo(unassigned("cv5000-red-2.jpg", UnassignedPhotoReason.LOG_ONLY_MATCHER, 1))
        assertThat(competing).isEqualTo(alone)
    }

    @Test
    fun `resolve should order a product's photos style first, then name, then options in option order`() {
        val products = listOf(product(1, name = "Kraft Bag", skus = listOf("AD2477-BLACK", "AD2477-RED")))
        val listing = setOf(
            "ad2477-red-back.jpg",
            "ad2477-black-10.jpg",
            "ad2477-red.jpg",
            "kraft_bag.jpg",
            "ad2477-black-9.jpg",
            "ad2477-black.jpg",
            "ad2477-2.jpg",
            "ad2477.jpg",
        )

        val resolution = resolve(products, listing)

        assertThat(resolution.assignments.getValue(1).map { it.key }).containsExactly(
            "ad2477.jpg",
            "ad2477-2.jpg",
            "kraft_bag.jpg",
            "ad2477-black.jpg",
            "ad2477-black-9.jpg",
            "ad2477-black-10.jpg",
            "ad2477-red.jpg",
            "ad2477-red-back.jpg",
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "ab123front.jpg",
            "AB123Front2.jpg",
            "ab123front_2.jpg",
            "ab123front-left.jpg",
            "ab123front-left-top-view.jpg",
        ],
    )
    fun `resolve should assign a photo named by a style identifier with text run on`(key: String) {
        val resolution = resolve(listOf(product(1, skus = listOf("ab123-red", "ab123-blue"))), setOf(key))

        assertThat(resolution).isEqualTo(assigned(1, key, BulkImageMatcher.STYLE_CODE, LIKELY))
    }

    @Test
    fun `resolve should leave a style identifier followed by a separator to the suffix rule`() {
        val resolution = resolve(listOf(product(1, skus = listOf("ab123-red", "ab123-blue"))), setOf("ab123_front.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ab123_front.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should assign a photo with text run on a multi-token style identifier whose first part is shared`() {
        val products = listOf(
            product(1, skus = listOf("x-dark-red", "x-dark-blue")),
            product(2, skus = listOf("x-light")),
        )

        val resolution = resolve(products, setOf("x-darkfront.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "x-darkfront.jpg", BulkImageMatcher.STYLE_CODE, LIKELY))
    }

    @Test
    fun `resolve should label a run-on style photo by the name rule when it offers the same product`() {
        val products = listOf(product(1, name = "AB123Front", skus = listOf("ab123-red", "ab123-blue")))

        val resolution = resolve(products, setOf("ab123front.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "ab123front.jpg", BulkImageMatcher.NORMALISED_PRODUCT_NAME, LIKELY))
    }

    @ParameterizedTest
    @CsvSource(
        "abc-red|abc-blue, ABCFront Blue, abcfront-blue.jpg",
        "123-1|123-2, 1234567, 1234567.jpg",
    )
    fun `resolve should keep a name match whose run-on style could not claim the photo`(
        skus: String,
        name: String,
        key: String,
    ) {
        val resolution = resolve(listOf(product(1, name = name, skus = skus.split("|"))), setOf(key))

        val digitsOnly = PhotoNameNormalizer.isDigitsOnly(PhotoNameNormalizer.normalize(key)!!)
        assertThat(resolution)
            .isEqualTo(assigned(1, key, BulkImageMatcher.NORMALISED_PRODUCT_NAME, LIKELY, digitsOnly = digitsOnly))
    }

    @Test
    fun `resolve should order run-on style photos with the exact style and suffix photos by the existing rules`() {
        val products = listOf(product(1, skus = listOf("ab123-red", "ab123-blue")))
        val listing = setOf(
            "ab123-red.jpg",
            "ab123front.jpg",
            "ab1233.jpg",
            "ab123back.jpg",
            "ab123_2.jpg",
            "ab123.jpg",
        )

        val resolution = resolve(products, listing)

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(
                        PhotoAssignment("ab123.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
                        PhotoAssignment("ab123_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ab1233.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
                        PhotoAssignment("ab123back.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
                        PhotoAssignment("ab123front.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
                        PhotoAssignment("ab123-red.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = false, optionRowNumbers = listOf(1)),
                    ),
                ),
                listOf(),
            ),
        )
    }

    @Test
    fun `resolve should order run-on photos of a multi-token style with its exact and suffix photos`() {
        val products = listOf(
            product(1, skus = listOf("x-dark-red", "x-dark-blue")),
            product(2, skus = listOf("x-light")),
        )
        val listing = setOf("x-darkfront.jpg", "x-dark-2.jpg", "x-dark1.jpg", "x-dark.jpg")

        val resolution = resolve(products, listing)

        assertThat(resolution.assignments.getValue(1)).containsExactly(
            PhotoAssignment("x-dark.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
            PhotoAssignment("x-dark1.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
            PhotoAssignment("x-dark-2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
            PhotoAssignment("x-darkfront.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
        )
        assertThat(resolution.unassigned).isEmpty()
    }

    @ParameterizedTest
    @CsvSource(
        "ab-1|ab-2, abcd.jpg, NO_CANDIDATE, 0",
        "ab123-red|ab123-blue, ab12front.jpg, NO_CANDIDATE, 0",
        "abc-red|abc-blue, abcfront.jpg, IDENTIFIER_TOO_SHORT, 1",
        "123-1|123-2, 1234567.jpg, DIGITS_ONLY, 1",
        "12345-1|12345-2, 123456.jpg, DIGITS_ONLY, 1",
        "ab12, ab12front.jpg, IDENTIFIER_TOO_SHORT, 1",
        "ab, abfront.jpg, NO_CANDIDATE, 0",
    )
    fun `resolve should not attach a run-on photo outside the rule's bounds`(
        skus: String,
        key: String,
        reason: UnassignedPhotoReason,
        candidateCount: Int,
    ) {
        val resolution = resolve(listOf(product(1, skus = skus.split("|"))), setOf(key))

        assertThat(resolution).isEqualTo(unassigned(key, reason, candidateCount))
    }

    @Test
    fun `resolve should not attach a run-on photo whose style two products share`() {
        val products = listOf(
            product(1, skus = listOf("ab123-red", "ab123-blue")),
            product(2, skus = listOf("ab123-green", "ab123-black")),
        )

        val resolution = resolve(products, setOf("ab123front.jpg"))

        assertThat(resolution).isEqualTo(unassigned("ab123front.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should give a run-on photo to the longest style it runs on from`() {
        val products = listOf(
            product(1, skus = listOf("ab123-red", "ab123-blue")),
            product(2, skus = listOf("ab1234-red", "ab1234-blue")),
        )

        val resolution = resolve(products, setOf("ab1234x.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "ab1234x.jpg", BulkImageMatcher.STYLE_CODE, LIKELY))
    }

    @ParameterizedTest
    @CsvSource("ab123front.jpg, SKU, EXACT, 2", "ab123front_2.jpg, IDENTIFIER_SUFFIX, LIKELY, ")
    fun `resolve should give a run-on photo to a longer identifier another rule offers`(
        key: String,
        matcher: BulkImageMatcher,
        tier: PhotoMatchTier,
        optionRowNumber: Int?,
    ) {
        val products = listOf(
            product(1, skus = listOf("ab123-red", "ab123-blue")),
            product(2, skus = listOf("ab123front")),
        )

        val resolution = resolve(products, setOf(key))

        assertThat(resolution).isEqualTo(assigned(2, key, matcher, tier, optionRowNumbers = listOfNotNull(optionRowNumber)))
    }

    @Test
    fun `resolve should not attach a run-on photo to a product that has image cells`() {
        val products = listOf(product(1, skus = listOf("ab123-red", "ab123-blue"), imageCells = listOf("other.jpg")))

        val resolution = resolve(products, setOf("ab123front.jpg", "other.jpg"))

        assertThat(resolution)
            .isEqualTo(unassigned("ab123front.jpg", UnassignedPhotoReason.CANDIDATE_HAS_IMAGE_CELLS, 1))
    }

    @Test
    fun `resolve should not attach a run-on photo when the style matcher only logs`() {
        val behaviours = ATTACH_ALL + (BulkImageMatcher.STYLE_CODE to ATTACH.copy(delivery = Delivery.LOG_ONLY))
        val products = listOf(product(1, skus = listOf("ab123-red", "ab123-blue")))

        val resolution = resolve(products, setOf("ab123front.jpg"), behaviours)

        assertThat(resolution).isEqualTo(unassigned("ab123front.jpg", UnassignedPhotoReason.LOG_ONLY_MATCHER, 1))
    }

    @Test
    fun `resolve should attach ten photos to a product and leave the rest over the cap`() {
        val listing = (1..LARGE_LISTING_SIZE).mapToSet { "cv5000-$it.jpg" }

        val resolution = resolve(listOf(product(1, skus = listOf("CV5000"))), listing)

        assertThat(resolution.assignments.getValue(1).map { it.key }).isEqualTo((1..10).map { "cv5000-$it.jpg" })
        assertThat(resolution.unassigned).hasSize(LARGE_LISTING_SIZE - 10)
        assertThat(resolution.unassigned.map { it.reason }).containsOnly(UnassignedPhotoReason.OVER_CAP)
    }

    @Test
    fun `resolve should read the uploaded names once for the whole sheet`() {
        val products = (1..20).map { product(it, skus = listOf("CV50$it"), imageCells = listOf("N/A")) }
        val listing = (1..20).flatMapTo(mutableSetOf()) { listOf("cv50$it.jpg", "cv50$it-2.jpg", "other$it.jpg") }
        var reads = 0

        val resolution = PhotoResolver.resolve(PhotoSheetView(products), listing, ATTACH_ALL, matchByProductName = true) {
            reads++
            UploadedImageFileNames(it)
        }

        assertThat(resolution.assignments).hasSize(20)
        assertThat(reads).isEqualTo(1)
    }

    @ParameterizedTest
    @ValueSource(ints = [257, 300])
    fun `resolve should not match a file name longer than the bound`(length: Int) {
        val sku = "a".repeat(length - ".jpg".length)

        val resolution = resolve(listOf(product(1, skus = listOf(sku))), setOf("$sku.jpg"))

        assertThat(resolution).isEqualTo(unassigned("$sku.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0))
    }

    @Test
    fun `resolve should match a file name at the length bound`() {
        val sku = "a".repeat(256 - ".jpg".length)

        val resolution = resolve(listOf(product(1, skus = listOf(sku))), setOf("$sku.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "$sku.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(1)))
    }

    @Test
    fun `resolve should not match a stem of more than sixteen tokens`() {
        val sixteen = (1..16).joinToString("-") { "t$it" }
        val seventeen = "$sixteen-t17"
        val products = listOf(product(1, skus = listOf(sixteen)), product(2, skus = listOf(seventeen)))

        val resolution = resolve(products, setOf("$sixteen.jpg", "$seventeen.jpg"))

        assertThat(resolution.assignments).isEqualTo(
            mapOf(1 to listOf(PhotoAssignment("$sixteen.jpg", BulkImageMatcher.SKU, EXACT, false, optionRowNumbers = listOf(1)))),
        )
        assertThat(resolution.unassigned)
            .containsExactly(UnassignedPhoto("$seventeen.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0))
    }

    @Test
    fun `resolve should assign a photo by the legacy product name before the other rules`() {
        val products = listOf(product(1, name = "Blue Mug", skus = listOf("Blue-Mug")))

        val resolution = resolve(products, setOf("blue_mug.jpg"), matchByProductName = true)

        assertThat(resolution).isEqualTo(assigned(1, "blue_mug.jpg", matcher = null, tier = EXACT))
    }

    @Test
    fun `resolve should match the legacy product name ignoring case and only with spaces as underscores`() {
        val products = listOf(product(1, name = "Blue Mug"), product(2, name = "Red Mug"))

        val resolution = resolve(products, setOf("BLUE_MUG.png", "red-mug.png"), matchByProductName = true)

        assertThat(resolution.assignments).isEqualTo(
            mapOf(
                1 to listOf(PhotoAssignment("BLUE_MUG.png", matcher = null, tier = EXACT, stayDraft = false)),
                2 to listOf(PhotoAssignment("red-mug.png", BulkImageMatcher.NORMALISED_PRODUCT_NAME, LIKELY, false)),
            ),
        )
    }

    @Test
    fun `resolve should give a product one legacy photo and leave its other candidates to it as taken`() {
        val products = listOf(product(1, name = "Mug", skus = listOf("CV5000")))
        val listing = setOf("mug.zzz", "mug.final", "mug.jpg", "cv5000.jpg", "cv5000-2.jpg")

        val resolution = resolve(products, listing, matchByProductName = true)

        assertThat(resolution.assignments).isEqualTo(
            mapOf(1 to listOf(PhotoAssignment("mug.final", matcher = null, tier = EXACT, stayDraft = false))),
        )
        assertThat(resolution.unassigned).containsExactly(
            UnassignedPhoto("cv5000-2.jpg", UnassignedPhotoReason.LEGACY_NAME_TAKEN, 1),
            UnassignedPhoto("cv5000.jpg", UnassignedPhotoReason.LEGACY_NAME_TAKEN, 1),
            UnassignedPhoto("mug.jpg", UnassignedPhotoReason.LEGACY_NAME_TAKEN, 1),
            UnassignedPhoto("mug.zzz", UnassignedPhotoReason.LEGACY_NAME_TAKEN, 1),
        )
    }

    @Test
    fun `resolve should not report a legacy name as taken when the product's legacy photo was ambiguous`() {
        val products = listOf(product(1, name = "mug"), product(2, skus = listOf("MUG")))

        val resolution = resolve(products, setOf("mug.jpg", "mug.zzz"), matchByProductName = true)

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                assignments = mapOf(),
                unassigned = listOf(
                    UnassignedPhoto("mug.jpg", UnassignedPhotoReason.AMBIGUOUS, 2),
                    UnassignedPhoto("mug.zzz", UnassignedPhotoReason.NO_CANDIDATE, 0),
                ),
            ),
        )
    }

    @Test
    fun `resolve should let a legacy product's stronger offer keep a photo from a weaker one`() {
        val products = listOf(product(1, name = "Mug", skus = listOf("CV5000-2")), product(2, skus = listOf("CV5000")))

        val resolution = resolve(products, setOf("mug.jpg", "cv5000-2-front.jpg"), matchByProductName = true)

        assertThat(resolution.unassigned)
            .containsExactly(UnassignedPhoto("cv5000-2-front.jpg", UnassignedPhotoReason.LEGACY_NAME_TAKEN, 1))
    }

    @Test
    fun `resolve should apply the legacy product name to update rows`() {
        val products = listOf(product(1, isUpdate = true, name = "Mug"))

        val resolution = resolve(products, setOf("mug.jpg"), matchByProductName = true)

        assertThat(resolution).isEqualTo(assigned(1, "mug.jpg", matcher = null, tier = EXACT))
    }

    @Test
    fun `resolve should not apply the legacy product name to a product with image cells`() {
        val products = listOf(product(1, name = "Mug", imageCells = listOf("other.jpg")))

        val resolution = resolve(products, setOf("mug.jpg", "other.jpg"), matchByProductName = true)

        assertThat(resolution).isEqualTo(unassigned("mug.jpg", UnassignedPhotoReason.CANDIDATE_HAS_IMAGE_CELLS, 1))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  "])
    fun `resolve should not apply the legacy product name to a blank name`(name: String) {
        val products = listOf(product(1, name = name))

        val resolution = resolve(products, setOf("$name.jpg"), matchByProductName = true)

        assertThat(resolution.assignments).isEmpty()
    }

    @Test
    fun `resolve should not assign a legacy photo another product also claims`() {
        val products = listOf(product(1, name = "Mug"), product(2, skus = listOf("MUG")))

        val resolution = resolve(products, setOf("mug.jpg"), matchByProductName = true)

        assertThat(resolution).isEqualTo(unassigned("mug.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should apply the legacy product name to a digits-only name`() {
        val products = listOf(product(1, name = "123"))

        val resolution = resolve(products, setOf("123.jpg"), matchByProductName = true)

        assertThat(resolution).isEqualTo(
            PhotoResolution(mapOf(1 to listOf(PhotoAssignment("123.jpg", null, EXACT, false, digitsOnly = true))), listOf()),
        )
    }

    @ParameterizedTest
    @CsvSource(
        "AB1234-RED, , , AB1234-RED.jpg, SKU, EXACT, 1",
        "AB1234-RED, AB1234, , AB1234.jpg, STYLE_CODE, EXACT, ",
        "X-DARK-RED|X-DARK-BLUE, , , X-DARK.jpg, STYLE_CODE, LIKELY, ",
        "AD2477-VR-BLACK, , , AD2477.jpg, STYLE_CODE, LIKELY, ",
        "CV5000, , , CV5000-2.jpg, IDENTIFIER_SUFFIX, LIKELY, ",
        "AB123-RED, AB123, , ab123front.jpg, STYLE_CODE, LIKELY, ",
        "TB-1, , Tote Bag, tote-bag.jpg, NORMALISED_PRODUCT_NAME, LIKELY, ",
    )
    fun `resolve should record a photo as exact only when an identifier the brand wrote names it`(
        skus: String,
        style: String?,
        name: String?,
        key: String,
        matcher: BulkImageMatcher,
        tier: PhotoMatchTier,
        optionRowNumber: Int?,
    ) {
        val products = listOf(product(1, name = name, skus = skus.split("|"), style = style))

        val resolution = resolve(products, setOf(key))

        assertThat(resolution).isEqualTo(assigned(1, key, matcher, tier, optionRowNumbers = listOfNotNull(optionRowNumber)))
    }

    @Test
    fun `resolve should record a photo the SKU and the suffix rule both offer as exact, under the SKU label`() {
        val products = listOf(product(1, skus = listOf("AB1234-RED"), style = "AB1234"))

        val resolution = resolve(products, setOf("AB1234-RED.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "AB1234-RED.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(1)))
    }

    @Test
    fun `resolve should give a photo several identifiers of two products start with to the longest`() {
        val products = listOf(product(1, skus = listOf("AA9999")), product(2, skus = listOf("AA9999-7")))

        val resolution = resolve(products, setOf("AA9999-7-front.jpg"))

        assertThat(resolution)
            .isEqualTo(assigned(2, "AA9999-7-front.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should give a legacy name photo to its product over a likely offer to a product with image cells`() {
        val products = listOf(
            product(1, skus = listOf("TOTE"), imageCells = listOf("other.jpg")),
            product(2, name = "Tote Bag"),
        )

        val resolution = resolve(products, setOf("tote_bag.jpg", "other.jpg"), matchByProductName = true)

        assertThat(resolution).isEqualTo(assigned(2, "tote_bag.jpg", matcher = null, tier = EXACT))
    }

    @Test
    fun `resolve should leave a folder photo whose leaf is one product's name and another's SKU to nobody`() {
        val products = listOf(product(1, name = "Front"), product(2, skus = listOf("FRONT")))

        val resolution = resolve(products, setOf("ab1234____front.jpg"), matchByProductName = true)

        assertThat(resolution).isEqualTo(unassigned("ab1234____front.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @Test
    fun `resolve should record a legacy product-name photo as exact`() {
        val products = listOf(product(1, name = "Tote Bag"))

        val resolution = resolve(products, setOf("tote_bag.jpg"), matchByProductName = true)

        assertThat(resolution).isEqualTo(assigned(1, "tote_bag.jpg", matcher = null, tier = EXACT))
    }

    @Test
    fun `resolve should record a photo labelled by a later rule as exact when the legacy match won it`() {
        val products = listOf(product(1, name = "Mug"), product(2, skus = listOf("mug.final")))

        val resolution = resolve(products, setOf("mug.jpg", "mug.final"), matchByProductName = true)

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(PhotoAssignment("mug.jpg", BulkImageMatcher.NORMALISED_PRODUCT_NAME, EXACT, false)),
                    2 to listOf(PhotoAssignment("mug.final", BulkImageMatcher.SKU, EXACT, false, optionRowNumbers = listOf(2))),
                ),
                listOf(),
            ),
        )
    }

    @Test
    fun `resolve should not apply the legacy product name when it is switched off`() {
        val products = listOf(product(1, isUpdate = true, name = "Mug"))

        val resolution = resolve(products, setOf("mug.jpg"), matchByProductName = false)

        assertThat(resolution).isEqualTo(unassigned("mug.jpg", UnassignedPhotoReason.UPDATE_ROW_ONLY, 1))
    }

    @Test
    fun `resolve should report a photo no rule matches as having no candidate`() {
        val resolution = resolve(listOf(product(1, skus = listOf("CV5000"))), setOf(".jpg", "lifestyle.jpg"))

        assertThat(resolution.unassigned).containsExactly(
            UnassignedPhoto(".jpg", UnassignedPhotoReason.NO_CANDIDATE, 0),
            UnassignedPhoto("lifestyle.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0),
        )
    }

    @Test
    fun `resolve should decide each photo the same whatever other photos are uploaded`() {
        val products = listOf(
            product(1, skus = listOf("CV5000", "CV5000-RED")),
            product(2, name = "Blue Mug", skus = listOf("Blue-Mug")),
            product(3, name = "Kraft Bag", skus = listOf("KB-1", "KB-2")),
            product(4, isUpdate = true, skus = listOf("UP-77")),
            product(5, skus = listOf("IMG-9"), imageCells = listOf("img_9.jpg")),
        )
        val listing = setOf("cv5000.jpg", "cv5000-red.png", "blue_mug.jpg", "kb.jpg", "kraft_bag.jpg", "up-77.jpg")
        val together = resolve(products, listing)

        for (key in listing) {
            assertThat(decisionOf(resolve(products, setOf(key)), key)).isEqualTo(decisionOf(together, key))
        }
    }

    @Test
    fun `a resolution that assigns one photo to two products should fail`() {
        val assignment = PhotoAssignment("cv5000.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = false)

        assertThatThrownBy { PhotoResolution(mapOf(1 to listOf(assignment), 2 to listOf(assignment)), listOf()) }
            .isIllegalArgumentException("A photo is assigned to more than one product")
    }

    @Test
    fun `resolve should match folded photos by their leaf, bounding the leaf's length, each on its own key`() {
        val longKey = "${"folder_".repeat(40)}____cv5000.jpg"
        val listing = setOf("a____cv5000-2.jpg", "b____cv5000-2.jpg", longKey)
        val products = listOf(product(1, skus = listOf("CV5000")), product(2, skus = listOf("AB1234")))

        val resolution = resolve(products, listing)

        assertThat(longKey.length).isGreaterThan(256)
        assertThat(resolution.unassigned).isEmpty()
        val suffix = BulkImageMatcher.IDENTIFIER_SUFFIX
        assertThat(resolution.assignments.mapValues { (_, photos) -> photos.associate { it.key to it.matcher } }).isEqualTo(
            mapOf(1 to mapOf(longKey to BulkImageMatcher.SKU, "a____cv5000-2.jpg" to suffix, "b____cv5000-2.jpg" to suffix)),
        )
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "IMG_1.jpg | shoot_a____img_1.jpg |",
            "IMG_1 | shoot_a____img_1.jpg |",
            "img_1.JPG | shoot_a____img_1.jpg |",
            "Shoot A    IMG_1.jpg | shoot_a____img_1.jpg |",
            "Shoot A IMG_1.jpg | shoot_a____img_1.jpg |",
            "IMG_1.jpg | b____img_1.jpg a____img_1.jpg |",
            "IMG_1.jpg | img_1.jpg shoot_a____img_1.jpg |",
            "Shoot B    IMG_1.jpg | shoot_a____img_1.jpg shoot_b____img_1.jpg | shoot_a____img_1.jpg",
        ],
    )
    fun `resolve should leave folded photos a cell names to it, the rest to rules`(cell: String, keys: String, skuKey: String?) {
        val products = listOf(product(1, skus = listOf("IMG_1")), product(2, imageCells = listOf(cell)))

        val resolution = resolve(products, keys.split(' ').toSet())

        val expected = skuKey?.let { assigned(1, it, BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(1)) }
        assertThat(resolution).isEqualTo(expected ?: PhotoResolution(mapOf(), listOf()))
    }

    @Test
    fun `resolve should match the legacy product name to a folded photo's leaf after any whole key`() {
        val products = listOf(product(1, name = "Blue Mug"), product(2, name = "Red Mug"))
        val listing = setOf("blue_mug.jpg", "shoot_a____blue_mug.jpg", "shoot_a____red_mug.jpg")
        val resolution = resolve(products, listing, matchByProductName = true)

        assertThat(resolution.assignments.mapValues { (_, photos) -> photos.map { it.key } })
            .isEqualTo(mapOf(1 to listOf("blue_mug.jpg"), 2 to listOf("shoot_a____red_mug.jpg")))
    }

    @Test
    fun `resolve should offer a folded legacy photo exactly through its leaf, not the folders in front of it`() {
        val products = listOf(product(1, name = "Tote Bag"), product(2, name = "Red Mug"))

        val resolution = resolve(products, setOf("tote_bag____tote_bag.jpg", "red_mug.jpg"), matchByProductName = true)

        assertThat(resolution.assignments).isEqualTo(
            mapOf(
                1 to listOf(PhotoAssignment("tote_bag____tote_bag.jpg", matcher = null, tier = EXACT, stayDraft = false)),
                2 to listOf(PhotoAssignment("red_mug.jpg", matcher = null, tier = EXACT, stayDraft = false)),
            ),
        )
        assertThat(PhotoResolver.legacyNameMatchOffer(1, "tote_bag____tote_bag.jpg"))
            .isEqualTo(PhotoMatchOffer(1, PhotoIdentifier("tote bag"), EXACT))
        assertThat(PhotoResolver.legacyNameMatchOffer(2, "red_mug.jpg"))
            .isEqualTo(PhotoMatchOffer(2, PhotoIdentifier("red mug"), EXACT))
    }

    private fun resolve(
        products: List<PhotoSheetProduct>,
        listing: Set<String>,
        behaviours: Map<BulkImageMatcher, BulkImageMatcherConfig> = ATTACH_ALL,
        matchByProductName: Boolean = false,
    ): PhotoResolution = PhotoResolver.resolve(PhotoSheetView(products), listing, behaviours, matchByProductName)

    private fun decisionOf(resolution: PhotoResolution, key: String): Pair<Set<Int>, List<UnassignedPhoto>> {
        val assignedTo = resolution.assignments.filterValues { photos -> photos.any { it.key == key } }.keys
        return assignedTo to resolution.unassigned.filter { it.key == key }
    }

    private fun assigned(
        firstRowNumber: Int,
        key: String,
        matcher: BulkImageMatcher?,
        tier: PhotoMatchTier,
        stayDraft: Boolean = false,
        digitsOnly: Boolean = false,
        optionRowNumbers: List<Int> = listOf(),
    ): PhotoResolution {
        val assignment = PhotoAssignment(key, matcher, tier, stayDraft, digitsOnly, optionRowNumbers)
        return PhotoResolution(mapOf(firstRowNumber to listOf(assignment)), listOf())
    }

    private fun unassigned(key: String, reason: UnassignedPhotoReason, candidateCount: Int): PhotoResolution {
        return PhotoResolution(mapOf(), listOf(UnassignedPhoto(key, reason, candidateCount)))
    }

    private fun product(
        firstRowNumber: Int,
        isUpdate: Boolean = false,
        name: String? = "Product $firstRowNumber",
        skus: List<String?> = listOf(null),
        imageCells: List<String> = listOf(),
        style: String? = null,
    ): PhotoSheetProduct {
        return PhotoSheetProduct(
            firstRowNumber = firstRowNumber,
            isUpdate = isUpdate,
            name = name,
            rows = skus.mapIndexed { index, sku ->
                PhotoSheetRow(
                    rowNumber = firstRowNumber + index,
                    sku = sku,
                    imageCells = if (index == 0) imageCells else listOf(),
                )
            },
            style = style,
        )
    }
}
