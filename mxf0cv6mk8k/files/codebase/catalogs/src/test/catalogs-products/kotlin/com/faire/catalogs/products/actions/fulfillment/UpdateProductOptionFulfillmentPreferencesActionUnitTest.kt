package com.faire.catalogs.products.actions.fulfillment

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.isNotFound
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.products.fulfillment.endpoint.UpdateProductOptionFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.products.fulfillment.UpdateProductOptionFulfillmentPreferencesRequest
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class UpdateProductOptionFulfillmentPreferencesActionUnitTest {
    private val authorizationHelper = mockk<ProductApiAuthorizationHelper>(relaxed = true)
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val sessionData = mockk<SessionData>()
    private val fulfillmentPreferencesService = mockk<ProductOptionFulfillmentPreferencesService>(relaxed = true)
    private val action = UpdateProductOptionFulfillmentPreferencesAction(
        authorizationHelper = authorizationHelper,
        sessionDataProvider = sessionDataProvider,
        fulfillmentPreferencesService = fulfillmentPreferencesService,
    )

    private val brandToken = Token.generate<BRAND>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()

    @BeforeEach
    fun setUp() {
        every { sessionDataProvider.getOrThrow() } returns sessionData
    }

    @Test
    fun `throws not found when caller is not user of brand`() {
        every { sessionData.isUserOf(brandToken) } returns false

        assertThatThrownBy {
            action.updateProductOptionFulfillmentPreferences(
                brandToken = brandToken,
                optionToken = optionToken,
                request = UpdateProductOptionFulfillmentPreferencesRequest(),
            )
        }.isNotFound()

        verify(exactly = 0) { fulfillmentPreferencesService.updateFulfillmentPreferences(any(), any()) }
    }

    @Test
    fun `throws not found when option does not belong to the brand`() {
        every { sessionData.isUserOf(brandToken) } returns true
        every {
            authorizationHelper.checkCallerAccessToOptions(
                brandToken = brandToken,
                optionTokens = listOf(optionToken),
            )
        } throws notFound(entityToken = optionToken, message = "Options not found")

        assertThatThrownBy {
            action.updateProductOptionFulfillmentPreferences(
                brandToken = brandToken,
                optionToken = optionToken,
                request = UpdateProductOptionFulfillmentPreferencesRequest(),
            )
        }.isNotFound()

        verify(exactly = 0) { fulfillmentPreferencesService.updateFulfillmentPreferences(any(), any()) }
    }
}
