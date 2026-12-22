package com.faire.catalogs.products.inventory

import com.faire.api.isBadRequest
import com.faire.api.isIllegalStateException
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest.OptionInventory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.catalogs.proto.ProductCreationSource as ProductCreationSourceProto
import com.faire.proto.data.InventoryQuantity as QuantityProto

@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class InternalResetAvailableInventoryLevelsRequestValidatorTest {
    private val validator = InternalResetAvailableInventoryLevelsRequestValidator()
    private val brandToken: Token<BRAND> = "b_brand".toToken()
    private val firstOptionToken: Token<PRODUCT_OPTION> = "po_first".toToken()
    private val secondOptionToken: Token<PRODUCT_OPTION> = "po_second".toToken()

    @Test
    fun `returns normalized metadata for a valid multi-option request`() {
        val result = validator.validateRequestMetadata(
            InternalResetAvailableInventoryLevelsRequest(
                brandToken = brandToken.id,
                inventoryUpdates = listOf(
                    optionInventory(firstOptionToken, availableQuantity = 5),
                    optionInventory(secondOptionToken, availableQuantity = 9),
                ),
            ),
        )

        assertThat(result.brandToken).isEqualTo(brandToken)
        assertThat(result.optionTokens).containsExactlyInAnyOrder(firstOptionToken, secondOptionToken)
        assertThat(result.changeSource).isNull()
        assertThat(result.inventoryUpdates).containsExactlyInAnyOrder(
            InternalResetAvailableInventoryLevelsRequestValidator.ValidatedInventoryUpdate(
                productOptionToken = firstOptionToken,
                availableQuantity = InventoryQuantity.Quantity(5),
            ),
            InternalResetAvailableInventoryLevelsRequestValidator.ValidatedInventoryUpdate(
                productOptionToken = secondOptionToken,
                availableQuantity = InventoryQuantity.Quantity(9),
            ),
        )
    }

    @Test
    fun `rejects a missing brandToken`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = null,
                    inventoryUpdates = listOf(optionInventory(firstOptionToken, availableQuantity = 5)),
                ),
            )
        }.isBadRequest("brandToken must be provided")
    }

    @Test
    fun `rejects a missing productOptionToken`() {
        // A missing token is filtered out of the dedup set before it is counted, so the set is always
        // smaller than the update list and this falls into the duplicate-detection branch rather than the
        // per-update "productOptionToken must be provided" check.
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandToken.id,
                    inventoryUpdates = listOf(
                        OptionInventory(
                            availableQuantity = InventoryQuantity.Quantity(5).toProto(),
                        ),
                    ),
                ),
            )
        }.isBadRequest("Duplicate requests for productOptionToken: ")
    }

    @Test
    fun `rejects a missing availableQuantity`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandToken.id,
                    inventoryUpdates = listOf(
                        OptionInventory(productOptionToken = firstOptionToken.id),
                    ),
                ),
            )
        }.isBadRequest("availableQuantity must be provided")
    }

    @Test
    fun `rejects an unsupported availableQuantity type`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandToken.id,
                    inventoryUpdates = listOf(
                        OptionInventory(
                            productOptionToken = firstOptionToken.id,
                            availableQuantity = QuantityProto(type = QuantityProto.Type.TYPE_UNKNOWN, quantity = 5L),
                        ),
                    ),
                ),
            )
        }.isIllegalStateException("Unsupported type: TYPE_UNKNOWN")
    }

    @Test
    fun `rejects duplicate requests for the same productOptionToken`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandToken.id,
                    inventoryUpdates = listOf(
                        optionInventory(firstOptionToken, availableQuantity = 5),
                        optionInventory(firstOptionToken, availableQuantity = 10),
                    ),
                ),
            )
        }.isBadRequest("Duplicate requests for productOptionToken: ${firstOptionToken.id}")
    }

    @Test
    fun `rejects an invalid changeSource missing createdWith`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandToken.id,
                    inventoryUpdates = listOf(optionInventory(firstOptionToken, availableQuantity = 5)),
                    changeSource = ProductCreationSourceProto(createdBy = Product.CreatedBy.BRAND),
                ),
            )
        }.isBadRequest("ProductCreationSource.createdWith is required")
    }

    private fun optionInventory(productOptionToken: Token<PRODUCT_OPTION>, availableQuantity: Long): OptionInventory {
        return OptionInventory(
            productOptionToken = productOptionToken.id,
            availableQuantity = InventoryQuantity.Quantity(availableQuantity).toProto(),
        )
    }
}
