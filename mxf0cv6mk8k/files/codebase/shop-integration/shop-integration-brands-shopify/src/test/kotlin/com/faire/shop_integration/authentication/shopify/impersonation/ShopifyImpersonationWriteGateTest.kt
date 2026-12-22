package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.writemode.WriteMode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyImpersonationWriteGateTest {
    @Test
    fun `does not block read-shaped actions while impersonating`() {
        assertThat(ShopifyImpersonationWriteGate.shouldBlock(WriteMode.WRITE_MODE_RO, isMutatingAction = false)).isFalse()
        assertThat(ShopifyImpersonationWriteGate.shouldBlock(WriteMode.WRITE_MODE_RW, isMutatingAction = false)).isFalse()
        assertThat(ShopifyImpersonationWriteGate.shouldBlock(WriteMode.WRITE_MODE_UNKNOWN, isMutatingAction = false)).isFalse()
    }

    @Test
    fun `blocks mutating actions unless impersonation write mode is read-write`() {
        assertThat(ShopifyImpersonationWriteGate.shouldBlock(WriteMode.WRITE_MODE_RO, isMutatingAction = true)).isTrue()
        assertThat(ShopifyImpersonationWriteGate.shouldBlock(WriteMode.WRITE_MODE_UNKNOWN, isMutatingAction = true)).isTrue()
        assertThat(ShopifyImpersonationWriteGate.shouldBlock(WriteMode.WRITE_MODE_RW, isMutatingAction = true)).isFalse()
    }
}
