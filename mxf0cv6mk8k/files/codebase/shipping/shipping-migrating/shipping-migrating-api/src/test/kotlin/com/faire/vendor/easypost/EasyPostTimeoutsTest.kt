package com.faire.vendor.easypost

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostTimeoutsTest {

    @Test
    fun `RPC request deadline is at least EasyPost higher-timeout client`() {
        assertThat(EasyPostTimeouts.HIGHER_TIMEOUT_SECONDS)
            .isLessThanOrEqualTo(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS)
    }

    @Test
    fun `RPC request deadline adds buffer on top of EasyPost client timeout`() {
        assertThat(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS)
            .isEqualTo(EasyPostTimeouts.HIGHER_TIMEOUT_SECONDS + EasyPostTimeouts.REQUEST_DEADLINE_BUFFER_SECONDS)
    }
}
