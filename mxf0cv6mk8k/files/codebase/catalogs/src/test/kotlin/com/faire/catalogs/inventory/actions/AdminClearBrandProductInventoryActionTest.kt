package com.faire.catalogs.inventory.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.inventory.api.InventoryAndStateUpdate
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.inventory.endpoint.AdminClearBrandProductInventoryAction
import com.faire.catalogs.proto.inventory.AdminClearBrandInventoryRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class AdminClearBrandProductInventoryActionTest {
    private val adminClearBrandProductInventoryAction = AdminClearBrandProductInventoryAction(
        productInventoryManager = FakeProductInventoryManager,
    )

    @Test
    fun `verify input verification for RPC call`() {
        val completeRequest = AdminClearBrandInventoryRequest(
            brandToken = "b_abc",
        )

        assertThatThrownBy {
            adminClearBrandProductInventoryAction.AdminClearBrandInventory(
                request = completeRequest.copy(brandToken = null),
            )
        }.isBadRequest("brandToken")

        assertThatThrownBy {
            adminClearBrandProductInventoryAction.AdminClearBrandInventory(
                request = completeRequest.copy(brandToken = ""),
            )
        }.isBadRequest(" is not a valid BRAND token")

        assertThatThrownBy {
            adminClearBrandProductInventoryAction.AdminClearBrandInventory(
                request = completeRequest.copy(brandToken = "p_abc"),
            )
        }.isBadRequest("p_abc is not a valid BRAND token")
    }

    private object FakeProductInventoryManager : ProductInventoryManager {
        override fun updateOnHandInventory(
            productToken: Token<PRODUCT>,
            quantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
            changeSource: ProductCreationSource?,
        ) {
            TODO("Not yet implemented")
        }

        override fun updateOnHandInventories(
            onHandUnitsByOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
            changeSource: ProductCreationSource?,
        ) {
            TODO("Not yet implemented")
        }

        override fun resetInStockInventoryToUntracked(brandToken: Token<BRAND>) {
            TODO("Not yet implemented")
        }

        override fun updateAvailableInventory(
            productToken: Token<PRODUCT>,
            quantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
            changeSource: ProductCreationSource?,
        ) {
            TODO("Not yet implemented")
        }

        override fun updateAvailableInventories(
            availableUnitsByOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
            changeSource: ProductCreationSource?,
        ) {
            TODO("Not yet implemented")
        }

        override fun updateAvailableInventoryAndStates(
            session: WriteSession,
            inventoryUpdates: List<InventoryAndStateUpdate>,
            changeSource: ProductCreationSource?,
        ) {
            TODO("Not yet implemented")
        }
    }
}
