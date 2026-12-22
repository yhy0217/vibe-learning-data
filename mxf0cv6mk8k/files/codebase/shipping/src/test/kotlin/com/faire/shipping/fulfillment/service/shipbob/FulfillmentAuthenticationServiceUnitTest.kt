package com.faire.shipping.fulfillment.service.shipbob

import com.faire.BaseUrlProvider
import com.faire.BaseUrlSubdomain
import com.faire.core.env.BackendConfigKey.SHIPBOB_OAUTH_CLIENT_ID
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.service.FulfillmentVendorOauthClient
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentAuthenticationServiceUnitTest {
    private val transactor = mockk<Transactor>(relaxed = true)
    private val clock = mockk<Clock>(relaxed = true)
    private val fulfillmentVendorOauthClient = mockk<FulfillmentVendorOauthClient>(relaxed = true)
    private val env = mockk<Env> { every { isProduction } returns false }
    private val configVars = mockk<ConfigVars> {
        every { getString(SHIPBOB_OAUTH_CLIENT_ID) } returns "test-client-id"
    }
    private val baseUrlProvider = mockk<BaseUrlProvider> {
        every { getSubdomain(BaseUrlSubdomain.SHIPPING) } returns
            "https://shipping.api.staging.faire.dev".toHttpUrl()
    }

    private lateinit var service: FulfillmentAuthenticationService

    @BeforeEach
    fun setup() {
        service = FulfillmentAuthenticationService(
            transactor = transactor,
            clock = clock,
            fulfillmentVendorOauthClient = fulfillmentVendorOauthClient,
            env = env,
            configVars = configVars,
            baseUrlProvider = baseUrlProvider,
        )
    }

    @Test
    fun `OAuth URL includes integration_name=Faire`() {
        val url = service.getOauthUrlForVendor(
            state = "state-value",
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            nonce = "nonce-value",
        )

        assertThat(url.queryParameter("integration_name")).isEqualTo("Faire")
    }
}
