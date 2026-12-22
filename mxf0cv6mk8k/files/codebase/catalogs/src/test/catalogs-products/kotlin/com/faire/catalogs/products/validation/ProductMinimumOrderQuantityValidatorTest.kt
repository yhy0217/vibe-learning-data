package com.faire.catalogs.products.validation

import com.faire.catalogs.products.validation.service.ProductMinimumOrderQuantityValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CASE_QUANTITY_NON_POSITIVE
import com.faire.product.exceptions.ProductValidationException.Type.MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER
import com.faire.product.exceptions.ProductValidationException.Type.OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING
import com.faire.product.exceptions.ProductValidationException.Type.OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

private val lifecycleStatesRequiringValidation = Product.LifecycleState.entries - DRAFT
private const val ZERO_UNIT_MULTIPLIER = 0L
private const val NEGATIVE_UNIT_MULTIPLIER = -1L

@TagProductArea(ProductArea.PREPACKS)
internal class ProductMinimumOrderQuantityValidatorTest {

    private val validator = ProductMinimumOrderQuantityValidator(NoopStringTranslator()).testProxy()

    // Test cases for validating against the lifecycle state
    @Test
    fun `empty result for a DRAFT product`() {
        // given - unitMultiplier is not set, but the product is in DRAFT state. This is allowed.
        val productUpdate = BrandProductUpdate(lifecycleState = DRAFT)

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `specific mask - empty result if lifecycleState is not set`() {
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("Product Name")
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `specific mask - empty result for a DRAFT product`() {
        // given - unitMultiplier is not set, but the product is in DRAFT state. This is allowed.
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(DRAFT)
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    // Test cases for case size validation

    @Test
    fun `error is returned if the case size is non-positive and the product is not DRAFT`() {
        // given
        setOf(ZERO_UNIT_MULTIPLIER, NEGATIVE_UNIT_MULTIPLIER).forEach { invalidUnitMultiplier ->
            assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
                val productUpdate = BrandProductUpdate(
                    unitMultiplier = invalidUnitMultiplier,
                    lifecycleState = lifecycleState,
                )

                // when
                val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

                // then
                assertThat(errors).singleElement().satisfies { error ->
                    assertThat(error.fieldName).isEqualTo("unitMultiplier")
                    assertThat(error.type).isEqualTo(CASE_QUANTITY_NON_POSITIVE)
                }
            }
        }
    }

    @Test
    fun `empty result if the case size is positive`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(unitMultiplier = 1, lifecycleState = lifecycleState)

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
        }
    }

