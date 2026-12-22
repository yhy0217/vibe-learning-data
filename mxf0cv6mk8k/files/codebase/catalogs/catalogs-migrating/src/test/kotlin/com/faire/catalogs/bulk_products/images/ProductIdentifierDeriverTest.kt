package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductIdentifierDeriverTest {

    @Test
    fun `derive should normalize each option SKU`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("AD2477-VR-BLACK", "AD2477_VR_RED"))

        assertThat(identifiers.optionSkus.map { it.value }).containsExactly("ad2477 vr black", "ad2477 vr red")
    }

    @Test
    fun `derive should give the longest whole-token prefix shared by all option SKUs as the style`() {
        val skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED", "AD2477-VR-RED-XL")

        val identifiers = ProductIdentifierDeriver.derive(skus)

        assertThat(identifiers.style).isEqualTo(PhotoIdentifier("ad2477 vr"))
    }

    @Test
    fun `derive should not count a partly shared token in the style`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("X-DARK-RED", "X-DARK-ROSE"))

        assertThat(identifiers.style).isEqualTo(PhotoIdentifier("x dark"))
    }

    @Test
    fun `derive should give no style when the SKUs share no whole token`() {
        assertThat(ProductIdentifierDeriver.derive(listOf("ABC1", "ABC2")).style).isNull()
    }

    @Test
    fun `derive should give no style for a one-option product`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("AD2477-VR-BLACK"))

        with(identifiers) {
            assertThat(optionSkus.map { it.value }).containsExactly("ad2477 vr black")
            assertThat(style).isNull()
        }
    }

    @Test
    fun `derive should count SKUs that fold equal once, so they alone give no style`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("AB-123", "ab_123", "AB 123"))

        with(identifiers) {
            assertThat(optionSkus.map { it.value }).containsExactly("ab 123")
            assertThat(style).isNull()
        }
    }

    @Test
    fun `derive should drop blank SKUs and derive the style from the others`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("AB-1", null, "", " _ ", "AB-2"))

        with(identifiers) {
            assertThat(optionSkus.map { it.value }).containsExactly("ab 1", "ab 2")
            assertThat(style).isEqualTo(PhotoIdentifier("ab"))
        }
    }

    @Test
    fun `derive should give no style when only one SKU is left after dropping blank ones`() {
        assertThat(ProductIdentifierDeriver.derive(listOf("AB-1", null, "")).style).isNull()
    }

    @Test
    fun `derive should give no identifiers for a product without SKUs`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf(null, ""))

        assertThat(identifiers).isEqualTo(ProductIdentifiers(optionSkus = setOf(), style = null))
    }

    @Test
    fun `derive should allow a style equal to one of the product's own SKUs`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("AD2477", "AD2477-RED"))

        assertThat(identifiers.style).isEqualTo(PhotoIdentifier("ad2477"))
    }

    @Test
    fun `derive should give the first token of each multi-token SKU as a first part, once`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("AD2477-VR-BLACK", "AD2477_VR_RED", "X-RED", "12345-S"))

        assertThat(identifiers.firstParts.map { it.value }).containsExactly("ad2477", "x", "12345")
    }

    @Test
    fun `derive should give no first part for a single-token SKU`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("AD2477", "CV5000-RED"))

        assertThat(identifiers.firstParts).containsExactly(PhotoIdentifier("cv5000"))
        assertThat(ProductIdentifierDeriver.derive(listOf("AD2477")).firstParts).isEmpty()
    }

    @Test
    fun `derive should keep a given exact style next to the derived style`() {
        val skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED")

        val identifiers = ProductIdentifierDeriver.derive(skus, " AD2477 ")

        val derivedOnly = ProductIdentifierDeriver.derive(skus)
        assertThat(identifiers).isEqualTo(derivedOnly.copy(exactStyle = PhotoIdentifier("ad2477")))
        assertThat(identifiers.style).isEqualTo(PhotoIdentifier("ad2477 vr"))
    }

    @Test
    fun `derive should keep a given exact style for a one-option product, which has no derived style`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("STYLE1-VR-BLACK"), "STYLE1-VR")

        with(identifiers) {
            assertThat(style).isNull()
            assertThat(exactStyle).isEqualTo(PhotoIdentifier("style1 vr"))
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["", " ", " _ "])
    fun `derive should give no exact style when it is missing or folds to nothing`(exactStyle: String?) {
        val skus = listOf("AD2477-VR-BLACK", "AD2477-VR-RED")

        val identifiers = ProductIdentifierDeriver.derive(skus, exactStyle)

        assertThat(identifiers).isEqualTo(ProductIdentifierDeriver.derive(skus))
        assertThat(identifiers.style).isEqualTo(PhotoIdentifier("ad2477 vr"))
        assertThat(identifiers.exactStyle).isNull()
    }

    @ParameterizedTest
    @ValueSource(strings = ["b1", "abcd", "a-b-c-d", "12 34", "(ab1)"])
    fun `an identifier with fewer than five letters and digits should be short`(value: String) {
        assertThat(PhotoIdentifier(PhotoNameNormalizer.normalize(value)!!).isShort).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = ["abcde", "ab-cde", "12345", "cv5000"])
    fun `an identifier with five or more letters and digits should not be short`(value: String) {
        assertThat(PhotoIdentifier(PhotoNameNormalizer.normalize(value)!!).isShort).isFalse()
    }

    @Test
    fun `derive should mark short option SKUs and styles`() {
        val identifiers = ProductIdentifierDeriver.derive(listOf("B1-RED", "B1-BLUE"))

        with(identifiers) {
            assertThat(optionSkus.map { it.isShort }).containsExactly(false, false)
            assertThat(style!!.isShort).isTrue()
        }
    }
}
