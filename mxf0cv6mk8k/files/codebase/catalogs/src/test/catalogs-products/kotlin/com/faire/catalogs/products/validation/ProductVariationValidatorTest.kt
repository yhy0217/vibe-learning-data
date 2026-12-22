package com.faire.catalogs.products.validation

import com.faire.api.isBadRequest
import com.faire.catalogs.products.service.ProductVariationValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.BLANK_VARIATION_NAME
import com.faire.product.exceptions.ProductValidationException.Type.DUPLICATE_CASE_INSENSITIVE_VARIATIONS_NAME
import com.faire.product.exceptions.ProductValidationException.Type.DUPLICATE_OPTIONS_FOR_A_VARIATION
import com.faire.product.exceptions.ProductValidationException.Type.MULTIPLE_OPTIONS_NEED_VARIATIONS
import com.faire.product.exceptions.ProductValidationException.Type.PRODUCT_NEEDS_AT_LEAST_ONE_OPTION
import com.faire.product.exceptions.ProductValidationException.Type.VARIATION_MAP_MISSING
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.proto.data.Product.State.DELETED as DELETED1

@TagProductArea(ProductArea.PRODUCTS)
internal class ProductVariationValidatorTest {
    private val stringTranslator = NoopStringTranslator()
    private val validator = ProductVariationValidator(stringTranslator).testProxy()

    @Test
    fun `empty result if variations are not being updated`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("new name")
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `empty result if product state is DELETED`() {
        // given
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::variationMap).withValue(ProductVariationMap())
            .addProperty(BrandProductUpdate::state).withValue(DELETED1)
            .build()
        val productUpdate = BrandProductUpdate(
            state = DELETED1,
            variationMap = ProductVariationMap(),
        )

        // then
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `empty result if product lifecycle state is SOFT_DELETED`() {
        // given
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::variationMap).withValue(ProductVariationMap())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(Product.LifecycleState.SOFT_DELETED)
            .build()
        val productUpdate = BrandProductUpdate(
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
            variationMap = ProductVariationMap(),
        )

