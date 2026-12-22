package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RetailerSessionData
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RetailerPosOnHandProducerTest {
    private val settings = mockk<Settings>()
    private val transactor = mockk<Transactor>()
    private val producer = RetailerPosOnHandProducer(
        settings = settings,
        transactor = transactor,
    )
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `no on-hand for a session without a retailer`() {
        assertThat(
            producer.produces(
                productToken = productToken,
                sessionData = FakeLoggedOutSessionData,
            ),
        ).isNull()
    }

    @Test
    fun `no on-hand when the data-loading toggle is off`() {
        val sessionData = FakeRetailerSessionData(Token.generate())
        every {
            settings.get(any<RetailerSessionData>(), QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727)
        } returns false

        assertThat(
            producer.produces(
                productToken = productToken,
                sessionData = sessionData,
            ),
        ).isNull()
    }
}
