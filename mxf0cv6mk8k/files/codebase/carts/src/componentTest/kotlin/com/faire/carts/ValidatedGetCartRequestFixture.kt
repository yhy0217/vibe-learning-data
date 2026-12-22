package com.faire.carts

import com.faire.carts.proto.GetCartRequest
import com.faire.carts.v2.CartAuthChecker
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk

internal object ValidatedGetCartRequestFixture {
    fun create(
        cartToken: Token<CART> = Token.generate(),
        retailerToken: Token<RETAILER> = Token.generate(),
        brandTokens: List<String> = listOf(),
        maxResults: Int? = null,
        filterBrandCartsByKeys: List<String> = listOf(),
        savedForLater: Boolean? = null,
        cursor: String? = null,
        query: String? = null,
        isSideCart: Boolean? = null,
        includeOnlySelectedItemsInTotals: Boolean? = null,
        includeOnlySelectedItems: Boolean? = null,
    ): ValidatedGetCartRequest {
        val sessionDataProviderStub = mockk<SessionDataProvider>()
        val cartAuthCheckerStub = mockk<CartAuthChecker>(relaxed = true)
        val settingsStub = mockk<Settings>()

        val retailerSessionData = FakeRetailerSessionData(retailerToken = retailerToken)
        val getCartRequest = GetCartRequest(
            cartToken = cartToken.id,
            brandTokens = brandTokens,
            maxResults = maxResults,
            filterBrandCartsByKeys = filterBrandCartsByKeys,
            savedForLater = savedForLater,
            cursor = cursor,
            query = query,
            isSideCart = isSideCart,
            includeOnlySelectedItemsInTotals = includeOnlySelectedItemsInTotals,
            includeOnlySelectedItems = includeOnlySelectedItems,
        )

        every { sessionDataProviderStub.getOrThrow() } returns retailerSessionData

        val validator = ValidatedGetCartRequest.Validator(
            sessionDataProvider = sessionDataProviderStub,
            cartAuthChecker = cartAuthCheckerStub,
            settings = settingsStub,
        )

        return validator.validateGetCartRequest(getCartRequest)
    }
}
