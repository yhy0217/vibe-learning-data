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
import org.junit.jupiter.params.provider.CsvSource

private val ATTACH_ALL = BulkImageMatcher.entries.associateWith {
    BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.KEEP_TEMPLATE)
}

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoResolverFirstPartTest {

    @Test
    fun `resolve should give text run on a multi-token style to the style over its shorter first part`() {
        val products = listOf(
            product(1, skus = listOf("ab123-dark-red", "ab123-dark-blue")),
            product(2, skus = listOf("x-dark-red", "x-dark-blue")),
        )

        val resolution = resolve(products, setOf("ab123-darkfront.jpg", "x-darkfront.jpg"))

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(PhotoAssignment("ab123-darkfront.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, false)),
                    2 to listOf(PhotoAssignment("x-darkfront.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, false)),
                ),
                listOf(),
            ),
        )
    }

    @ParameterizedTest
    @CsvSource(
        "ad2477.jpg, STYLE_CODE",
        "ad2477_front.jpg, IDENTIFIER_SUFFIX",
        "ad2477_a_b_c.jpg, IDENTIFIER_SUFFIX",
    )
    fun `resolve should assign a photo named by a product's unique first part`(key: String, matcher: BulkImageMatcher) {
        val products = listOf(product(1, skus = listOf("ad2477-vr-black", "ad2477-vr-red")))

        val resolution = resolve(products, setOf(key))

        assertThat(resolution).isEqualTo(assigned(1, key, matcher, LIKELY))
    }

    @Test
    fun `resolve should match a one-letter first part exactly`() {
        val resolution = resolve(listOf(product(1, skus = listOf("x-red"))), setOf("x.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "x.jpg", BulkImageMatcher.STYLE_CODE, LIKELY))
    }

    @Test
    fun `resolve should order first-part photos with the style photos, before the option photos`() {
        val products = listOf(product(1, skus = listOf("ad2477-vr-black", "ad2477-vr-red")))
        val listing = setOf(
            "ad2477-vr-red.jpg",
            "ad2477_front.jpg",
            "ad2477_10.jpg",
            "ad2477_a_b_c.jpg",
            "ad2477_2.jpg",
            "ad2477.jpg",
            "ad2477-vr.jpg",
        )

        val resolution = resolve(products, listing)

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(
                        PhotoAssignment("ad2477-vr.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
                        PhotoAssignment("ad2477.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
                        PhotoAssignment("ad2477_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ad2477_10.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ad2477_a_b_c.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ad2477_front.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ad2477-vr-red.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = false, optionRowNumbers = listOf(2)),
                    ),
                ),
                listOf(),
            ),
        )
    }

    @Test
    fun `resolve should match a five-digit first part exactly and by suffix in photo order`() {
        val products = listOf(product(1, skus = listOf("12345-red")))

        val resolution = resolve(products, setOf("12345_2.jpg", "12345.jpg"))

        assertThat(resolution.assignments.getValue(1)).containsExactly(
            PhotoAssignment("12345.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false, digitsOnly = true),
            PhotoAssignment("12345_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false, digitsOnly = true),
        )
        assertThat(resolution.unassigned).isEmpty()
    }

    @Test
    fun `resolve should match a four-digit first part exactly but not by suffix`() {
        val products = listOf(product(1, skus = listOf("1234-red")))

        val resolution = resolve(products, setOf("1234_2.jpg", "1234.jpg"))

        assertThat(resolution.assignments.getValue(1))
            .containsExactly(PhotoAssignment("1234.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false, digitsOnly = true))
        assertThat(resolution.unassigned)
            .containsExactly(UnassignedPhoto("1234_2.jpg", UnassignedPhotoReason.IDENTIFIER_TOO_SHORT, 1))
    }

    @Test
    fun `resolve should not match through a first part two products share, and keep their exact SKU matches`() {
        val products = listOf(
            product(1, skus = listOf("ad2477-vr-black")),
            product(2, skus = listOf("ad2477-xy-black")),
        )
        val listing = setOf(
            "ad2477.jpg",
            "ad2477_front.jpg",
            "ad2477_a_b_c.jpg",
            "ad2477-vr-black.jpg",
            "ad2477-vr-black_2.jpg",
            "ad2477-xy-black.jpg",
        )

        val resolution = resolve(products, listing)

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(
                        PhotoAssignment("ad2477-vr-black.jpg", BulkImageMatcher.SKU, EXACT, false, optionRowNumbers = listOf(1)),
                        PhotoAssignment("ad2477-vr-black_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                    ),
                    2 to listOf(
                        PhotoAssignment("ad2477-xy-black.jpg", BulkImageMatcher.SKU, EXACT, false, optionRowNumbers = listOf(2)),
                    ),
                ),
                listOf(
                    UnassignedPhoto("ad2477.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0),
                    UnassignedPhoto("ad2477_a_b_c.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0),
                    UnassignedPhoto("ad2477_front.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0),
                ),
            ),
        )
    }

    @Test
    fun `resolve should let a first part claim with three suffix tokens and not four, unlike a style`() {
        val products = listOf(
            product(1, skus = listOf("ad2477-vr-black")),
            product(2, skus = listOf("cd456-vr-black", "cd456-vr-red")),
        )
        val listing = setOf("ad2477_a_b_c.jpg", "ad2477_a_b_c_d.jpg", "cd456-vr_a_b_c_d.jpg")

        val resolution = resolve(products, listing)

        assertThat(resolution.assignments.mapValues { (_, photos) -> photos.map { it.key to it.matcher } }).isEqualTo(
            mapOf(
                1 to listOf("ad2477_a_b_c.jpg" to BulkImageMatcher.IDENTIFIER_SUFFIX),
                2 to listOf("cd456-vr_a_b_c_d.jpg" to BulkImageMatcher.IDENTIFIER_SUFFIX),
            ),
        )
        assertThat(resolution.unassigned)
            .containsExactly(UnassignedPhoto("ad2477_a_b_c_d.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0))
    }

    @Test
    fun `resolve should let a first part tie a single-token SKU by suffix only within the suffix cap`() {
        val products = listOf(product(1, skus = listOf("ad2477-vr-black")), product(2, skus = listOf("ad2477")))
        val listing = setOf("ad2477.jpg", "ad2477_a_b_c.jpg", "ad2477_a_b_c_d.jpg")

        val resolution = resolve(products, listing)

        assertThat(resolution.assignments.getValue(2)).containsExactlyInAnyOrder(
            PhotoAssignment("ad2477.jpg", BulkImageMatcher.SKU, EXACT, stayDraft = false, optionRowNumbers = listOf(2)),
            PhotoAssignment("ad2477_a_b_c_d.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
        )
        assertThat(resolution.assignments.keys).containsExactly(2)
        assertThat(resolution.unassigned)
            .containsExactly(UnassignedPhoto("ad2477_a_b_c.jpg", UnassignedPhotoReason.AMBIGUOUS, 2))
    }

    @ParameterizedTest
    @CsvSource(
        "ab1-red, ab1_front.jpg, IDENTIFIER_TOO_SHORT, 1",
        "ad2477-vr-black, ad2477front.jpg, NO_CANDIDATE, 0",
        "ad2477-vr-black, ad2477_a_b_c_d.jpg, NO_CANDIDATE, 0",
        "123-red, 123.jpg, DIGITS_ONLY, 1",
    )
    fun `resolve should not attach a photo through a first part outside the rule's bounds`(
        sku: String,
        key: String,
        reason: UnassignedPhotoReason,
        candidateCount: Int,
    ) {
        val resolution = resolve(listOf(product(1, skus = listOf(sku))), setOf(key))

        assertThat(resolution).isEqualTo(unassigned(key, reason, candidateCount))
    }

    @Test
    fun `resolve should not attach a first-part photo to a product that has image cells`() {
        val products = listOf(product(1, skus = listOf("ad2477-vr-black"), imageCells = listOf("other.jpg")))

        val resolution = resolve(products, setOf("ad2477_front.jpg", "other.jpg"))

        assertThat(resolution)
            .isEqualTo(unassigned("ad2477_front.jpg", UnassignedPhotoReason.CANDIDATE_HAS_IMAGE_CELLS, 1))
    }

    @Test
    fun `resolve should count an existing product toward a shared first part`() {
        val products = listOf(
            product(1, skus = listOf("ad2477-vr-black")),
            product(2, isUpdate = true, skus = listOf("ad2477-xy-black")),
        )

        val resolution = resolve(products, setOf("ad2477.jpg", "ad2477_front.jpg"))

        assertThat(resolution.assignments).isEmpty()
        assertThat(resolution.unassigned).containsExactly(
            UnassignedPhoto("ad2477.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0),
            UnassignedPhoto("ad2477_front.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0),
        )
    }

    @Test
    fun `resolve should let a five-digit first part claim a digits-only stem with three suffix tokens and not four`() {
        val products = listOf(product(1, skus = listOf("12345-red")))

        val resolution = resolve(products, setOf("12345_1_2_3.jpg", "12345_1_2_3_4.jpg"))

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(
                        PhotoAssignment(
                            key = "12345_1_2_3.jpg",
                            matcher = BulkImageMatcher.IDENTIFIER_SUFFIX,
                            tier = LIKELY,
                            stayDraft = false,
                            digitsOnly = true,
                        ),
                    ),
                ),
                listOf(UnassignedPhoto("12345_1_2_3_4.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0)),
            ),
        )
    }

    @Test
    fun `resolve should match a first part shared with the style exactly but not with text run on`() {
        val products = listOf(product(1, skus = listOf("ad2477-black-s", "ad2477-black-m")))

        val resolution = resolve(products, setOf("ad2477.jpg", "ad2477front.jpg"))

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(1 to listOf(PhotoAssignment("ad2477.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false))),
                listOf(UnassignedPhoto("ad2477front.jpg", UnassignedPhotoReason.NO_CANDIDATE, 0)),
            ),
        )
    }

    @Test
    fun `resolve should give a name photo to the name over the product's own short first part`() {
        val products = listOf(product(1, name = "Tee Shirt Classic", skus = listOf("tee-01")))

        val resolution = resolve(products, setOf("tee-shirt-classic.jpg"))

        assertThat(resolution)
            .isEqualTo(assigned(1, "tee-shirt-classic.jpg", BulkImageMatcher.NORMALISED_PRODUCT_NAME, LIKELY))
    }

    @Test
    fun `resolve should leave a name photo to the name rule when its short first part is shared`() {
        val products = listOf(
            product(1, name = "Tee Shirt Classic", skus = listOf("tee-01")),
            product(2, skus = listOf("tee-02")),
        )

        val resolution = resolve(products, setOf("tee-shirt-classic.jpg"))

        assertThat(resolution)
            .isEqualTo(assigned(1, "tee-shirt-classic.jpg", BulkImageMatcher.NORMALISED_PRODUCT_NAME, LIKELY))
    }

    @Test
    fun `resolve should label a name photo by the name over the product's own first part of five characters`() {
        val products = listOf(product(1, name = "Shirt Classic", skus = listOf("shirt-01")))

        val resolution = resolve(products, setOf("shirt-classic.jpg"))

        assertThat(resolution)
            .isEqualTo(assigned(1, "shirt-classic.jpg", BulkImageMatcher.NORMALISED_PRODUCT_NAME, LIKELY))
    }

    @Test
    fun `resolve should give a photo named by an exact style to its product over a shorter style it starts with`() {
        val products = listOf(
            product(1, skus = listOf("STYLE1-BLACK"), style = "STYLE1"),
            product(2, skus = listOf("STYLE1-VR-BLACK"), style = "STYLE1-VR"),
        )

        val resolution = resolve(products, setOf("STYLE1.jpg", "STYLE1-VR.jpg"))

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(PhotoAssignment("STYLE1.jpg", BulkImageMatcher.STYLE_CODE, EXACT, stayDraft = false)),
                    2 to listOf(PhotoAssignment("STYLE1-VR.jpg", BulkImageMatcher.STYLE_CODE, EXACT, stayDraft = false)),
                ),
                listOf(),
            ),
        )
    }

    @Test
    fun `resolve should give a photo named exactly after a SKU to it over a shorter SKU it starts with`() {
        val products = listOf(product(1, skus = listOf("AA9999")), product(2, skus = listOf("AA9999-7")))

        val resolution = resolve(products, setOf("AA9999-7.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "AA9999-7.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(2)))
    }

    @Test
    fun `resolve should give a photo to a SKU it starts with as likely when no product is named exactly`() {
        val resolution = resolve(listOf(product(1, skus = listOf("AA9999"))), setOf("AA9999-7.jpg"))

        assertThat(resolution).isEqualTo(assigned(1, "AA9999-7.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should give a photo named after a full SKU to it though another product's style starts it`() {
        val products = listOf(
            product(1, skus = listOf("ZZ1006-Natural"), style = "ZZ1006"),
            product(2, skus = listOf("ZZ1006-VR-Natural"), style = "ZZ1006-VR"),
        )

        val resolution = resolve(products, setOf("ZZ1006-VR-Natural.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "ZZ1006-VR-Natural.jpg", BulkImageMatcher.SKU, EXACT, optionRowNumbers = listOf(2)))
    }

    @Test
    fun `resolve should give a photo named exactly after an exact style to it over a shorter style run on into it`() {
        val products = listOf(
            product(1, skus = listOf("AB123-BLACK"), style = "AB123"),
            product(2, skus = listOf("AB1234-BLACK"), style = "AB1234"),
        )

        val resolution = resolve(products, setOf("AB1234.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "AB1234.jpg", BulkImageMatcher.STYLE_CODE, EXACT))
    }

    @Test
    fun `resolve should give a photo two products are both named after to nobody`() {
        val products = listOf(product(1, name = "Tote"), product(2, name = "Tote"))

        val resolution = resolve(products, setOf("Tote.jpg"))

        assertThat(resolution).isEqualTo(unassigned("Tote.jpg", UnassignedPhotoReason.AMBIGUOUS, candidateCount = 2))
    }

    @Test
    fun `resolve should keep a photo a product with image cells wins from a weaker offer`() {
        val products = listOf(
            product(1, skus = listOf("AA9999-7"), imageCells = listOf("other.jpg")),
            product(2, skus = listOf("AA9999")),
        )

        val resolution = resolve(products, setOf("AA9999-7.jpg", "other.jpg"))

        assertThat(resolution)
            .isEqualTo(unassigned("AA9999-7.jpg", UnassignedPhotoReason.CANDIDATE_HAS_IMAGE_CELLS, candidateCount = 1))
    }

    @Test
    fun `resolve should keep a photo an update row wins from a weaker offer`() {
        val products = listOf(product(1, isUpdate = true, skus = listOf("AA9999-7")), product(2, skus = listOf("AA9999")))

        val resolution = resolve(products, setOf("AA9999-7.jpg"))

        assertThat(resolution)
            .isEqualTo(unassigned("AA9999-7.jpg", UnassignedPhotoReason.UPDATE_ROW_ONLY, candidateCount = 1))
    }

    @ParameterizedTest
    @CsvSource(
        "AD2477-VR-BLACK;AD2477-VR-RED, , ad2477-vr.jpg, STYLE_CODE",
        "AD2477-VR-BLACK, , ad2477.jpg, STYLE_CODE",
        "AD2477-VR-BLACK, , ad2477-vr-black_2.jpg, IDENTIFIER_SUFFIX",
        "AD2477-VR-BLACK, , ad2477_front.jpg, IDENTIFIER_SUFFIX",
        "AB123-RED;AB123-BLUE, , ab123front.jpg, STYLE_CODE",
        ", Kraft Bag, kraft-bag.jpg, NORMALISED_PRODUCT_NAME",
    )
    fun `resolve should decide a photo in the likely tier through each likely rule when no offer is exact`(
        skus: String?,
        name: String?,
        key: String,
        matcher: BulkImageMatcher,
    ) {
        val product = product(1, name = name, skus = skus?.split(';') ?: listOf(null))

        val resolution = resolve(listOf(product, product(2, skus = listOf("ZZ0000"))), setOf(key))

        assertThat(resolution).isEqualTo(assigned(1, key, matcher, LIKELY))
    }

    @Test
    fun `resolve should give a likely photo to a first part by suffix over a shorter style run on into it`() {
        val products = listOf(
            product(1, skus = listOf("AB123-RED", "AB123-BLUE")),
            product(2, skus = listOf("AB123FRONT-X")),
        )

        val resolution = resolve(products, setOf("ab123front_2.jpg"))

        assertThat(resolution).isEqualTo(assigned(2, "ab123front_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY))
    }

    @Test
    fun `resolve should match photos named by either the derived or the exact style of a product`() {
        val products = listOf(
            product(1, skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED"), style = "AD2477"),
            product(2, skus = listOf("AD2477-XY-BLACK")),
        )
        val listing = setOf("ad2477.jpg", "ad2477front.jpg", "ad2477_2.jpg", "ad2477-vr.jpg", "ad2477-vr_2.jpg")

        val resolution = resolve(products, listing)

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(
                    1 to listOf(
                        PhotoAssignment("ad2477-vr.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
                        PhotoAssignment("ad2477.jpg", BulkImageMatcher.STYLE_CODE, EXACT, stayDraft = false),
                        PhotoAssignment("ad2477-vr_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
                        PhotoAssignment("ad2477_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, EXACT, stayDraft = false),
                        PhotoAssignment("ad2477front.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
                    ),
                ),
                listOf(),
            ),
        )
    }

    @Test
    fun `resolve should match the suffix and run-on forms of the derived and the exact style each on its own`() {
        val products = listOf(
            product(1, skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED"), style = "AD-2477"),
            product(2, skus = listOf("AD2477-XY-BLACK")),
        )
        val listing = setOf("ad2477-vr_2.jpg", "ad2477-vrfront.jpg", "ad-2477_2.jpg", "ad-2477front.jpg")

        val resolution = resolve(products, listing)

        assertThat(resolution.assignments.getValue(1)).containsExactlyInAnyOrder(
            PhotoAssignment("ad2477-vr_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, LIKELY, stayDraft = false),
            PhotoAssignment("ad2477-vrfront.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
            PhotoAssignment("ad-2477_2.jpg", BulkImageMatcher.IDENTIFIER_SUFFIX, EXACT, stayDraft = false),
            PhotoAssignment("ad-2477front.jpg", BulkImageMatcher.STYLE_CODE, LIKELY, stayDraft = false),
        )
        assertThat(resolution.assignments.keys).containsExactly(1)
        assertThat(resolution.unassigned).isEmpty()
    }

    @Test
    fun `resolve should find no candidate for photos named by a shared first part without exact styles`() {
        val products = listOf(
            product(1, skus = listOf("STYLE1-BLACK")),
            product(2, skus = listOf("STYLE1-VR-BLACK")),
        )

        val resolution = resolve(products, setOf("STYLE1.jpg", "STYLE1-VR.jpg"))

        assertThat(resolution).isEqualTo(
            PhotoResolution(
                mapOf(),
                listOf(
                    UnassignedPhoto("STYLE1-VR.jpg", UnassignedPhotoReason.NO_CANDIDATE, candidateCount = 0),
                    UnassignedPhoto("STYLE1.jpg", UnassignedPhotoReason.NO_CANDIDATE, candidateCount = 0),
                ),
            ),
        )
    }

    private fun resolve(products: List<PhotoSheetProduct>, listing: Set<String>): PhotoResolution {
        return PhotoResolver.resolve(PhotoSheetView(products), listing, ATTACH_ALL, matchByProductName = false)
    }

    private fun assigned(
        firstRowNumber: Int,
        key: String,
        matcher: BulkImageMatcher,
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
