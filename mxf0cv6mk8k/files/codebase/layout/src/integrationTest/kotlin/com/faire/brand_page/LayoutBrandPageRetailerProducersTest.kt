package com.faire.brand_page

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.RetailerUserTester
import com.faire.product_detail_page.producers.LayoutRetailerToRetailerProducer
import com.faire.product_detail_page.producers.RetailerProducer
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageRetailerProducersTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerProducer: RetailerProducer

    @Inject
    private lateinit var layoutRetailerToRetailerProducer: LayoutRetailerToRetailerProducer

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `produces the session retailer from the Layout replica`() {
        val retailerUser = retailerUserTesterFactory.create()

        val result = retailerUser.inSession {
            produceRetailer(FakeRetailerSessionData(retailerToken = retailerUser.token))
        }

        assertThat(result).isNotNull()
        assertThat(result!!.token).isEqualTo(retailerUser.token.id)
    }

    @Test
    fun `produces no retailer for a session without a retailer token`() {
        assertThat(produceRetailer(FakeLoggedOutSessionData)).isNull()
    }

    @Test
    fun `throws notFound when the session retailer has no row in the Layout replica`() {
        val retailerWithoutRow = Token.generate<RETAILER>()

        assertThatThrownBy {
            produceRetailer(FakeRetailerSessionData(retailerToken = retailerWithoutRow))
        }.isNotFound()
    }

    private fun produceRetailer(sessionData: SessionData): Retailer? {
        return layoutRetailerToRetailerProducer.produces(retailerProducer.produces(sessionData))
    }
}
