package com.faire.catalogs.products.lead_time

import com.faire.api.isIllegalStateException
import com.faire.catalogs.products.lead_time.endpoint.GetProductLeadTimesAction
import com.faire.catalogs.products.lead_time.service.ProductLeadTimeConfigLoader
import com.faire.catalogs.proto.lead_time.GetProductLeadTimesRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.FakeTransactor
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class GetProductLeadTimesActionUnitTest {
    private val getProductLeadTimesAction = GetProductLeadTimesAction(
        sessionDataProvider = object : SessionDataProvider {
            override fun get(): SessionData? = null

            override fun getOrThrow(): SessionData = throw IllegalStateException("Attempted to get null session")
        },
        productLeadTimeConfigLoader = ProductLeadTimeConfigLoader(FakeTransactor),
    )

    @Test
    fun `HTTP without session is rejected`() {
        assertThatThrownBy {
            getProductLeadTimesAction.getProductLeadTimes(
                request = GetProductLeadTimesRequest(
                    productTokens = listOf(),
                ),
            )
        }.isIllegalStateException("Attempted to get null session")
    }
}
