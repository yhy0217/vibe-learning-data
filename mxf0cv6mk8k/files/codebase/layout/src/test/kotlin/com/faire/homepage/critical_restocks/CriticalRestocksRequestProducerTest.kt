package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.TestClock
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.REQUEST
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.RETAILER_TOKEN
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.data.HomepageLayoutRequest
import com.squareup.wire.Message
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksRequestProducerTest {
    private val producer = CriticalRestocksRequestProducer(TestClock(NOW))
    private val impersonatingRetailer = object : RetailerSessionData by FakeRetailerSessionData(RETAILER_TOKEN) {
        override val isImpersonating: Boolean = true
    }

    @Test
    fun `a retailer on the first feed page gets a capped request`() {
        val retailer = FakeRetailerSessionData(retailerToken = RETAILER_TOKEN)

        assertThat(producer.produces(context(retailer, pageNumber = null))).isEqualTo(REQUEST)
        assertThat(producer.produces(context(retailer, pageNumber = 1))).isEqualTo(REQUEST)
    }

    @Test
    fun `later feed pages get no request`() {
        assertThat(producer.produces(context(FakeRetailerSessionData(RETAILER_TOKEN), pageNumber = 2))).isNull()
    }

    @Test
    fun `logged-out sessions get no request`() {
        assertThat(producer.produces(context(FakeLoggedOutSessionData, pageNumber = 1))).isNull()
    }

    @Test
    fun `an impersonating employee asking the homepage for debug info gets ranking debug info`() {
        val context = context(impersonatingRetailer, request = HomepageLayoutRequest(returnRetrievalAndRankingDebugInfo = true))

        assertThat(producer.produces(context)!!.returnRankingDebugInfo).isTrue()
    }

    @Test
    fun `a retailer asking for debug info does not get ranking debug info`() {
        val retailer = FakeRetailerSessionData(retailerToken = RETAILER_TOKEN)
        val context = context(retailer, request = HomepageLayoutRequest(returnRetrievalAndRankingDebugInfo = true))

        assertThat(producer.produces(context)!!.returnRankingDebugInfo).isFalse()
    }

    @Test
    fun `an employee gets no ranking debug info unless the homepage request asks for it`() {
        val homepage = context(impersonatingRetailer, request = HomepageLayoutRequest())
        val feed = context(impersonatingRetailer, request = HomeFeedLayoutRequest(returnRetrievalAndRankingDebugInfo = true))

        assertThat(producer.produces(homepage)!!.returnRankingDebugInfo).isFalse()
        assertThat(producer.produces(feed)!!.returnRankingDebugInfo).isFalse()
    }

    private fun context(
        session: SessionData,
        pageNumber: Int? = null,
        request: Message<*, *>? = null,
    ): LayoutCompilerContext {
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
        }
        return context.setPageNumber(pageNumber).setRequest(request)
    }
}
