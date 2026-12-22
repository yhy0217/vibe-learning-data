package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.FakeActionScopedCacheProvider
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RequestInformationBuilder
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutProductPromoMessagesSettings.ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727
import com.faire.layout.shipments.LayoutShippingAddressResolver
import com.faire.persistence.Transactor
import com.faire.product_promo_messages.ProductPromoMessagesResponseFetcher
import com.faire.proto.data.Address
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import com.google.inject.Key
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.Optional

private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val FETCHED = ProductPromoMessagesResponse(importShipmentInfo = "fetched")
private val FETCHED_WITH_OPTION = ProductPromoMessagesResponse(importShipmentInfo = "fetched with option")
private val RETAILER_PROTO = Retailer(token = Token.generate<RETAILER>().id, country = "USA")
private val ADDRESS = Address(country = "CAN")

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class GetProductPromoMessagesActionUnitTest {

    private val productPromoMessagesResponseFetcher = mockk<ProductPromoMessagesResponseFetcher> {
        every { fetch(PRODUCT_TOKEN, optionToken = null) } returns FETCHED
        every { fetch(PRODUCT_TOKEN, OPTION_TOKEN) } returns FETCHED_WITH_OPTION
    }
    private val sessionData = mockk<SessionData>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val settings = mockk<Settings>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val actionScoper = mockk<ActionScoper>()
    private var replicaReads = 0
    private val shippingAddressResolver = LayoutShippingAddressResolver(
        transactor = mockk<Transactor> {
            every { callReplicaReadOnly<Address?>(any()) } answers {
                replicaReads++
                ADDRESS
            }
        },
        actionScopedCacheProvider = FakeActionScopedCacheProvider(),
    )

    private val action = GetProductPromoMessagesAction(
        productPromoMessagesResponseFetcher = productPromoMessagesResponseFetcher,
        sessionDataProvider = sessionDataProvider,
        settings = settings,
        shippingAddressResolver = shippingAddressResolver,
        originatingClientRequestOverrides = OriginatingClientRequestOverrides(requestInformationProvider, actionScoper),
    )

    @Test
    fun `the client endpoint serves the response when the rollout gate is on`() {
        givenSession(gateEnabled = true)

        assertThat(action.apiGetProductPromoMessages(PRODUCT_TOKEN, OPTION_TOKEN)).isEqualTo(FETCHED_WITH_OPTION)
    }

    @Test
    fun `the client endpoint serves an empty response when the rollout gate is off`() {
        givenSession(gateEnabled = false)

        assertThat(action.apiGetProductPromoMessages(PRODUCT_TOKEN))
            .isEqualTo(ProductPromoMessagesResponse())
    }

    @Test
    fun `the client endpoint serves an empty response when there is no session`() {
        every { sessionDataProvider.get() } returns null

        assertThat(action.apiGetProductPromoMessages(PRODUCT_TOKEN))
            .isEqualTo(ProductPromoMessagesResponse())
    }

    @Test
    fun `the backend caller path serves the response with the rollout gate off`() {
        givenSession(gateEnabled = false)

        assertThat(action.fetchForBackendCaller(PRODUCT_TOKEN, OPTION_TOKEN, appOs = null)).isEqualTo(FETCHED_WITH_OPTION)
    }

    @Test
    fun `the backend caller path serves the response with no session`() {
        every { sessionDataProvider.get() } returns null

        assertThat(action.fetchForBackendCaller(PRODUCT_TOKEN)).isEqualTo(FETCHED)
    }

    @Test
    fun `the backend caller forwards the option when there is no ambient request`() {
        every { requestInformationProvider.getIfInScope() } returns null

        assertThat(action.fetchForBackendCaller(PRODUCT_TOKEN, OPTION_TOKEN, appOs = AppHeaders.APP_OS_IOS))
            .isEqualTo(FETCHED_WITH_OPTION)
    }

    @Test
    fun `both ingress paths memoize address reads independently`() {
        givenSession(gateEnabled = true)
        every { productPromoMessagesResponseFetcher.fetch(PRODUCT_TOKEN, optionToken = null) } answers {
            assertThat(shippingAddressResolver.resolveAddress(RETAILER_PROTO)).isEqualTo(ADDRESS)
            assertThat(shippingAddressResolver.resolveAddress(RETAILER_PROTO)).isEqualTo(ADDRESS)
            FETCHED
        }

        assertThat(action.apiGetProductPromoMessages(PRODUCT_TOKEN)).isEqualTo(FETCHED)
        assertThat(replicaReads).isEqualTo(1)
        assertThat(action.fetchForBackendCaller(PRODUCT_TOKEN)).isEqualTo(FETCHED)
        assertThat(replicaReads).isEqualTo(2)
    }

    private fun givenSession(gateEnabled: Boolean) {
        every { sessionDataProvider.get() } returns sessionData
        every { settings.get(sessionData, ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727) } returns gateEnabled
    }

    @ParameterizedTest
    @CsvSource("iOS, ios", "'',", "unrecognized-platform,")
    fun `the backend caller overrides ambient App-OS without clearing the dark-read header`(appOs: String, expectedHeader: String?) {
        every { requestInformationProvider.getIfInScope() } returns RequestInformationBuilder.fromRawRequest(
            method = "GET",
            rawRequestUrl = "https://www.faire.com/",
            headers = mapOf(AppHeaders.APP_OS to listOf(AppHeaders.APP_OS_ANDROID)),
        ).withPerfDarkReadHeader()
        var overrides: RequestInformation? = null
        every { actionScoper.executeWithOverridingData(any(), any<() -> ProductPromoMessagesResponse>()) } answers {
            val scopedValue = firstArg<Map<Key<*>, Any?>>().values.single() as Optional<*>
            overrides = scopedValue.get() as RequestInformation
            secondArg<() -> ProductPromoMessagesResponse>().invoke()
        }

        assertThat(action.fetchForBackendCaller(PRODUCT_TOKEN, OPTION_TOKEN, appOs = appOs)).isEqualTo(FETCHED_WITH_OPTION)
        with(overrides!!) {
            assertThat(headers.values(AppHeaders.APP_OS)).containsExactlyElementsOf(listOfNotNull(expectedHeader))
            assertThat(isPerfDarkReads).isTrue()
        }
    }
}
