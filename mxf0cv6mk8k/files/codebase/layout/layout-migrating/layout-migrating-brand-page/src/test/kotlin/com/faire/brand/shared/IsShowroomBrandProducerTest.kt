package com.faire.brand.shared

import com.faire.brand.seams.BrandPageShowroomBrandChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class IsShowroomBrandProducerTest {
    private val brandToken: Token<BRAND> = Token.generate()

    @Test
    fun `returns true when the checker says the brand is a showroom brand`() {
        val producer = IsShowroomBrandProducer(showroomBrandChecker = StubBrandPageShowroomBrandChecker(true))

        assertThat(producer.produce(brandToken)).isTrue()
    }

    @Test
    fun `returns false when the checker says the brand is not a showroom brand`() {
        val producer = IsShowroomBrandProducer(showroomBrandChecker = StubBrandPageShowroomBrandChecker(false))

        assertThat(producer.produce(brandToken)).isFalse()
    }
}

private class StubBrandPageShowroomBrandChecker(
    private val isShowroomBrand: Boolean,
) : BrandPageShowroomBrandChecker {
    override fun isShowroomBrand(brandToken: Token<BRAND>): Boolean = isShowroomBrand
}
