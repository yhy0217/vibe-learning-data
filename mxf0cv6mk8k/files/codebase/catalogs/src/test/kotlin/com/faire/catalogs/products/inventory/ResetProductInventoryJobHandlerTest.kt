package com.faire.catalogs.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.InventoryLocation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private class RecordingInventoryServiceClient : InventoryServiceClient {
    data class ResetInventoryUnitsCall(
        val idempotenceToken: String,
        val productToken: Token<PRODUCT>,
        val quantities: List<InventoryServiceClient.OptionQuantity>,
        val changeSource: ProductCreationSource?,
        val inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    )

    var resetInventoryUnitsCall: ResetInventoryUnitsCall? = null
        private set

    override fun resetInventoryUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        quantities: List<InventoryServiceClient.OptionQuantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        resetInventoryUnitsCall = ResetInventoryUnitsCall(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            quantities = quantities,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    override fun adjustInventoryUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        adjustments: List<InventoryServiceClient.OptionAdjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) = throw NotImplementedError()

    override fun resetInventoryUnitsAsync(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        quantities: List<InventoryServiceClient.OptionQuantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) = throw NotImplementedError()

    override fun getCommittedUnits(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity> = throw NotImplementedError()

    override fun getLocationCommittedUnits(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<INVENTORY_LOCATION>, Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity>> =
        throw NotImplementedError()

    override fun getInventoryLocations(
        brandToken: Token<BRAND>,
        managedBy: InventoryLocation.ManagedBy?,
    ): List<InventoryLocation> = throw NotImplementedError()
}

@TagProductArea(ProductArea.INVENTORY)
internal class ResetProductInventoryJobHandlerTest {
    @Test
    fun `handle delegates to resetInventoryUnits with the job's fields and completes`() {
        val inventoryServiceClient = RecordingInventoryServiceClient()
        val handler = ResetProductInventoryJobHandler(inventoryServiceClient)

        val productToken = Token.generate<PRODUCT>()
        val quantities = listOf(
            InventoryServiceClient.OptionQuantity(
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                onHandQuantity = InventoryQuantity.Quantity(10),
                committedQuantity = InventoryQuantity.Quantity(2),
            ),
        )
        val changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()

        val jobRun = handler.handle(
            ResetProductInventoryJob(
                idempotenceToken = "idempotence-token",
                productToken = productToken,
                quantities = quantities,
                changeSource = changeSource,
                inventoryLocationToken = inventoryLocationToken,
            ),
        )

        assertThat(inventoryServiceClient.resetInventoryUnitsCall).isEqualTo(
            RecordingInventoryServiceClient.ResetInventoryUnitsCall(
                idempotenceToken = "idempotence-token",
                productToken = productToken,
                quantities = quantities,
                changeSource = changeSource,
                inventoryLocationToken = inventoryLocationToken,
            ),
        )
        assertThat(jobRun).isEqualTo(JobRun.done())
    }
}
