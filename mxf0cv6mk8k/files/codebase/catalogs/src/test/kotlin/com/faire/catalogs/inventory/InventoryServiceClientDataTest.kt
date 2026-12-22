package com.faire.catalogs.inventory

import com.faire.api.common.toValidatedToken
import com.faire.api.isBadRequest
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class InventoryServiceClientDataTest {

    private val productOptionToken = "po_abcde".toValidatedToken<PRODUCT_OPTION>()

    @Test
    fun `invalid OptionAdjustment throws`() {
        assertThatThrownBy {
            OptionAdjustment(
                productOptionToken = productOptionToken,
                onHandAdjustment = null,
                committedAdjustment = null,
            )
        }.isBadRequest("Must specify at least onHand or committed for $productOptionToken")
    }

    @Test
    fun `invalid OptionQuantity throws`() {
        assertThatThrownBy {
            OptionQuantity(
                productOptionToken = productOptionToken,
                onHandQuantity = null,
                committedQuantity = null,
            )
        }.isBadRequest("Must specify at least onHand or committed for $productOptionToken")
    }
}
