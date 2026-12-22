package com.faire.catalogs.products.actions.fulfillment

import com.faire.api.isNotFound
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.products.fulfillment.endpoint.GetProductOptionFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CoreSessionData
import com.faire.core.session.SessionDataProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class GetProductOptionFulfillmentPreferencesActionUnitTest {
    private val authorizationHelper = mockk<ProductApiAuthorizationHelper>(relaxed = true)
    private val fulfillmentPreferencesService = mockk<ProductOptionFulfillmentPreferencesService>(relaxed = true)
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val action = GetProductOptionFulfillmentPreferencesAction(
        authorizationHelper = authorizationHelper,
        fulfillmentPreferencesService = fulfillmentPreferencesService,
        sessionDataProvider = sessionDataProvider,
    )

    private val brandToken = Token.generate<BRAND>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `throws not found when caller is not a user of the path brand`() {
        val sessionData = mockk<CoreSessionData> {
            every { isUserOf(any()) } returns false
        }
        every { sessionDataProvider.getOrThrow() } returns sessionData

        assertThatThrownBy {
            action.getProductOptionFulfillmentPreferences(
                brandToken = brandToken,
                optionToken = productOptionToken,
            )
        }.isNotFound()

        verify { sessionData.isUserOf(brandToken) }
        verify(exactly = 0) { authorizationHelper.checkCallerAccessToOptions(any(), any()) }
    }
}
