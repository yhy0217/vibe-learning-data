package com.faire.catalogs.products.actions.fulfillment

import com.faire.api.ApiException
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.products.fulfillment.endpoint.GetProductFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CoreSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class GetProductFulfillmentPreferencesActionUnitTest {
    private val authorizationHelper = mockk<ProductApiAuthorizationHelper>(relaxed = true)
    private val fulfillmentPreferencesService = mockk<ProductOptionFulfillmentPreferencesService>(relaxed = true)
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val action = GetProductFulfillmentPreferencesAction(
        authorizationHelper = authorizationHelper,
        fulfillmentPreferencesService = fulfillmentPreferencesService,
        sessionDataProvider = sessionDataProvider,
    )

    private val brandToken = Token.generate<BRAND>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()
    private val otherOptionToken = Token.generate<PRODUCT_OPTION>()

    private val sessionDataOwningBrand = mockk<CoreSessionData> {
        every { isUserOf(any()) } returns true
    }

    @Test
    fun `throws bad request when productOptionTokens is empty`() {
        assertThatThrownBy {
            action.getProductFulfillmentPreferences(
                brandToken = brandToken,
                request = GetProductFulfillmentPreferencesRequest(productOptionTokens = listOf()),
            )
        }.isBadRequest()
    }

    @Test
    fun `throws not found when caller is not a user of the path brand`() {
        val sessionData = mockk<CoreSessionData> {
            every { isUserOf(any()) } returns false
        }
        every { sessionDataProvider.getOrThrow() } returns sessionData

        assertThatThrownBy {
            action.getProductFulfillmentPreferences(
                brandToken = brandToken,
                request = GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(productOptionToken.id),
                ),
            )
        }.isNotFound()

        verify { sessionData.isUserOf(brandToken) }
        verify(exactly = 0) { authorizationHelper.checkCallerAccessToOptions(any(), any()) }
    }

    @Test
    fun `propagates not found when authorization helper rejects options`() {
        every { sessionDataProvider.getOrThrow() } returns sessionDataOwningBrand
        every {
            authorizationHelper.checkCallerAccessToOptions(
                brandToken = brandToken,
                optionTokens = listOf(productOptionToken, otherOptionToken),
            )
        } throws ApiException.notFound(entityToken = otherOptionToken, message = "Options not found")

        assertThatThrownBy {
            action.getProductFulfillmentPreferences(
                brandToken = brandToken,
                request = GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(productOptionToken.id, otherOptionToken.id),
                ),
            )
        }.isNotFound()

        verify(exactly = 0) { fulfillmentPreferencesService.getFulfillmentPreferences(any<List<Token<PRODUCT_OPTION>>>()) }
    }
}
