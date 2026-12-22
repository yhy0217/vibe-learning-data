package com.faire.catalogs.products.actions.fulfillment

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.products.fulfillment.endpoint.UpdateProductFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesResponse
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class UpdateProductFulfillmentPreferencesActionUnitTest {
    private val authorizationHelper = mockk<ProductApiAuthorizationHelper>(relaxed = true)
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val sessionData = mockk<SessionData>()
    private val fulfillmentPreferencesService = mockk<ProductOptionFulfillmentPreferencesService>(relaxed = true)
    private val action = UpdateProductFulfillmentPreferencesAction(
        authorizationHelper = authorizationHelper,
        sessionDataProvider = sessionDataProvider,
        fulfillmentPreferencesService = fulfillmentPreferencesService,
    )

    @BeforeEach
    fun setUp() {
        every { sessionDataProvider.getOrThrow() } returns sessionData
    }

    @Test
    fun `returns empty response proto for empty updates list`() {
        val brandToken = Token.generate<BRAND>()
        every { sessionData.isUserOf(brandToken) } returns true

        val response = action.updateProductFulfillmentPreferences(
            brandToken = brandToken,
            request = UpdateProductFulfillmentPreferencesRequest(updates = listOf()),
        )

        assertThat(response).isEqualTo(UpdateProductFulfillmentPreferencesResponse())
    }

    @Test
    fun `throws bad request when an update is missing productOptionToken`() {
        val brandToken = Token.generate<BRAND>()
        every { sessionData.isUserOf(brandToken) } returns true

        assertThatThrownBy {
            action.updateProductFulfillmentPreferences(
                brandToken = brandToken,
                request = UpdateProductFulfillmentPreferencesRequest(
                    updates = listOf(
                        UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate(
                            productOptionToken = null,
                        ),
                    ),
                ),
            )
        }.isBadRequest()

        verify(exactly = 0) { fulfillmentPreferencesService.updateFulfillmentPreferences(any(), any()) }
    }

    @Test
    fun `throws not found when caller is not user of brand`() {
        val brandToken = Token.generate<BRAND>()
        every { sessionData.isUserOf(brandToken) } returns false

        assertThatThrownBy {
            action.updateProductFulfillmentPreferences(
                brandToken = brandToken,
                request = UpdateProductFulfillmentPreferencesRequest(
                    updates = listOf(
                        UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate(
                            productOptionToken = "po_option_1",
                        ),
                    ),
                ),
            )
        }.isNotFound()

        verify(exactly = 0) { fulfillmentPreferencesService.updateFulfillmentPreferences(any(), any()) }
    }

    @Test
    fun `throws not found when an option does not belong to the brand`() {
        val brandToken = Token.generate<BRAND>()
        val optionToken = "po_option_1"
        every { sessionData.isUserOf(brandToken) } returns true
        every {
            authorizationHelper.checkCallerAccessToOptions(
                brandToken = brandToken,
                optionTokens = listOf(optionToken.toToken<PRODUCT_OPTION>()),
            )
        } throws notFound(entityToken = optionToken.toToken<PRODUCT_OPTION>(), message = "Options not found")

        assertThatThrownBy {
            action.updateProductFulfillmentPreferences(
                brandToken = brandToken,
                request = UpdateProductFulfillmentPreferencesRequest(
                    updates = listOf(
                        UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate(
                            productOptionToken = optionToken,
                        ),
                    ),
                ),
            )
        }.isNotFound()

        verify(exactly = 0) { fulfillmentPreferencesService.updateFulfillmentPreferences(any(), any()) }
    }

    @Test
    fun `throws bad request when request contains duplicate product option tokens`() {
        val brandToken = Token.generate<BRAND>()
        every { sessionData.isUserOf(brandToken) } returns true

        assertThatThrownBy {
            action.updateProductFulfillmentPreferences(
                brandToken = brandToken,
                request = UpdateProductFulfillmentPreferencesRequest(
                    updates = listOf(
                        UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate(
                            productOptionToken = "po_option_1",
                            fulfillmentBarcodes = listOf("barcode_1"),
                        ),
                        UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate(
                            productOptionToken = "po_option_1",
                            fulfillmentBarcodes = listOf("barcode_2"),
                        ),
                    ),
                ),
            )
        }.isBadRequest("Duplicate product option token in request: po_option_1")

        verify(exactly = 0) { fulfillmentPreferencesService.updateFulfillmentPreferences(any(), any()) }
    }
}
