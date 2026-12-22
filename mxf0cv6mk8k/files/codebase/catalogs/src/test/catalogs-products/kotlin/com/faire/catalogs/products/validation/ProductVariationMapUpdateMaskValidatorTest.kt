package com.faire.catalogs.products.validation

import com.faire.api.isBadRequest
import com.faire.catalogs.products.service.ProductVariationMapUpdateMaskValidator
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.product.EntryName
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.protobuf.faire.FieldMask
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val ENTRY_NAME = "Color"
private const val RENAMED_ENTRY_NAME = "Colour"
private const val OTHER_ENTRY_NAME = "Size"
private const val FIRST_VALUE = "Red"
private const val SECOND_VALUE = "Blue"
private const val ADDED_VALUE = "Green"
private const val SWATCH_IMAGE_TOKEN = "i_swatch"
private const val MASK_ERROR = "Cannot update variationMap without updating variations for all options"

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductVariationMapUpdateMaskValidatorTest {
    private val currentValuesByEntryName = mapOf(EntryName(ENTRY_NAME) to listOf(FIRST_VALUE, SECOND_VALUE))
    private val renamedVariationMap = variationMap(entry(RENAMED_ENTRY_NAME, FIRST_VALUE, SECOND_VALUE))

    @Test
    fun `no-op when variationMap is not in the product mask`() {
        assertThatCode {
            validate(
                productUpdateMask = productMask("options"),
                requestedVariationMap = renamedVariationMap,
                options = listOf(option(optionMask("prices"))),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects variationMap update when options are not in the product mask`() {
        assertThatThrownBy {
            validate(
                productUpdateMask = productMask("variationMap"),
                requestedVariationMap = renamedVariationMap,
                options = listOf(option(FieldMaskTree.allFields())),
            )
        }.isBadRequest(MASK_ERROR)
    }

    @Test
    fun `rejects variationMap update when a live option is missing the variations mask`() {
        assertThatThrownBy {
            validate(
                productUpdateMask = productMask("variationMap", "options"),
                requestedVariationMap = renamedVariationMap,
                options = listOf(
                    option(optionMask("variations")),
                    option(optionMask("prices")),
                ),
            )
        }.isBadRequest(MASK_ERROR)
    }

    @Test
    fun `allows variationMap update when no existing options are in the request`() {
        assertThatCode {
            validate(
                productUpdateMask = productMask("variationMap", "options"),
                requestedVariationMap = renamedVariationMap,
                options = listOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects variationMap update when a requested option uses a dummy mask`() {
        assertThatThrownBy {
            validate(
                productUpdateMask = productMask("variationMap", "options"),
                requestedVariationMap = renamedVariationMap,
                options = listOf(option(optionMask("nonExistentField"))),
            )
        }.isBadRequest(MASK_ERROR)
    }

    @Test
    fun `allows variationMap update when omitted options lack the variations mask`() {
        assertThatCode {
            validate(
                productUpdateMask = productMask("variationMap", "options"),
                requestedVariationMap = renamedVariationMap,
                options = listOf(
                    option(optionMask("variations"), token = "po_requested"),
                    option(optionMask("nonExistentField"), token = "po_omitted"),
                ),
                requestedExistingOptionTokens = setOf("po_requested".toToken<PRODUCT_OPTION>()),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects variationMap update when a requested existing option is missing the variations mask`() {
        assertThatThrownBy {
            validate(
                productUpdateMask = productMask("variationMap", "options"),
                requestedVariationMap = renamedVariationMap,
                options = listOf(option(optionMask("prices"), token = "po_requested")),
                requestedExistingOptionTokens = setOf("po_requested".toToken<PRODUCT_OPTION>()),
            )
        }.isBadRequest(MASK_ERROR)
    }

    @Test
    fun `allows variationMap update when every live option includes variations`() {
        assertThatCode {
            validate(
                productUpdateMask = productMask("variationMap", "options"),
                requestedVariationMap = renamedVariationMap,
                options = listOf(
                    option(optionMask("variations")),
                    option(optionMask("prices", "variations")),
                    option(
                        updateMask = optionMask("prices"),
                        state = DELETED,
                        lifecycleState = SOFT_DELETED,
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `allows variationMap update when option masks are all-fields`() {
        assertThatCode {
            validate(
                productUpdateMask = FieldMaskTree.allFields(),
                requestedVariationMap = renamedVariationMap,
                options = listOf(option(FieldMaskTree.allFields())),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `allows swatch image update without options when entry names and values are unchanged`() {
        assertThatCode {
            validate(
                productUpdateMask = productMask("variationMap", "images"),
                requestedVariationMap = variationMap(
                    ProductVariationMap.Entry(
                        name = ENTRY_NAME,
                        entryValues = listOf(
                            ProductVariationMap.Entry.Value(
                                value_ = FIRST_VALUE,
                                image = Image(token = SWATCH_IMAGE_TOKEN),
                            ),
                            ProductVariationMap.Entry.Value(value_ = SECOND_VALUE),
                        ),
                    ),
                ),
                options = listOf(option(optionMask("prices"))),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `allows unchanged variationMap sent with legacy values and differently cased entry name`() {
        assertThatCode {
            validate(
                productUpdateMask = productMask("variationMap"),
                requestedVariationMap = variationMap(
                    ProductVariationMap.Entry(
                        name = " ${ENTRY_NAME.lowercase()} ",
                        values = listOf(FIRST_VALUE, SECOND_VALUE),
                    ),
                ),
                options = listOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects variationMap update without options when a value is added`() {
        assertThatThrownBy {
            validate(
                productUpdateMask = productMask("variationMap"),
                requestedVariationMap = variationMap(entry(ENTRY_NAME, FIRST_VALUE, SECOND_VALUE, ADDED_VALUE)),
                options = listOf(),
            )
        }.isBadRequest(MASK_ERROR)
    }

    @Test
    fun `rejects variationMap update without options when a value changes casing`() {
        assertThatThrownBy {
            validate(
                productUpdateMask = productMask("variationMap"),
                requestedVariationMap = variationMap(entry(ENTRY_NAME, FIRST_VALUE.lowercase(), SECOND_VALUE)),
                options = listOf(),
            )
        }.isBadRequest(MASK_ERROR)
    }

    @Test
    fun `rejects variationMap update without options when an entry is added`() {
        assertThatThrownBy {
            validate(
                productUpdateMask = productMask("variationMap"),
                requestedVariationMap = variationMap(
                    entry(ENTRY_NAME, FIRST_VALUE, SECOND_VALUE),
                    entry(OTHER_ENTRY_NAME, FIRST_VALUE),
                ),
                options = listOf(),
            )
        }.isBadRequest(MASK_ERROR)
    }

    @Test
    fun `rejects variationMap update without options when entry names collide case-insensitively`() {
        assertThatThrownBy {
            validate(
                productUpdateMask = productMask("variationMap"),
                requestedVariationMap = variationMap(
                    entry(ENTRY_NAME, FIRST_VALUE, SECOND_VALUE),
                    entry(ENTRY_NAME.uppercase(), FIRST_VALUE, SECOND_VALUE),
                ),
                options = listOf(),
            )
        }.isBadRequest(MASK_ERROR)
    }

    @Test
    fun `rejects variationMap update without options when the requested map is missing`() {
        assertThatThrownBy {
            validate(
                productUpdateMask = productMask("variationMap"),
                requestedVariationMap = null,
                options = listOf(),
            )
        }.isBadRequest(MASK_ERROR)
    }

    private fun validate(
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
        requestedVariationMap: ProductVariationMap?,
        options: List<ValidatedProductOptionData>,
        requestedExistingOptionTokens: Set<Token<PRODUCT_OPTION>> = setOf(),
    ) {
        ProductVariationMapUpdateMaskValidator.validateForVariationMapUpdate(
            productUpdateMask = productUpdateMask,
            requestedVariationMap = requestedVariationMap,
            currentVariationValuesByEntryName = currentValuesByEntryName,
            options = options,
            requestedExistingOptionTokens = requestedExistingOptionTokens,
        )
    }

    private fun variationMap(vararg entries: ProductVariationMap.Entry): ProductVariationMap {
        return ProductVariationMap(entries = entries.toList())
    }

    private fun entry(name: String, vararg values: String): ProductVariationMap.Entry {
        return ProductVariationMap.Entry(
            name = name,
            entryValues = values.map { ProductVariationMap.Entry.Value(value_ = it) },
        )
    }

    private fun productMask(vararg paths: String): FieldMaskTree<BrandProductUpdate> {
        return FieldMaskTree.create(FieldMask(paths = paths.toList()))
    }

    private fun optionMask(vararg paths: String): FieldMaskTree<BrandProductOptionUpdate> {
        return FieldMaskTree.create(FieldMask(paths = paths.toList()))
    }

    private fun option(
        updateMask: FieldMaskTree<BrandProductOptionUpdate>,
        state: Product.State = FOR_SALE,
        lifecycleState: Product.LifecycleState = PUBLISHED,
        token: String? = null,
    ): ValidatedProductOptionData {
        return ValidatedProductOptionData(
            option = BrandProductOptionUpdate(
                token = token,
                state = state,
                lifecycleState = lifecycleState,
            ),
            prices = mapOf(),
            globalTradeItemNumber = null,
            updateMask = updateMask,
        )
    }
}
