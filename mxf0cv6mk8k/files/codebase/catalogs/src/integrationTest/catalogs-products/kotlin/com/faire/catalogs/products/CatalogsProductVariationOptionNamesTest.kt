package com.faire.catalogs.products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductVariationOptionNames
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.ProductVariationMap
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductVariationOptionNamesTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productVariationOptionNamesProvider: ProductVariationOptionNamesProvider

    private lateinit var productVariationOptionNames: ProductVariationOptionNames

    @BeforeEach
    fun setup() {
        productVariationOptionNames = productVariationOptionNamesProvider.get()
    }

    @Test
    fun `normalize option names properly`() {
        assertThat(
            productVariationOptionNames.normalizesTo(
                null,
                productVariationOptionNames.bulkUploaderPrepackOptionName,
            ),
        ).isFalse()

        assertThat(
            productVariationOptionNames.normalizesTo(
                "Size",
                productVariationOptionNames.bulkUploaderPrepackOptionName,
            ),
        ).isFalse()

        assertThat(
            productVariationOptionNames.normalizesTo(
                "Size",
                productVariationOptionNames.bulkUploaderMultipleSizeOptionName,
            ),
        ).isFalse()

        assertThat(
            productVariationOptionNames.normalizesTo(
                "Color",
                "Color${productVariationOptionNames.bulkUploaderMultipleOptionSuffix}",
            ),
        ).isFalse()

        assertThat(
            productVariationOptionNames.normalizesTo(
                "Size|Prepack",
                productVariationOptionNames.bulkUploaderPrepackOptionName,
            ),
        ).isTrue()

        assertThat(
            productVariationOptionNames.normalizesTo(
                "Size|Multiple",
                productVariationOptionNames.bulkUploaderMultipleSizeOptionName,
            ),
        ).isTrue()

        assertThat(
            productVariationOptionNames.normalizesTo(
                "whitespce | Multiple",
                "whitespce${productVariationOptionNames.bulkUploaderMultipleOptionSuffix}",
            ),
        ).isTrue()

        assertThat(
            productVariationOptionNames.normalizesTo(
                "capITALs | MuLTiPLe",
                "capITALs${productVariationOptionNames.bulkUploaderMultipleOptionSuffix}",
            ),
        ).isTrue()

        assertThat(
            productVariationOptionNames.normalizesTo(
                "size | Prepack | Multiple",
                productVariationOptionNames.bulkUploaderPrepackMultiple,
            ),
        ).isTrue()

        // order matters for multiple and prepack
        assertThat(
            productVariationOptionNames.normalizesTo(
                "size | Multiple | Prepack",
                productVariationOptionNames.bulkUploaderPrepackMultiple,
            ),
        ).isFalse()
    }

    @Test
    fun `option names without the Multiple suffix are unchanged`() {
        assertThat(productVariationOptionNames.removeMultipleOptionNameSuffix("Size")).isEqualTo("Size")
        assertThat(productVariationOptionNames.removeMultipleOptionNameSuffix("color")).isEqualTo("color")
        // doesn't have the | character
        assertThat(
            productVariationOptionNames.removeMultipleOptionNameSuffix("size Multiple"),
        ).isEqualTo("size Multiple")

        assertThat(
            productVariationOptionNames.removeMultipleOptionNameSuffix("two words"),
        ).isEqualTo("two words")
    }

    @Test
    fun `option names with the Multiple suffix are changed`() {
        assertThat(productVariationOptionNames.removeMultipleOptionNameSuffix("Size|Multiple")).isEqualTo("Size")
        // whitespace is allowed
        assertThat(productVariationOptionNames.removeMultipleOptionNameSuffix("color | Multiple"))
            .isEqualTo("color")

        assertThat(
            productVariationOptionNames.removeMultipleOptionNameSuffix("two words |Multiple"),
        ).isEqualTo("two words")

        // unchanged because of the earlier | character, but without prepack
        assertThat(
            productVariationOptionNames.removeMultipleOptionNameSuffix("two |words |Multiple"),
        ).isEqualTo("two |words |Multiple")

        assertThat(
            productVariationOptionNames.removeMultipleOptionNameSuffix("size | prepack |Multiple"),
        ).isEqualTo("size|prepack")
    }

    @Test
    fun `some option names are reserved`() {
        assertThat(
            setOf("Size|Prepack", "Size| Multiple", "Anything|Multiple", "Anything|Prepack|Multiple"),
        ).allMatch { productVariationOptionNames.hasReservedName(ProductVariationMap.Entry(it, listOf())) }

        assertThat(
            setOf("Size", "Color", "Prepack", "Multiple", "|Multiple wrong"),
        ).allMatch { !productVariationOptionNames.hasReservedName(ProductVariationMap.Entry(it, listOf())) }
    }
}
