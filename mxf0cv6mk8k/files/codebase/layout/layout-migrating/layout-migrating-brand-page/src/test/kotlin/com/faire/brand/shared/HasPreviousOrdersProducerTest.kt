package com.faire.brand.shared

import com.faire.brand.seams.BrandPagePreviousOrdersChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class HasPreviousOrdersProducerTest {
    private val brandToken: Token<BRAND> = Token.generate()
    private val retailerToken: Token<RETAILER> = Token.generate()

    @Test
    fun `returns false when sessionData has no retailer token`() {
        val producer = HasPreviousOrdersProducer(previousOrdersChecker = StubBrandPagePreviousOrdersChecker(true))

        assertThat(producer.produce(FakeLoggedOutSessionData, brandToken)).isFalse()
    }

    @Test
    fun `returns the checker's result when sessionData has a retailer token`() {
        val producer = HasPreviousOrdersProducer(previousOrdersChecker = StubBrandPagePreviousOrdersChecker(true))

        assertThat(producer.produce(FakeRetailerSessionData(retailerToken), brandToken)).isTrue()
    }

    @Test
    fun `returns false when the checker reports no previous orders`() {
        val producer = HasPreviousOrdersProducer(previousOrdersChecker = StubBrandPagePreviousOrdersChecker(false))

        assertThat(producer.produce(FakeRetailerSessionData(retailerToken), brandToken)).isFalse()
    }
}

private class StubBrandPagePreviousOrdersChecker(
    private val hasPreviousOrders: Boolean,
) : BrandPagePreviousOrdersChecker {
    override fun hasPreviousOrders(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean {
        return hasPreviousOrders
    }
}
