package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BrandPageLayoutRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INVALID_TOKEN_WITH_SPECIAL_CHARS = "worker.js"

@TagProductArea(ProductArea.BRAND_PAGE)
@MiskTest(startService = true)
internal class GetLayoutV3ActionBrandPageValidationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUserTester: RetailerUserTester

    private val validProductToken = Token.generate<TokenType.PRODUCT>()

    @BeforeEach
    fun setUp() {
        retailerUserTester = retailerUserTesterFactory.create()
    }

    @Test
    fun `POST brand page rejects brandToken with special characters`() {
        assertThatThrownBy {
            retailerUserTester.getBrandPage(BrandPageLayoutRequest(brandToken = INVALID_TOKEN_WITH_SPECIAL_CHARS))
        }.isBadRequest()
    }

    @Test
    fun `POST brand page rejects empty brandToken`() {
        assertThatThrownBy {
            retailerUserTester.getBrandPage(BrandPageLayoutRequest(brandToken = ""))
        }.isBadRequest()
    }

    @Test
    fun `POST brand page rejects null brandToken`() {
        assertThatThrownBy {
            retailerUserTester.getBrandPage(BrandPageLayoutRequest(brandToken = null))
        }.isBadRequest()
    }

    @Test
    fun `POST brand page rejects product token where brand token is expected`() {
        assertThatThrownBy {
            retailerUserTester.getBrandPage(BrandPageLayoutRequest(brandToken = validProductToken.id))
        }.isBadRequest()
    }

    @Test
    fun `GET brand page SDUI rejects brandToken with special characters`() {
        assertThatThrownBy {
            retailerUserTester.getBrandPageSDUIComponents(brandTokenString = INVALID_TOKEN_WITH_SPECIAL_CHARS)
        }.isBadRequest("Invalid brandToken format")
    }

    @Test
    fun `GET brand page SDUI rejects empty brandToken`() {
        assertThatThrownBy {
            retailerUserTester.getBrandPageSDUIComponents(brandTokenString = "")
        }.isBadRequest("Invalid brandToken format")
    }

    @Test
    fun `GET brand page SDUI rejects null brandToken`() {
        assertThatThrownBy {
            retailerUserTester.getBrandPageSDUIComponents(brandTokenString = null)
        }.isBadRequest("brandToken is required")
    }

    @Test
    fun `GET brand page SDUI rejects product token where brand token is expected`() {
        assertThatThrownBy {
            retailerUserTester.getBrandPageSDUIComponents(brandTokenString = validProductToken.id)
        }.isBadRequest("Invalid brandToken format")
    }
}
