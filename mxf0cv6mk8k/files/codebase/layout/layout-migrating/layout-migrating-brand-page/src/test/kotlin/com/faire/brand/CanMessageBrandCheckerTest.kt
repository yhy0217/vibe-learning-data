package com.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.proto.data.Brand
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class CanMessageBrandCheckerTest {
    private val canMessageBrandChecker = CanMessageBrandChecker()

    @Test
    fun `returns false when session is logged out`() {
        val brand = createBrand(active = true, hideChat = false)

        assertThat(canMessageBrandChecker.canMessageBrand(FakeLoggedOutSessionData, brand)).isFalse()
    }

    @Test
    fun `returns true when retailer is in session on an active non-hideChat brand`() {
        val brand = createBrand(active = true, hideChat = false)
        val sessionData = FakeRetailerSessionData(Token.generate())

        assertThat(canMessageBrandChecker.canMessageBrand(sessionData, brand)).isTrue()
    }

    @Test
    fun `returns false when retailer is in session but brand is inactive`() {
        val brand = createBrand(active = false, hideChat = false)
        val sessionData = FakeRetailerSessionData(Token.generate())

        assertThat(canMessageBrandChecker.canMessageBrand(sessionData, brand)).isFalse()
    }

    @Test
    fun `returns false when retailer is in session but brand has hideChat true`() {
        val brand = createBrand(active = true, hideChat = true)
        val sessionData = FakeRetailerSessionData(Token.generate())

        assertThat(canMessageBrandChecker.canMessageBrand(sessionData, brand)).isFalse()
    }

    @Test
    fun `returns true when session is brand preview for same brand`() {
        val brandToken: Token<BRAND> = Token.generate()
        val brand = createBrand(token = brandToken.id)
        val sessionData = FakeBrandSessionData(brandToken)

        assertThat(canMessageBrandChecker.canMessageBrand(sessionData, brand)).isTrue()
    }

    @Test
    fun `returns false when session is brand user but for a different brand than the page`() {
        val brand = createBrand(active = true, hideChat = false)
        val sessionData = FakeBrandSessionData(Token.generate())

        assertThat(canMessageBrandChecker.canMessageBrand(sessionData, brand)).isFalse()
    }

    private fun createBrand(
        token: String = Token.generate<BRAND>().id,
        active: Boolean? = null,
        hideChat: Boolean? = null,
    ): Brand {
        return Brand(
            token = token,
            active = active,
            hideChat = hideChat,
        )
    }
}
