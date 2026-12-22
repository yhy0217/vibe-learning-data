package com.faire.catalogs.products.inventory

import com.faire.api.isBadRequest
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest.OptionInventory
import com.faire.common.Token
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
internal class InternalResetOnHandInventoryLevelsRequestValidatorTest {
    private val validator = InternalResetOnHandInventoryLevelsRequestValidator()
    private val firstOptionToken: Token<PRODUCT_OPTION> = "po_first".toToken()
    private val secondOptionToken: Token<PRODUCT_OPTION> = "po_second".toToken()

    @Test
    fun `returns normalized metadata for a valid multi-option request`() {
        val result = validator.validateRequestMetadata(
            InternalResetOnHandInventoryLevelsRequest(
                idempotenceToken = "i_valid",
                inventoryUpdates = listOf(
                    optionInventory(firstOptionToken, onHand = 7),
                    OptionInventory(
                        productOptionToken = secondOptionToken.id,
                        onHand = InventoryQuantity.Quantity(9).toProto(),
                        committed = InventoryQuantity.Quantity(4).toProto(),
                    ),
                ),
            ),
        )

        assertThat(result.idempotenceToken).isEqualTo("i_valid")
        assertThat(result.optionTokens).containsExactlyInAnyOrder(firstOptionToken, secondOptionToken)
        assertThat(result.changeSource).isNull()
        assertThat(result.quantities).containsExactlyInAnyOrder(
            InventoryServiceClient.OptionQuantity(
                productOptionToken = firstOptionToken,
                onHandQuantity = InventoryQuantity.Quantity(7),
                committedQuantity = null,
            ),
            InventoryServiceClient.OptionQuantity(
                productOptionToken = secondOptionToken,
                onHandQuantity = InventoryQuantity.Quantity(9),
                committedQuantity = InventoryQuantity.Quantity(4),
            ),
        )
    }

    @Test
    fun `rejects a blank idempotenceToken`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "",
                    inventoryUpdates = listOf(optionInventory(firstOptionToken, onHand = 7)),
                ),
            )
        }.isBadRequest("idempotenceToken")
    }

    @Test
    fun `rejects an empty batch`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_empty",
                    inventoryUpdates = listOf(),
                ),
            )
        }.isBadRequest("inventoryUpdates must not be empty")
    }

    @Test
    fun `rejects a missing productOptionToken`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_missing_token",
                    inventoryUpdates = listOf(
                        optionInventory(firstOptionToken, onHand = 7),
                        OptionInventory(),
                    ),
                ),
            )
        }.isBadRequest("productOptionToken must be provided")
    }

    @Test
    fun `rejects duplicate requests for the same productOptionToken`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_duplicate",
                    inventoryUpdates = listOf(
                        optionInventory(firstOptionToken, onHand = 7),
                        optionInventory(firstOptionToken, onHand = 11),
                    ),
                ),
            )
        }.isBadRequest("Duplicate requests for productOptionToken: ${firstOptionToken.id}")
    }

    @Test
    fun `reports a missing productOptionToken rather than a phantom duplicate`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_missing_before_duplicate",
                    inventoryUpdates = listOf(
                        optionInventory(firstOptionToken, onHand = 7),
                        OptionInventory(),
                    ),
                ),
            )
        }.isBadRequest("productOptionToken must be provided")
    }

    @Test
    fun `rejects an update specifying neither onHand nor committed`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_no_quantities",
                    inventoryUpdates = listOf(OptionInventory(productOptionToken = firstOptionToken.id)),
                ),
            )
        }.isBadRequest("Must specify at least onHand or committed for $firstOptionToken")
    }

    @Test
    fun `rejects an untracked committed quantity`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_untracked_committed",
                    inventoryUpdates = listOf(
                        OptionInventory(
                            productOptionToken = firstOptionToken.id,
                            committed = QuantityProto(type = QuantityProto.Type.UNTRACKED),
                        ),
                    ),
                ),
            )
        }.isBadRequest(
            "inventoryUpdates[${firstOptionToken.id}].committed must be a [InventoryQuantity.Quantity] if present",
        )
    }

    @Test
    fun `treats an untracked onHand quantity as valid`() {
        val result = validator.validateRequestMetadata(
            InternalResetOnHandInventoryLevelsRequest(
                idempotenceToken = "i_untracked_onhand",
                inventoryUpdates = listOf(
                    OptionInventory(
                        productOptionToken = firstOptionToken.id,
                        onHand = InventoryQuantity.Untracked.toProto(),
                    ),
                ),
            ),
        )

        assertThat(result.quantities).containsExactly(
            InventoryServiceClient.OptionQuantity(
                productOptionToken = firstOptionToken,
                onHandQuantity = InventoryQuantity.Untracked,
                committedQuantity = null,
            ),
        )
    }

    @Test
    fun `rejects an invalid changeSource missing createdWith`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_bad_change_source",
                    inventoryUpdates = listOf(optionInventory(firstOptionToken, onHand = 7)),
                    changeSource = ProductCreationSourceProto(createdBy = Product.CreatedBy.BRAND),
                ),
            )
        }.isBadRequest("ProductCreationSource.createdWith is required")
    }

    private fun optionInventory(productOptionToken: Token<PRODUCT_OPTION>, onHand: Long): OptionInventory {
        return OptionInventory(
            productOptionToken = productOptionToken.id,
            onHand = InventoryQuantity.Quantity(onHand).toProto(),
        )
    }
}
