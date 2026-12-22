package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariationMap.Entry.VariationDisplayType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiProductVariationDisplayTypeTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: String
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandToken = brand.token.id
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `product with variation display type dropdown when some but not all options is shorter than 11 characters`() {
        val product = productBuilderProvider.get()
            .addVariations(
                "Size",
                "variation01",
                "variation02",
                "variation03",
                "variation04",
                "var",
            )
            .build(brand)

        checkVariationDisplayType(brandUser, product, VariationDisplayType.DROPDOWN)
    }

    @Test
    fun `product with variation display type dropdown when number of options is greater than 5`() {
        val product = productBuilderProvider.get()
            .addVariations(
                "Size",
                "variation01",
                "variation02",
                "variation03",
                "variation04",
                "variation05",
                "variation06",
            )
            .build(brand)

        checkVariationDisplayType(brandUser, product, VariationDisplayType.DROPDOWN)
    }

    @Test
    fun `product with variation display type dropdown`() {
        val product = productBuilderProvider.get()
            .addVariations(
                "Size",
                "variation01",
                "variation02",
                "variation03",
                "variation04",
                "variation05",
            )
            .build(brand)

        checkVariationDisplayType(brandUser, product, VariationDisplayType.DROPDOWN)
    }

    @Test
    fun `product with variation display type short`() {
        val product = productBuilderProvider.get()
            .addVariations(
                "Size",
                "variation1",
                "variation2",
                "variation3",
                "variation4",
                "variation5",
                "variation6",
            )
            .build(brand)

        checkVariationDisplayType(brandUser, product, VariationDisplayType.SHORT)
    }

    @Test
    fun `product with multiple variations with image associated with each variation has variation display type swatch`() {
        val colorVariationValueList = listOf(
            "variation1",
            "variation2",
            "variation3",
            "variation4",
            "variation5",
            "variation6",
        )
        val product = productBuilderProvider.get()
            .addVariations(
                brandCode = "",
                variations = linkedMapOf("Color" to colorVariationValueList),
            )
            .build(brand)
        for (value in colorVariationValueList) {
            brandUser.addImageToColorVariationValue(
                productToken = product.token!!,
                colorValue = value,
                image = brandUser.uploadImage(),
            )
        }

        checkVariationDisplayType(brandUser, product, VariationDisplayType.SWATCH)
    }

    @Test
    fun `product with single variation without image has variation display type single`() {
        val product = productBuilderProvider.get()
            .addVariations(
                brandCode = "",
                variations = linkedMapOf(
                    "Color" to listOf("variation123"),
                ),
            )
            .build(brand)

        checkVariationDisplayType(brandUser, product, VariationDisplayType.SINGLE)
    }

    @Test
    fun `product with single variation with image has variation display type swatch`() {
        val product = productBuilderProvider.get()
            .addVariations(
                brandCode = "",
                variations = linkedMapOf(
                    "Color" to listOf("variation123"),
                ),
            )
            .build(brand)
        brandUser.addImageToColorVariationValue(
            productToken = product.token!!,
            colorValue = "variation123",
            image = brandUser.uploadImage(),
        )

        checkVariationDisplayType(brandUser, product, VariationDisplayType.SWATCH)
    }

    private fun checkVariationDisplayType(
        brandUserTester: BrandUserTester,
        product: Product,
        variationDisplayType: VariationDisplayType,
    ) {
        val response = brandUserTester.getProductResponse(product.token!!)
        val displayType = response.product!!.variationMap?.entries?.single()?.variationDisplayType
        assertThat(displayType).isEqualTo(variationDisplayType)
    }
}
