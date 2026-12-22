package com.faire.carts.v2.checkout_summary.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class DdpWhitelistedByBrandProducerTest {
    private val ddpBrandEligibilityChecker = mockk<DdpBrandEligibilityChecker>()
    private val producer = DdpWhitelistedByBrandProducer(
        ddpBrandEligibilityChecker = ddpBrandEligibilityChecker,
    )

    @Test
    fun `checks every requested brand in one batch`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        every {
            ddpBrandEligibilityChecker.areBrandsWhitelistedForDdp(setOf(brandToken, otherBrandToken))
        } returns mapOf(brandToken to true, otherBrandToken to false)

        val result = producer.produce(
            brands = mapOf(
                brandToken to Brand(token = brandToken.id),
                otherBrandToken to Brand(token = otherBrandToken.id),
            ),
        )

        assertThat(result).isEqualTo(mapOf(brandToken to true, otherBrandToken to false))
    }
}
