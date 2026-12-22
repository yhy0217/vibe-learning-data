package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.catalogs.products.geo_restrictions.endpoint.GetProductGeoRestrictionsBatchAction
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.proto.products.GetProductGeoRestrictionsBatchRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class GetProductGeoRestrictionsBatchActionUnitTest {
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `rejects a session with neither a brand nor an edit-as brand`() {
        val action = createAction(FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>()))

        assertThatThrownBy {
            action.getProductGeoRestrictionsBatch(
                GetProductGeoRestrictionsBatchRequest(productTokens = listOf(productToken.id)),
            )
        }.isForbidden()
    }

    @Test
    fun `rejects more than 100 submitted tokens even when they are duplicates`() {
        val action = createAction(FakeBrandSessionData(brandToken = Token.generate<BRAND>()))

        assertThatThrownBy {
            action.getProductGeoRestrictionsBatch(
                GetProductGeoRestrictionsBatchRequest(productTokens = List(101) { productToken.id }),
            )
        }.isBadRequest("Cannot specify more than 100 productTokens")
    }

    private fun createAction(sessionData: SessionData): GetProductGeoRestrictionsBatchAction {
        return GetProductGeoRestrictionsBatchAction(
            authorizationHelper = mockk(),
            sessionDataProvider = mockk { every { getOrThrow() } returns sessionData },
            productGeoRestrictionsService = mockk(),
        )
    }
}