        // then
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `error is returned if variationMap is null`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            variationMap = null,
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).singleElement().satisfies { error ->
            assertThat(error.type).isEqualTo(VARIATION_MAP_MISSING)
            assertThat(error.debugMessage).isEqualTo("product.validation.variation_map_is_missing")
        }
    }

    @Test
    fun `error is returned if variationMap contains duplicate case-insensitive entry names`() {
        // given
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Color"),
                ProductVariationMap.Entry(name = "color"),
            ),
        )

        // then
        assertValidationException(variationMap = variationMap, options = listOf()) { error ->
            assertThat(error.type).isEqualTo(DUPLICATE_CASE_INSENSITIVE_VARIATIONS_NAME)
            assertThat(error.debugMessage)
                .isEqualTo("product.validation.variation_with_duplicate_case_insensitive_name:[Color, color]")
        }
    }

    @Test
    fun `error is returned if variationMap contains blank entry names`() {
        // given
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Color"),
                ProductVariationMap.Entry(name = ""),
            ),
        )

        // then
        assertValidationException(variationMap = variationMap, options = listOf()) { error ->
            assertThat(error.type).isEqualTo(BLANK_VARIATION_NAME)
            assertThat(error.debugMessage).isEqualTo("product.validation.variation_name_is_blank")
        }
    }

    @Test
    fun `error is returned if the variationMap is empty and the product has no non-deleted option`() {
        // given
        val options = listOf(
            BrandProductOptionUpdate(
                state = DELETED,
                lifecycleState = SOFT_DELETED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                ),
            ),
            BrandProductOptionUpdate(
                state = DELETED,
                lifecycleState = SOFT_DELETED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Blue"),
                ),
            ),
        )

        // then
        assertValidationException(variationMap = ProductVariationMap(), options = options) { error ->
            assertThat(error.type).isEqualTo(PRODUCT_NEEDS_AT_LEAST_ONE_OPTION)
            assertThat(error.debugMessage).isEqualTo("product.validation.product_no_options")
        }
    }

    @Test
    fun `error is returned if the variationMap is empty and the product has non-deleted options`() {
        // given
        val options = listOf(
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                ),
            ),
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Blue"),
                ),
            ),
        )

        // then
        assertValidationException(variationMap = ProductVariationMap(), options = options) { error ->
            assertThat(error.type).isEqualTo(MULTIPLE_OPTIONS_NEED_VARIATIONS)
            assertThat(error.debugMessage).isEqualTo("product.validation.multiple_product_options_need_variations")
        }
    }

    @Test
    fun `error is returned if duplicate non-deleted options are present for a variation`() {
        // given - there are 2 options, but both of them contain the same variation
        var options = listOf(
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                ),
            ),
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                ),
            ),
        )
        var variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Color", values = listOf("Red", "Blue")),
            ),
        )

        // then
        assertValidationException(variationMap, options) { error ->
            assertThat(error.type).isEqualTo(DUPLICATE_OPTIONS_FOR_A_VARIATION)
            assertThat(error.debugMessage).isEqualTo("product.validation.duplicate_options_for_a_variation:[Color:Red]")
        }

        // given - validate with 2 variants
        options = listOf(
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                    ProductVariation(name = "Size", value_ = "S"),
                ),
            ),
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                    ProductVariation(name = "Size", value_ = "S"),
                ),
            ),
        )
        variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Color", values = listOf("Red", "Blue")),
                ProductVariationMap.Entry(name = "Size", values = listOf("S", "M")),
            ),
        )

        // then
        assertValidationException(variationMap, options) { error ->
            assertThat(error.type).isEqualTo(DUPLICATE_OPTIONS_FOR_A_VARIATION)
            assertThat(error.debugMessage)
                .isEqualTo("product.validation.duplicate_options_for_a_variation:[Color:Red,Size:S]")
        }
    }

    @Test
    fun `badRequest is thrown if options don't contain all variants`() {
        // given - variationMap contains both Color and Size variants
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Color", values = listOf("Red", "Blue")),
                ProductVariationMap.Entry(name = "Size", values = listOf("S", "M")),
            ),
        )

        // one of the options only contain the Color variant
        val options = listOf(
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                ),
            ),
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                    ProductVariation(name = "Size", value_ = "S"),
                ),
            ),
        )

        // then
        assertBadRequest(variationMap, options) {
            "Test has invalid variation structure for option [color:red]!\n" +
                "It requires a variation for each of: [color, size]"
        }
    }

    @Test
    fun `badRequest is thrown if options contain invalid variant values`() {
        // given - variationMap contains both Color and Size variants
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Color", values = listOf("Red", "Blue")),
                ProductVariationMap.Entry(name = "Size", values = listOf("S", "M")),
            ),
        )

        // one of the options contains an invalid variant - option1 contains Size: L
        val options = listOf(
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                    ProductVariation(name = "Size", value_ = "L"),
                ),
            ),
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                    ProductVariation(name = "Size", value_ = "S"),
                ),
            ),
        )

        // then
        assertBadRequest(variationMap, options) {
            "Test has invalid variation structure for option [color:red,size:l]!\n" +
                "size:l is not one of the values for size.\n" +
                "Possible value are: [s, m]"
        }
    }

    @Test
    fun `empty result if non-deleted options contain all variants and with valid values`() {
        // given - variationMap contains both Color and Size variants
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Color", values = listOf("Red", "Blue")),
                ProductVariationMap.Entry(name = "Size", values = listOf("S", "M")),
            ),
        )

        // all options contain all variants
        val options = listOf(
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                    ProductVariation(name = "Size", value_ = "S"),
                ),
            ),
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red"),
                    ProductVariation(name = "Size", value_ = "M"),
                ),
            ),
        )
        val productUpdate = BrandProductUpdate(
            name = "Test",
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            variationMap = variationMap,
            options = options,
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `variation names and values are trimmed`() {
        // given - variationMap contains both Color and Size variants
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Color", values = listOf("Red", "Blue")),
                ProductVariationMap.Entry(name = "Size", values = listOf("S", "M")),
            ),
        )

        // all options contain all variants, but with extra spaces in variations
        val options = listOf(
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = " Color", value_ = "Red"),
                    ProductVariation(name = "Size", value_ = " S"),
                ),
            ),
            BrandProductOptionUpdate(
                state = FOR_SALE,
                lifecycleState = PUBLISHED,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = " Red"),
                    ProductVariation(name = " Size", value_ = "M"),
                ),
            ),
        )
        val productUpdate = BrandProductUpdate(
            name = "Test",
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            variationMap = variationMap,
            options = options,
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    private fun assertValidationException(
        variationMap: ProductVariationMap,
        options: List<BrandProductOptionUpdate>,
        exceptionAsserter: (ProductValidationException) -> Unit,
    ) {
        val productUpdate = BrandProductUpdate(
            name = "Test",
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            variationMap = variationMap,
            options = options,
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("Test")
            .addProperty(BrandProductUpdate::variationMap).withValue(variationMap)
            .addProperty(BrandProductUpdate::options).withValue(options)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::state).withValue(FOR_SALE)
            .build()

        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields()))
            .singleElement()
            .satisfies(exceptionAsserter)
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask)))
            .singleElement()
            .satisfies(exceptionAsserter)
    }

    private fun assertBadRequest(
        variationMap: ProductVariationMap,
        options: List<BrandProductOptionUpdate>,
        errorMessageProvider: () -> String,
    ) {
        val productUpdate = BrandProductUpdate(
            name = "Test",
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            variationMap = variationMap,
            options = options,
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("Test")
            .addProperty(BrandProductUpdate::variationMap).withValue(variationMap)
            .addProperty(BrandProductUpdate::options).withValue(options)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::state).withValue(FOR_SALE)
            .build()

        assertThatThrownBy {
            validator.validate(productUpdate, FieldMaskTree.allFields())
        }.isBadRequest(errorMessageProvider())
        assertThatThrownBy {
            validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))
        }.isBadRequest(errorMessageProvider())
    }
}
