package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoMatchRuleTest {

    @Test
    fun `rules should be evaluated in the order the matcher enum documents`() {
        assertThat(PhotoResolver.rules).containsExactly(
            SkuPhotoMatchRule,
            StyleCodePhotoMatchRule,
            StyleCodeViewPhotoMatchRule,
            OptionValuePhotoMatchRule,
            IdentifierSuffixPhotoMatchRule,
            NormalisedProductNamePhotoMatchRule,
            StyleCodeRunOnPhotoMatchRule,
            SkuRunOnPhotoMatchRule,
        )
        assertThat(PhotoResolver.rules.map { it.matcher }.distinct()).isEqualTo(BulkImageMatcher.entries)
    }

    @Test
    fun `SKU should propose the product with an option SKU equal to the stem`() {
        val index = PhotoMatchIndex(
            listOf(product(1, skus = listOf("CV5000", "CV5001")), product(3, skus = listOf("CV6000"))),
        )

        assertThat(SkuPhotoMatchRule.productsOffered("cv5001", index)).containsExactly(1)
        assertThat(SkuPhotoMatchRule.productsOffered("cv6000", index)).containsExactly(3)
        assertThat(SkuPhotoMatchRule.productsOffered("cv", index)).isEmpty()
    }

    @Test
    fun `SKU should propose every product whose SKU folds to the stem`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AB-123")), product(2, skus = listOf("ab_123"))))

        assertThat(SkuPhotoMatchRule.productsOffered("ab 123", index)).containsExactlyInAnyOrder(1, 2)
    }

    @Test
    fun `SKU should propose a product once when two of its options share a SKU`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AB-123", "AB-123"))))

        assertThat(SkuPhotoMatchRule.productsOffered("ab 123", index)).containsExactly(1)
    }

    @Test
    fun `STYLE_CODE should propose the product whose style identifier equals the stem`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED"))))

        assertThat(StyleCodePhotoMatchRule.productsOffered("ad2477 vr", index)).containsExactly(1)
        assertThat(StyleCodePhotoMatchRule.productsOffered("ad2477 vr black", index)).isEmpty()
    }

    @Test
    fun `STYLE_CODE should propose the product whose unique first part equals the stem`() {
        val index = PhotoMatchIndex(
            listOf(
                product(1, skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED")),
                product(2, skus = listOf("X-RED")),
                product(3, skus = listOf("12345-RED")),
            ),
        )

        assertThat(StyleCodePhotoMatchRule.productsOffered("ad2477", index)).containsExactly(1)
        assertThat(StyleCodePhotoMatchRule.productsOffered("x", index)).containsExactly(2)
        assertThat(StyleCodePhotoMatchRule.productsOffered("12345", index)).containsExactly(3)
        assertThat(StyleCodePhotoMatchRule.productsOffered("vr", index)).isEmpty()
    }

    @Test
    fun `the index should keep a first part only when exactly one product has it`() {
        val index = PhotoMatchIndex(
            listOf(
                product(1, skus = listOf("AD2477-VR-BLACK")),
                product(2, skus = listOf("AD2477-XY-BLACK")),
                product(3, skus = listOf("CD456-RED", "CD456-BLUE")),
                product(4, skus = listOf("CD456")),
                product(5, skus = listOf("EF789")),
            ),
        )

        assertThat(index.productsByFirstPart).isEqualTo(mapOf("cd456" to setOf(3)))
    }

    @Test
    fun `a first part should stay out of the SKU and style lookups`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AD2477-VR-BLACK"))))

        assertThat(SkuPhotoMatchRule.productsOffered("ad2477", index)).isEmpty()
        assertThat(index.productsByStyle).isEmpty()
        assertThat(index.productsByIdentifier("ad2477")).isEmpty()
    }

    @Test
    fun `STYLE_CODE should propose nothing for a one-option product`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AD2477-VR"))))

        assertThat(StyleCodePhotoMatchRule.productsOffered("ad2477 vr", index)).isEmpty()
    }

    @Test
    fun `NORMALISED_PRODUCT_NAME should propose the product whose folded name equals the stem`() {
        val index = PhotoMatchIndex(listOf(product(1, name = "200g Kraft Bag"), product(2, name = "Mug")))

        assertThat(NormalisedProductNamePhotoMatchRule.productsOffered("200g kraft bag", index)).containsExactly(1)
    }

    @Test
    fun `NORMALISED_PRODUCT_NAME should propose every product with the same folded name`() {
        val index = PhotoMatchIndex(
            listOf(product(1, name = "Blue Mug"), product(2, name = "blue_mug"), product(3, name = null)),
        )

        assertThat(NormalisedProductNamePhotoMatchRule.productsOffered("blue mug", index)).containsExactlyInAnyOrder(1, 2)
    }

    @Test
    fun `IDENTIFIER_SUFFIX should propose every product an identifier prefix of the stem belongs to`() {
        val index = PhotoMatchIndex(
            listOf(
                product(1, skus = listOf("X-DARK-RED", "X-DARK-BLUE")),
                product(2, skus = listOf("X")),
                product(3, skus = listOf("X-DARK-RED-FRONT")),
            ),
        )

        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("x dark red front", index)).containsExactlyInAnyOrder(1, 2)
        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("x dark 3", index)).containsExactlyInAnyOrder(1, 2)
    }

    @Test
    fun `IDENTIFIER_SUFFIX should propose an option SKU or a style identifier followed by a suffix of any length`() {
        val index = PhotoMatchIndex(
            listOf(product(1, skus = listOf("AB123")), product(2, skus = listOf("CD456-RED", "CD456-BLUE"))),
        )

        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ab123 front left top view", index)).containsExactly(1)
        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("cd456 a b c d e", index)).containsExactly(2)
        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ab123front", index)).isEmpty()
    }

    @Test
    fun `prefixTokenCounts should leave a suffix of any length by default, longest prefix first`() {
        assertThat(IdentifierSuffixPhotoMatchRule.prefixTokenCounts(6).toList()).containsExactly(5, 4, 3, 2, 1)
        assertThat(IdentifierSuffixPhotoMatchRule.prefixTokenCounts(1).toList()).isEmpty()
    }

    @Test
    fun `prefixTokenCounts with the first-part cap should leave a suffix of at most three tokens`() {
        val cap = IdentifierSuffixPhotoMatchRule.MAX_FIRST_PART_SUFFIX_TOKENS

        assertThat(cap).isEqualTo(3)
        assertThat(IdentifierSuffixPhotoMatchRule.prefixTokenCounts(4, cap).toList()).containsExactly(3, 2, 1)
        assertThat(IdentifierSuffixPhotoMatchRule.prefixTokenCounts(5, cap).toList()).containsExactly(4, 3, 2)
        assertThat(IdentifierSuffixPhotoMatchRule.prefixTokenCounts(5, cap)).doesNotContain(1)
    }

    @Test
    fun `IDENTIFIER_SUFFIX should propose a unique first part followed by one to three suffix tokens`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AD2477-VR-BLACK"))))

        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ad2477 front", index)).containsExactly(1)
        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ad2477 a b c", index)).containsExactly(1)
        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ad2477 a b c d", index)).isEmpty()
        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ad2477", index)).isEmpty()
        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ad2477front", index)).isEmpty()
    }

    @Test
    fun `IDENTIFIER_SUFFIX should keep an uncapped suffix for option SKUs and styles that share a unique first part`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED"))))

        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ad2477 vr a b c d", index)).containsExactly(1)
        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ad2477 vr red a b c d", index)).containsExactly(1)
    }

    @Test
    fun `IDENTIFIER_SUFFIX should propose nothing through a first part two products share`() {
        val index = PhotoMatchIndex(
            listOf(product(1, skus = listOf("AD2477-VR-BLACK")), product(2, skus = listOf("AD2477-XY-BLACK"))),
        )

        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ad2477 front", index)).isEmpty()
        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("ad2477 vr black 2", index)).containsExactly(1)
    }

    @Test
    fun `IDENTIFIER_SUFFIX should apply the floor and the digits-only guard to a winning first part`() {
        assertThat(IdentifierSuffixPhotoMatchRule.refusal("ab1 front", PhotoIdentifier("ab1")))
            .isEqualTo(UnassignedPhotoReason.IDENTIFIER_TOO_SHORT)
        assertThat(IdentifierSuffixPhotoMatchRule.refusal("12345 2", PhotoIdentifier("12345"))).isNull()
        assertThat(IdentifierSuffixPhotoMatchRule.refusal("1234 2", PhotoIdentifier("1234")))
            .isEqualTo(UnassignedPhotoReason.IDENTIFIER_TOO_SHORT)
        assertThat(IdentifierSuffixPhotoMatchRule.refusal("ad2477 a b c", PhotoIdentifier("ad2477"))).isNull()
    }

    @Test
    fun `STYLE_CODE run-on should not read first parts`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AD2477-VR-BLACK"))))

        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("ad2477front", index)).isEmpty()
    }

    @Test
    fun `IDENTIFIER_SUFFIX should propose nothing for a stem equal to an identifier`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("CV5000"))))

        assertThat(IdentifierSuffixPhotoMatchRule.productsOffered("cv5000", index)).isEmpty()
    }

    @Test
    fun `IDENTIFIER_SUFFIX should refuse a claim whose winning identifier is short`() {
        assertThat(IdentifierSuffixPhotoMatchRule.refusal("st 9", PhotoIdentifier("st")))
            .isEqualTo(UnassignedPhotoReason.IDENTIFIER_TOO_SHORT)
        assertThat(IdentifierSuffixPhotoMatchRule.refusal("st blue 9", PhotoIdentifier("st blue"))).isNull()
    }

    @Test
    fun `IDENTIFIER_SUFFIX should accept a digits-only stem whose identifier has five digits`() {
        assertThat(IdentifierSuffixPhotoMatchRule.refusal("12345 2", PhotoIdentifier("12345"))).isNull()
    }

    @Test
    fun `IDENTIFIER_SUFFIX should refuse a digits-only stem whose four-digit identifier is short`() {
        assertThat(IdentifierSuffixPhotoMatchRule.refusal("1234 2", PhotoIdentifier("1234")))
            .isEqualTo(UnassignedPhotoReason.IDENTIFIER_TOO_SHORT)
    }

    @Test
    fun `IDENTIFIER_SUFFIX should refuse a digits-only stem whose identifier has fewer than four digits`() {
        assertThat(IdentifierSuffixPhotoMatchRule.refusal("123 1", PhotoIdentifier("123")))
            .isEqualTo(UnassignedPhotoReason.DIGITS_ONLY)
    }

    @Test
    fun `STYLE_CODE run-on should propose the product whose style the stem runs on from without a separator`() {
        val index = PhotoMatchIndex(
            listOf(
                product(1, skus = listOf("AB123-RED", "AB123-BLUE")),
                product(2, skus = listOf("X-DARK-RED", "X-DARK-BLUE")),
            ),
        )

        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("ab123front", index)).containsExactly(1)
        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("ab123front 2", index)).containsExactly(1)
        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("x darkfront", index)).containsExactly(2)
        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("ab123", index)).isEmpty()
        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("ab123 front", index)).isEmpty()
        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("ab12front", index)).isEmpty()
    }

    @Test
    fun `STYLE_CODE run-on should read only style identifiers, not option SKUs`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AB123")), product(2, skus = listOf("CD456-RED"))))

        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("ab123front", index)).isEmpty()
        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("cd456 redfront", index)).isEmpty()
    }

    @Test
    fun `STYLE_CODE run-on should propose nothing through a style of fewer than three characters`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AB-1", "AB-2"))))

        assertThat(StyleCodeRunOnPhotoMatchRule.productsOffered("abcd", index)).isEmpty()
    }

    @Test
    fun `STYLE_CODE run-on should offer every style the stem runs on from, each through its own style`() {
        val index = PhotoMatchIndex(
            listOf(
                product(1, skus = listOf("AB123-RED", "AB123-BLUE")),
                product(3, skus = listOf("AB1234-1", "AB1234-2")),
            ),
        )

        assertThat(StyleCodeRunOnPhotoMatchRule.candidates("ab1234x", index)).containsExactlyInAnyOrder(
            offer(1, "ab123", PhotoMatchTier.LIKELY),
            offer(3, "ab1234", PhotoMatchTier.LIKELY),
        )
    }

    @Test
    fun `STYLE_CODE run-on should refuse a claim through a short style but accept one of five characters`() {
        assertThat(StyleCodeRunOnPhotoMatchRule.refusal("abcfront", PhotoIdentifier("abc")))
            .isEqualTo(UnassignedPhotoReason.IDENTIFIER_TOO_SHORT)
        assertThat(StyleCodeRunOnPhotoMatchRule.refusal("ab123front", PhotoIdentifier("ab123"))).isNull()
    }

    @Test
    fun `STYLE_CODE run-on should refuse every digits-only stem whatever the length of its style`() {
        assertThat(StyleCodeRunOnPhotoMatchRule.refusal("1239", PhotoIdentifier("123")))
            .isEqualTo(UnassignedPhotoReason.DIGITS_ONLY)
        assertThat(StyleCodeRunOnPhotoMatchRule.refusal("12349", PhotoIdentifier("1234")))
            .isEqualTo(UnassignedPhotoReason.DIGITS_ONLY)
        assertThat(StyleCodeRunOnPhotoMatchRule.refusal("123459", PhotoIdentifier("12345")))
            .isEqualTo(UnassignedPhotoReason.DIGITS_ONLY)
        assertThat(StyleCodeRunOnPhotoMatchRule.refusal("12345a", PhotoIdentifier("12345"))).isNull()
    }

    @Test
    fun `SKU run-on should offer the product whose option SKU the stem runs on from without a separator`() {
        val index = PhotoMatchIndex(
            listOf(product(1, skus = listOf("AB1234", "AB1235")), product(2, skus = listOf("CD456-RED"))),
        )

        assertThat(SkuRunOnPhotoMatchRule.candidates("ab1234front", index))
            .containsExactly(offer(1, "ab1234", PhotoMatchTier.LIKELY))
        assertThat(SkuRunOnPhotoMatchRule.productsOffered("cd456 redback 2", index)).containsExactly(2)
        assertThat(SkuRunOnPhotoMatchRule.productsOffered("ab1234", index)).isEmpty()
        assertThat(SkuRunOnPhotoMatchRule.productsOffered("ab1234 front", index)).isEmpty()
        assertThat(SkuRunOnPhotoMatchRule.productsOffered("ab123front", index)).isEmpty()
    }

    @Test
    fun `SKU run-on should read only option SKUs, not styles or first parts`() {
        val index = PhotoMatchIndex(
            listOf(
                product(1, skus = listOf("AB123-RED", "AB123-BLUE"), style = "XY789"),
                product(2, skus = listOf("AD2477-VR-BLACK")),
            ),
        )

        assertThat(SkuRunOnPhotoMatchRule.productsOffered("ab123front", index)).isEmpty()
        assertThat(SkuRunOnPhotoMatchRule.productsOffered("xy789front", index)).isEmpty()
        assertThat(SkuRunOnPhotoMatchRule.productsOffered("ad2477front", index)).isEmpty()
    }

    @Test
    fun `SKU run-on should offer nothing through an option SKU of fewer than three characters`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AB")), product(2, skus = listOf("ABC"))))

        assertThat(SkuRunOnPhotoMatchRule.productsOffered("abd", index)).isEmpty()
        assertThat(SkuRunOnPhotoMatchRule.productsOffered("abcd", index)).containsExactly(2)
    }

    @Test
    fun `SKU run-on should offer every option SKU the stem runs on from, each through its own SKU`() {
        val index = PhotoMatchIndex(
            listOf(product(1, skus = listOf("BLUELAGOON1")), product(2, skus = listOf("BLUELAGOON123"))),
        )

        assertThat(SkuRunOnPhotoMatchRule.candidates("bluelagoon123a", index)).containsExactlyInAnyOrder(
            offer(1, "bluelagoon1", PhotoMatchTier.LIKELY),
            offer(2, "bluelagoon123", PhotoMatchTier.LIKELY),
        )
    }

    @Test
    fun `SKU run-on should apply the digits-only guard and the floor to the winning SKU`() {
        assertThat(SkuRunOnPhotoMatchRule.refusal("123459", PhotoIdentifier("12345")))
            .isEqualTo(UnassignedPhotoReason.DIGITS_ONLY)
        assertThat(SkuRunOnPhotoMatchRule.refusal("abcfront", PhotoIdentifier("abc")))
            .isEqualTo(UnassignedPhotoReason.IDENTIFIER_TOO_SHORT)
        assertThat(SkuRunOnPhotoMatchRule.refusal("ab1234front", PhotoIdentifier("ab1234"))).isNull()
    }

    @Test
    fun `the index should list the option SKU lengths longest first, once each`() {
        val index = PhotoMatchIndex(
            listOf(product(1, skus = listOf("AB1", "CD2", "AB1234")), product(2, skus = listOf("X-DARK-RED"))),
        )

        assertThat(index.optionSkuLengths).containsExactly(10, 6, 3)
    }

    @Test
    fun `suffixAfter should give the tokens run on after the identifier, or null for any other form`() {
        assertThat(RunOnPhotoMatchRule.suffixAfter("ab123front 2", "ab123")).containsExactly("front", "2")
        assertThat(RunOnPhotoMatchRule.suffixAfter("x darkfront", "x dark")).containsExactly("front")
        assertThat(RunOnPhotoMatchRule.suffixAfter("ab123 front", "ab123")).isNull()
        assertThat(RunOnPhotoMatchRule.suffixAfter("ab123", "ab123")).isNull()
        assertThat(RunOnPhotoMatchRule.suffixAfter("ab12front", "ab123")).isNull()
        assertThat(RunOnPhotoMatchRule.suffixAfter("abcd", "ab")).isNull()
    }

    @Test
    fun `exact rules should refuse a digits-only stem only below four digits`() {
        assertThat(SkuPhotoMatchRule.refusal("123", PhotoIdentifier("123"))).isEqualTo(UnassignedPhotoReason.DIGITS_ONLY)
        assertThat(StyleCodePhotoMatchRule.refusal("12 3", PhotoIdentifier("12 3")))
            .isEqualTo(UnassignedPhotoReason.DIGITS_ONLY)
        assertThat(NormalisedProductNamePhotoMatchRule.refusal("2024", PhotoIdentifier("2024"))).isNull()
        assertThat(SkuPhotoMatchRule.refusal("ab1", PhotoIdentifier("ab1"))).isNull()
    }

    @Test
    fun `the digits-only guard should allow an exact match from four digits`() {
        assertThat(DigitsOnlyPhotoStemGuard.allowsExactMatch("123")).isFalse()
        assertThat(DigitsOnlyPhotoStemGuard.allowsExactMatch("1 2 3")).isFalse()
        assertThat(DigitsOnlyPhotoStemGuard.allowsExactMatch("1234")).isTrue()
        assertThat(DigitsOnlyPhotoStemGuard.allowsExactMatch("12 34")).isTrue()
        assertThat(DigitsOnlyPhotoStemGuard.allowsExactMatch("st")).isTrue()
    }

    @Test
    fun `the digits-only guard should allow a suffix match from an identifier of four digits`() {
        assertThat(DigitsOnlyPhotoStemGuard.allowsSuffixMatch("123 1", "123")).isFalse()
        assertThat(DigitsOnlyPhotoStemGuard.allowsSuffixMatch("1234 2", "1234")).isTrue()
        assertThat(DigitsOnlyPhotoStemGuard.allowsSuffixMatch("12 34 5", "12 34")).isTrue()
        assertThat(DigitsOnlyPhotoStemGuard.allowsSuffixMatch("12 34 5", "12")).isFalse()
        assertThat(DigitsOnlyPhotoStemGuard.allowsSuffixMatch("st 9", "st")).isTrue()
    }

    @Test
    fun `SKU should offer a photo named by an option SKU exactly, through that SKU`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AB1234-RED"))))

        assertThat(SkuPhotoMatchRule.candidates("ab1234 red", index))
            .containsExactly(PhotoMatchOffer(1, PhotoIdentifier("ab1234 red"), PhotoMatchTier.EXACT, optionRowNumbers = setOf(1)))
    }

    @Test
    fun `STYLE_CODE should offer a photo named by the exact style exactly`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AB1234-RED"), style = "AB1234")))

        assertThat(StyleCodePhotoMatchRule.candidates("ab1234", index))
            .containsExactly(offer(1, "ab1234", PhotoMatchTier.EXACT))
    }

    @Test
    fun `STYLE_CODE should offer a photo named by a derived style or a unique first part as likely`() {
        val index = PhotoMatchIndex(
            listOf(
                product(1, skus = listOf("X-DARK-RED", "X-DARK-BLUE")),
                product(2, skus = listOf("AD2477-VR-BLACK")),
            ),
        )

        assertThat(StyleCodePhotoMatchRule.candidates("x dark", index))
            .containsExactly(offer(1, "x dark", PhotoMatchTier.LIKELY))
        assertThat(StyleCodePhotoMatchRule.candidates("ad2477", index))
            .containsExactly(offer(2, "ad2477", PhotoMatchTier.LIKELY))
    }

    @Test
    fun `STYLE_CODE should give one exact offer to a product whose derived style is its exact style`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("X-DARK-RED", "X-DARK-BLUE"), style = "X-DARK")))

        assertThat(StyleCodePhotoMatchRule.candidates("x dark", index))
            .containsExactly(offer(1, "x dark", PhotoMatchTier.EXACT))
    }

    @Test
    fun `IDENTIFIER_SUFFIX should offer a photo as likely through the identifier it starts with`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("CV5000"))))

        assertThat(IdentifierSuffixPhotoMatchRule.candidates("cv5000 2", index))
            .containsExactly(offer(1, "cv5000", PhotoMatchTier.LIKELY))
    }

    @Test
    fun `IDENTIFIER_SUFFIX should offer a photo through every identifier it starts with`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AA9999")), product(2, skus = listOf("AA9999-7"))))

        assertThat(IdentifierSuffixPhotoMatchRule.candidates("aa9999 7 front", index)).containsExactlyInAnyOrder(
            offer(1, "aa9999", PhotoMatchTier.LIKELY),
            offer(2, "aa9999 7", PhotoMatchTier.LIKELY),
            offer(2, "aa9999", PhotoMatchTier.LIKELY),
        )
    }

    @Test
    fun `STYLE_CODE run-on should offer a photo as likely through the style it runs on from`() {
        val index = PhotoMatchIndex(listOf(product(1, skus = listOf("AB123-RED"), style = "AB123")))

        assertThat(StyleCodeRunOnPhotoMatchRule.candidates("ab123front", index))
            .containsExactly(offer(1, "ab123", PhotoMatchTier.LIKELY))
    }

    @Test
    fun `NORMALISED_PRODUCT_NAME should offer a photo as likely through the folded name`() {
        val index = PhotoMatchIndex(listOf(product(1, name = "Tote Bag")))

        assertThat(NormalisedProductNamePhotoMatchRule.candidates("tote bag", index))
            .containsExactly(offer(1, "tote bag", PhotoMatchTier.LIKELY))
    }

    @Test
    fun `strongestOf should keep the exact offers over longer likely ones`() {
        val exact = offer(1, "tote bag", PhotoMatchTier.EXACT)
        val likely = offer(2, "tote bag front", PhotoMatchTier.LIKELY)

        assertThat(PhotoMatchOffer.strongestOf(listOf(likely, exact))).containsExactly(exact)
    }

    @Test
    fun `strongestOf should keep every offer of the longest identifier in the tier`() {
        val longest = offer(1, "aa9999 7", PhotoMatchTier.LIKELY)
        val sameLength = offer(2, "aa9999 7", PhotoMatchTier.LIKELY)
        val shorter = offer(3, "aa9999", PhotoMatchTier.LIKELY)

        assertThat(PhotoMatchOffer.strongestOf(listOf(shorter, longest, sameLength)))
            .containsExactlyInAnyOrder(longest, sameLength)
    }

    @Test
    fun `strongestOf should keep nothing from no offers`() {
        assertThat(PhotoMatchOffer.strongestOf(listOf())).isEmpty()
    }

    private fun PhotoMatchRule.productsOffered(stem: String, index: PhotoMatchIndex): Set<Int> {
        return candidates(stem, index).mapToSet { it.firstRowNumber }
    }

    private fun offer(firstRowNumber: Int, identifier: String, tier: PhotoMatchTier): PhotoMatchOffer {
        return PhotoMatchOffer(firstRowNumber, PhotoIdentifier(identifier), tier)
    }

    private fun product(
        firstRowNumber: Int,
        name: String? = "Product $firstRowNumber",
        skus: List<String?> = listOf(null),
        style: String? = null,
    ): PhotoSheetProduct {
        return PhotoSheetProduct(
            firstRowNumber = firstRowNumber,
            isUpdate = false,
            name = name,
            rows = skus.mapIndexed { index, sku -> PhotoSheetRow(firstRowNumber + index, sku, listOf()) },
            style = style,
        )
    }
}
