package com.faire.client.fake

import com.faire.api.isBadRequest
import com.faire.catalogs.client.FakeCatalogsLeadTimeServiceClientModule
import com.faire.catalogs.client.fake.FakeCatalogsLeadTimeRPCServiceGetProductLeadTimesBlockingServer
import com.faire.catalogs.proto.lead_time.GetProductLeadTimesRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class FakeCatalogsLeadTimeRPCServiceGetProductLeadTimesBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
            install(FakeCatalogsLeadTimeServiceClientModule)
        }
    }

    @Inject
    private lateinit var catalogsLeadTimeRPCServiceGetProductLeadTimesBlockingServer:
        FakeCatalogsLeadTimeRPCServiceGetProductLeadTimesBlockingServer

    @Test
    fun `rejects batch request exceeding max product tokens`() {
        val tooManyTokens = (1..101).map { Token.generate<PRODUCT>().id }

        assertThatThrownBy {
            catalogsLeadTimeRPCServiceGetProductLeadTimesBlockingServer.GetProductLeadTimes(
                request = GetProductLeadTimesRequest(
                    productTokens = tooManyTokens,
                ),
            )
        }.isBadRequest()
    }
}
