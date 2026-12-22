package com.faire.catalogs.products.inventory

import com.faire.api.isBadRequest
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.proto.data.InventoryAdjustment.Adjustment as ProtoAdjustment

@TagProductArea(ProductArea.INVENTORY)
internal class AdjustInventoryUnitsRequestBuilderTest {
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val brandLocationToken = Token.generate<INVENTORY_LOCATION>()
    private val faireLocationToken = Token.generate<INVENTORY_LOCATION>()

    @Test
    fun `an unlocated adjustment keeps the option-level shape`() {
        val request = build(
            InventoryServiceClient.OptionAdjustment(
                productOptionToken = optionToken,
                onHandAdjustment = Adjustment(-1),
                committedAdjustment = Adjustment(+2),
            ),
        )

        assertThat(request.adjustments).containsExactlyEntriesOf(
            mapOf(
                optionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                    onHand = ProtoAdjustment(-1),
                    committed = ProtoAdjustment(+2),
                ),
            ),
        )
    }

    @Test
    fun `a move between two locations becomes one entry with a change per location`() {
        val request = build(
            committedAt(faireLocationToken, -2),
            committedAt(brandLocationToken, +2),
        )

        assertThat(request.adjustments).containsExactlyEntriesOf(
            mapOf(
                optionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                    locationAdjustments = listOf(
                        AdjustInventoryUnitsRequest.LocationAdjustment(
                            inventoryLocationToken = faireLocationToken.id,
                            committed = ProtoAdjustment(-2),
                        ),
                        AdjustInventoryUnitsRequest.LocationAdjustment(
                            inventoryLocationToken = brandLocationToken.id,
                            committed = ProtoAdjustment(+2),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `several adjustments for one option must each name a location`() {
        assertThatThrownBy {
            build(
                committedAt(faireLocationToken, -2),
                InventoryServiceClient.OptionAdjustment(
                    productOptionToken = optionToken,
                    onHandAdjustment = null,
                    committedAdjustment = Adjustment(+2),
                ),
            )
        }.isBadRequest("Set a location on every adjustment for ${optionToken.id} when it has more than one")
    }

    private fun committedAt(
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        quantity: Long,
    ): InventoryServiceClient.OptionAdjustment = InventoryServiceClient.OptionAdjustment(
        productOptionToken = optionToken,
        onHandAdjustment = null,
        committedAdjustment = Adjustment(quantity),
        inventoryLocationToken = inventoryLocationToken,
    )

    private fun build(vararg adjustments: InventoryServiceClient.OptionAdjustment): AdjustInventoryUnitsRequest =
        AdjustInventoryUnitsRequestBuilder.build(
            idempotenceToken = "i_test",
            productToken = productToken,
            adjustments = adjustments.toList(),
            changeSource = null,
        )
}
