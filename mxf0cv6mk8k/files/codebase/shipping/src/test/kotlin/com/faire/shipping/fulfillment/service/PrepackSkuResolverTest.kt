package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class PrepackSkuResolverTest {
    @Test
    fun `matches and parses only pack-prefixed valid vendor match tokens`() {
        val vendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val validPackSku = "pack-${vendorMatchToken.id}"

        assertThat(PrepackSkuResolver.isPackSku(validPackSku)).isTrue()
        assertThat(PrepackSkuResolver.parseVendorMatchToken(validPackSku)).isEqualTo(vendorMatchToken)

        for (invalidSku in listOf("pack-of-6", "po_option_1", "tester-po_option_1", null)) {
            assertThat(PrepackSkuResolver.isPackSku(invalidSku)).isFalse()
            assertThat(PrepackSkuResolver.parseVendorMatchToken(invalidSku)).isNull()
        }
    }
}
