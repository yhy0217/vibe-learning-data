package com.faire.shop_integration.faire.brand.admin

import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.writemode.WriteMode.WRITE_MODE_RO
import com.faire.writemode.WriteMode.WRITE_MODE_RW
import com.faire.writemode.WriteMode.WRITE_MODE_UNKNOWN
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class ShopifyImpersonateWriteModeResolverTest {
    @Test
    fun `a session with no prior token always starts read-only`() {
        assertThat(ShopifyImpersonateWriteModeResolver.resolveGrantedWriteMode(requestedWriteMode = WRITE_MODE_RW, priorWriteMode = null))
            .isEqualTo(WRITE_MODE_RO)
        assertThat(ShopifyImpersonateWriteModeResolver.resolveGrantedWriteMode(requestedWriteMode = null, priorWriteMode = null))
            .isEqualTo(WRITE_MODE_RO)
    }

    @Test
    fun `an absent or unknown requested mode leaves an existing session unchanged`() {
        assertThat(ShopifyImpersonateWriteModeResolver.resolveGrantedWriteMode(requestedWriteMode = null, priorWriteMode = WRITE_MODE_RW))
            .isEqualTo(WRITE_MODE_RW)
        assertThat(
            ShopifyImpersonateWriteModeResolver.resolveGrantedWriteMode(
                requestedWriteMode = WRITE_MODE_UNKNOWN,
                priorWriteMode = WRITE_MODE_RW,
            ),
        )
            .isEqualTo(WRITE_MODE_RW)
    }

    @Test
    fun `an explicit requested mode replaces the prior mode in both directions`() {
        assertThat(
            ShopifyImpersonateWriteModeResolver.resolveGrantedWriteMode(requestedWriteMode = WRITE_MODE_RW, priorWriteMode = WRITE_MODE_RO),
        )
            .isEqualTo(WRITE_MODE_RW)
        assertThat(
            ShopifyImpersonateWriteModeResolver.resolveGrantedWriteMode(requestedWriteMode = WRITE_MODE_RO, priorWriteMode = WRITE_MODE_RW),
        )
            .isEqualTo(WRITE_MODE_RO)
    }

    @Test
    fun `an unknown mode on both sides falls back to read-only`() {
        assertThat(
            ShopifyImpersonateWriteModeResolver.resolveGrantedWriteMode(
                requestedWriteMode = WRITE_MODE_UNKNOWN,
                priorWriteMode = WRITE_MODE_UNKNOWN,
            ),
        )
            .isEqualTo(WRITE_MODE_RO)
    }

    @Test
    fun `read-write needs the read-write capability and everything else needs the read-only one`() {
        assertThat(ShopifyImpersonateWriteModeResolver.requiredCapability(WRITE_MODE_RW)).isEqualTo(CapabilityEnum.IMPERSONATE_SHOPIFY_APP)
        assertThat(ShopifyImpersonateWriteModeResolver.requiredCapability(WRITE_MODE_RO))
            .isEqualTo(CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY)
        assertThat(ShopifyImpersonateWriteModeResolver.requiredCapability(WRITE_MODE_UNKNOWN))
            .isEqualTo(CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY)
    }
}