    @Test
    fun `error is returned if the case size is not set`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(lifecycleState = lifecycleState)

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("unitMultiplier")
                assertThat(error.type).isEqualTo(CASE_QUANTITY_NON_POSITIVE)
            }
        }
    }

    @Test
    fun `specific mask - error is returned if the case size is negative and the product is not DRAFT`() {
        // given
        setOf(ZERO_UNIT_MULTIPLIER, NEGATIVE_UNIT_MULTIPLIER).forEach { invalidUnitMultiplier ->
            assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
                val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                    .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                    .addProperty(BrandProductUpdate::unitMultiplier).withValue(invalidUnitMultiplier)
                    .build()

                // when
                val errors = validator.validate(productUpdate, FieldMaskTree.create(updateMask))

                // then
                assertThat(errors).singleElement().satisfies { error ->
                    assertThat(error.fieldName).isEqualTo("unitMultiplier")
                    assertThat(error.type).isEqualTo(CASE_QUANTITY_NON_POSITIVE)
                }
            }
        }
    }

    @Test
    fun `specific mask - empty result if the case size is positive`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
                .build()

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
        }
    }

    // Test cases for open sizing validation

    @Test
    fun `empty result if open sizing is set on DRAFT product without size variation`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = DRAFT,
            perStyleMinOrderQuantity = 5,
            unitMultiplier = 1L,
            variationMap = ProductVariationMap(),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `specific mask - empty result if open sizing is set on DRAFT product without size variation`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(DRAFT)
            .addProperty(BrandProductUpdate::perStyleMinOrderQuantity).withValue(5)
            .addProperty(BrandProductUpdate::variationMap).withValue(ProductVariationMap())
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `error is returned if open sizing is set but the product doesn't have size variation`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                perStyleMinOrderQuantity = 5,
                unitMultiplier = 1L,
                variationMap = ProductVariationMap(),
            )

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
                assertThat(error.type).isEqualTo(OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS)
            }
        }

        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                perStyleMinOrderQuantity = 5,
                unitMultiplier = 1L,
                variationMap = ProductVariationMap(
                    entries = listOf(
                        ProductVariationMap.Entry(
                            type = ProductVariationType.COLOR,
                            values = listOf("Red", "Blue", "Green"),
                        ),
                    ),
                ),
            )

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
                assertThat(error.type).isEqualTo(OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS)
            }
        }
    }

    @Test
    fun `specific mask - error is returned if open sizing is set but the product doesn't have size variation`() {
        // given - Product doesn't contain any variations
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::perStyleMinOrderQuantity).withValue(5)
                .addProperty(BrandProductUpdate::variationMap).withValue(ProductVariationMap())
                .build()

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.create(updateMask))

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
                assertThat(error.type)
                    .isEqualTo(OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS)
            }
        }

        // given - Product contains a Color variation, but not a Size variation
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                perStyleMinOrderQuantity = 5,
                unitMultiplier = 1L,
                variationMap = ProductVariationMap(
                    entries = listOf(
                        ProductVariationMap.Entry(
                            type = ProductVariationType.COLOR,
                            values = listOf("Red", "Blue", "Green"),
                        ),
                    ),
                ),
            )

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
                assertThat(error.type)
                    .isEqualTo(OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS)
            }
        }
    }

    @Test
    fun `empty result if open sizing is set and the product has size variation`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                perStyleMinOrderQuantity = 5,
                unitMultiplier = 1L,
                variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
            )

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
        }
    }

    @Test
    fun `specific mask - empty result if open sizing is set and the product has size variation`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::perStyleMinOrderQuantity).withValue(5)
                .addProperty(BrandProductUpdate::variationMap).withValue(
                    value = ProductVariationMap(entries = listOf(getSizeVariant())),
                )
                .build()

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
        }
    }

    @Disabled("Code currently assumes a non-null variationMap is always present when open sizing is set")
    @Test
    fun `error is returned if open sizing is set but variationMap is null`() {
        val productUpdate = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            perStyleMinOrderQuantity = 5,
            unitMultiplier = 1L,
        )

        // when
        val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

        // then
        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
            assertThat(error.type).isEqualTo(OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS)
        }
    }

    @Test
    fun `error is returned if perStyleMinOrderQuantity is negative`() {
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                perStyleMinOrderQuantity = -1,
                unitMultiplier = 1L,
                variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
            )

            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
                assertThat(error.type).isEqualTo(ProductValidationException.Type.MIN_ORDER_QTY_CANNOT_BE_NEGATIVE)
            }
        }
    }

    @Test
    fun `specific mask - error is returned if perStyleMinOrderQuantity is negative`() {
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::perStyleMinOrderQuantity).withValue(-1)
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(1L)
                .addProperty(BrandProductUpdate::variationMap).withValue(
                    value = ProductVariationMap(entries = listOf(getSizeVariant())),
                )
                .build()

            val errors = validator.validate(productUpdate, FieldMaskTree.create(updateMask))

            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
                assertThat(error.type).isEqualTo(ProductValidationException.Type.MIN_ORDER_QTY_CANNOT_BE_NEGATIVE)
            }
        }
    }

    @Test
    fun `specific mask - no error when perStyleMinOrderQuantity is negative but not in update mask`() {
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(1L)
                .build()

            val productUpdateWithNegativeValue = productUpdate.copy(perStyleMinOrderQuantity = -1)

            val errors = validator.validate(productUpdateWithNegativeValue, FieldMaskTree.create(updateMask))

            assertThat(errors).isEmpty()
        }
    }

    @Test
    fun `empty result if perStyleMinOrderQuantity is zero`() {
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                perStyleMinOrderQuantity = 0,
                unitMultiplier = 1L,
                variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
            )

            assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
        }
    }

    @Test
    fun `specific mask - empty result if perStyleMinOrderQuantity is zero`() {
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::perStyleMinOrderQuantity).withValue(0)
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(1L)
                .addProperty(BrandProductUpdate::variationMap).withValue(
                    value = ProductVariationMap(entries = listOf(getSizeVariant())),
                )
                .build()

            assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
        }
    }

    @Test
    fun `empty result if perStyleMinOrderQuantity is negative for DRAFT product`() {
        val productUpdate = BrandProductUpdate(
            lifecycleState = DRAFT,
            perStyleMinOrderQuantity = -1,
            unitMultiplier = 1L,
            variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
        )

        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `specific mask - empty result if perStyleMinOrderQuantity is negative for DRAFT product`() {
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(DRAFT)
            .addProperty(BrandProductUpdate::perStyleMinOrderQuantity).withValue(-1)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(1L)
            .addProperty(BrandProductUpdate::variationMap).withValue(
                value = ProductVariationMap(entries = listOf(getSizeVariant())),
            )
            .build()

        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    // Tests for conflicting selling methods

    @Test
    fun `error is returned if both open sizing and selling by cases are set`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                perStyleMinOrderQuantity = 5,
                unitMultiplier = 2L,
                variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
            )

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
                assertThat(error.type).isEqualTo(OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING)
            }
        }
    }

    @Test
    fun `empty result if both open sizing and selling by cases are set for a DRAFT product`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = DRAFT,
            perStyleMinOrderQuantity = 5,
            unitMultiplier = 2L,
            variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `error is returned if both open sizing and minOrderQuantity are set`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                perStyleMinOrderQuantity = 5,
                minOrderQuantity = 1,
                unitMultiplier = 1,
                variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
            )

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
                assertThat(error.type).isEqualTo(OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING)
            }
        }
    }

    @Test
    fun `empty result if both open sizing and minOrderQuantity are set for a DRAFT product`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = DRAFT,
            perStyleMinOrderQuantity = 5,
            minOrderQuantity = 1,
            unitMultiplier = 1,
            variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `specific mask - error is returned if open sizing or selling by cases are set along with per-style MOQ`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::perStyleMinOrderQuantity).withValue(5)
                .addProperty(BrandProductUpdate::variationMap).withValue(
                    value = ProductVariationMap(entries = listOf(getSizeVariant())),
                )
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(2)
                .addProperty(BrandProductUpdate::minOrderQuantity).withValue(2)
                .build()

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.create(updateMask))

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("perStyleMinOrderQuantity")
                assertThat(error.type)
                    .isEqualTo(OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING)
            }
        }
    }

    @Test
    fun `specific mask - empty result if open sizing or selling by cases are set along with per-style MOQ for a DRAFT product`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(DRAFT)
            .addProperty(BrandProductUpdate::perStyleMinOrderQuantity).withValue(5)
            .addProperty(BrandProductUpdate::variationMap).withValue(
                value = ProductVariationMap(entries = listOf(getSizeVariant())),
            )
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(2)
            .addProperty(BrandProductUpdate::minOrderQuantity).withValue(2)
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    // Tests for minOrderQuantity(MOQ) validations

    @Test
    fun `error is returned if the minOrderQuantity is not a multiple of the unit multiplier`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                minOrderQuantity = 3,
                unitMultiplier = 2,
                variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
            )

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("minOrderQuantity")
                assertThat(error.type).isEqualTo(MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER)
            }
        }
    }

    @Test
    fun `specific mask - error is returned if the minOrderQuantity is not a multiple of the unit multiplier`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::minOrderQuantity).withValue(3)
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(2)
                .build()

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.create(updateMask))

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("minOrderQuantity")
                assertThat(error.type)
                    .isEqualTo(MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER)
            }
        }
    }

    @Test
    fun `empty result if the minOrderQuantity is not a multiple of the unit multiplier for a DRAFT product`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = DRAFT,
            minOrderQuantity = 3,
            unitMultiplier = 2,
            variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `specific mask - empty result if the minOrderQuantity is not a multiple of the unit multiplier for a DRAFT product`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(DRAFT)
            .addProperty(BrandProductUpdate::minOrderQuantity).withValue(3)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(2)
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `empty result if the minOrderQuantity is a multiple of the unit multiplier`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                minOrderQuantity = 4,
                unitMultiplier = 2,
                variationMap = ProductVariationMap(entries = listOf(getSizeVariant())),
            )

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
        }
    }

    @Test
    fun `specific mask - empty result if the minOrderQuantity is a multiple of the unit multiplier`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::minOrderQuantity).withValue(4)
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(2)
                .build()

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
        }
    }

    @Test
    fun `error is returned if the minOrderQuantity is negative`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                minOrderQuantity = -1,
                unitMultiplier = 1,
                variationMap = ProductVariationMap(),
            )

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("minOrderQuantity")
                assertThat(error.type).isEqualTo(ProductValidationException.Type.MIN_ORDER_QTY_CANNOT_BE_NEGATIVE)
            }
        }
    }

    @Test
    fun `specific mask - error is returned if the minOrderQuantity is negative`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::minOrderQuantity).withValue(-1)
                /*
                 * Need to set unitMultiplier because the validation logic first checks if the minOrderQuantity is a
                 * multiple of the unitMultiplier before validating whether it is negative.
                 */
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
                .build()

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.create(updateMask))

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("minOrderQuantity")
                assertThat(error.type).isEqualTo(ProductValidationException.Type.MIN_ORDER_QTY_CANNOT_BE_NEGATIVE)
            }
        }
    }

    @Test
    fun `empty result if the minOrderQuantity is zero`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                minOrderQuantity = 0,
                unitMultiplier = 1,
                variationMap = ProductVariationMap(),
            )

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
        }
    }

    @Test
    fun `specific mask - empty result if the minOrderQuantity is zero`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::minOrderQuantity).withValue(0)
                /*
                 * Need to set unitMultiplier because the validation logic first checks if the minOrderQuantity is a
                 * multiple of the unitMultiplier before validating whether it is negative.
                 */
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
                .build()

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
        }
    }

    @Test
    fun `empty result if the minOrderQuantity is positive and less than or equal to INT MAX`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                minOrderQuantity = 1,
                unitMultiplier = 1,
                variationMap = ProductVariationMap(),
            )

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
        }

        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                minOrderQuantity = Int.MAX_VALUE.toLong(),
                unitMultiplier = 1,
                variationMap = ProductVariationMap(),
            )

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
        }
    }

    @Test
    fun `specific mask - empty result if the minOrderQuantity is positive and less than or equal to INT MAX`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::minOrderQuantity).withValue(5)
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
                .build()

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
        }

        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::minOrderQuantity).withValue(Int.MAX_VALUE.toLong())
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
                .build()

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
        }
    }

    @Test
    fun `empty result if the minOrderQuantity is negative for a DRAFT product`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = DRAFT,
            minOrderQuantity = -1,
            unitMultiplier = 1,
            variationMap = ProductVariationMap(),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `specific mask - empty result if the minOrderQuantity is negative for a DRAFT product`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(DRAFT)
            .addProperty(BrandProductUpdate::minOrderQuantity).withValue(-1)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `error is returned if the minOrderQuantity is too large`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                minOrderQuantity = Long.MAX_VALUE,
                unitMultiplier = 1,
                variationMap = ProductVariationMap(),
            )

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("minOrderQuantity")
                assertThat(error.type).isEqualTo(ProductValidationException.Type.MIN_ORDER_QTY_TOO_LARGE)
            }
        }
    }

    @Test
    fun `specific mask - error is returned if the minOrderQuantity is too large`() {
        // given
        assertThat(lifecycleStatesRequiringValidation).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::minOrderQuantity).withValue(Long.MAX_VALUE)
                .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
                .build()

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.create(updateMask))

            // then
            assertThat(errors).singleElement().satisfies { error ->
                assertThat(error.fieldName).isEqualTo("minOrderQuantity")
                assertThat(error.type).isEqualTo(ProductValidationException.Type.MIN_ORDER_QTY_TOO_LARGE)
            }
        }
    }

    @Test
    fun `empty result if the minOrderQuantity is too large for a DRAFT product`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = DRAFT,
            minOrderQuantity = Long.MAX_VALUE,
            unitMultiplier = 1,
            variationMap = ProductVariationMap(),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `specific mask - empty result if the minOrderQuantity is too large for a DRAFT product`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(DRAFT)
            .addProperty(BrandProductUpdate::minOrderQuantity).withValue(Long.MAX_VALUE)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    private fun getSizeVariant(): ProductVariationMap.Entry {
        return ProductVariationMap.Entry(type = ProductVariationType.SIZE, values = listOf("S", "M", "L"))
    }
}
