package com.faire.shipping.fulfillment.endpoint

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.proto.PauseInventorySyncRpcRequest
import com.faire.shipping.proto.ResumeInventorySyncRpcRequest
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class InventorySyncPauseRPCActionsTest {
    private val pauseStore = mockk<FulfillmentInventorySyncPauseStore>(relaxed = true)
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `pause pauses the requested brand`() {
        PauseInventorySyncRPCAction(pauseStore).PauseInventorySync(
            PauseInventorySyncRpcRequest(brandToken = brandToken.id),
        )

        verify(exactly = 1) { pauseStore.pause(brandToken) }
    }

    @Test
    fun `resume resumes the requested brand`() {
        ResumeInventorySyncRPCAction(pauseStore).ResumeInventorySync(
            ResumeInventorySyncRpcRequest(brandToken = brandToken.id),
        )

        verify(exactly = 1) { pauseStore.resume(brandToken) }
    }
}
