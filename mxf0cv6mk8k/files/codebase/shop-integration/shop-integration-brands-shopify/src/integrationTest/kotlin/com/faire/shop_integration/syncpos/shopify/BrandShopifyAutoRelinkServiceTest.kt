package com.faire.shop_integration.syncpos.shopify

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyErrorResponse
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.syncpos.CallContext
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.shopify.client.FakeShopifyServiceApi
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient.Companion.UNAVAILABLE_SHOP_ERROR
import com.faire.shop_integration.syncpos.shopify.client.ShopifyPosLinkAuthenticationFailureListener
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.Request
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class BrandShopifyAutoRelinkServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyServiceApi: FakeShopifyServiceApi

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var errorListener: ShopifyPosLinkAuthenticationFailureListener

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private val fakeRequest: Request = Request.Builder().url("http://test").build()

    @Test
    fun `do not auto relink brands that have more than one unlinked brand link associated with a pos link`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .expiringAccessToken()
            .buildBrandTester()
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)

        repeat(5) {
            clock.advance(2, TimeUnit.HOURS)
            errorListener.onApiError(
                request = fakeRequest,
                error = ShopifyErrorResponse(UNAVAILABLE_SHOP_ERROR),
                context = CallContext(brandsPosTester.posCredentials),
            )
        }
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.UNLINKED)

        val brandEvent = testSetupHelper.generateBrandEvent(brandName = "Second brand")
        val secondBrandToken = brandEvent.token
        eventBus.simulatePublish(brandEvent)

        // Manually create an additional unlinked brand link associated with the same pos link
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val dbFaireBrand = FaireBrandQueries.findByToken(session, secondBrandToken)

            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = dbFaireBrand,
                importProductsToFaireAsPublished = true,
            )
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLinks = BrandLinkQueries.findUnlinkedByPosLinkToken(session, brandsPosTester.posLinkToken!!)
            assertThat(dbBrandLinks).hasSize(2)
            assertThat(dbBrandLinks).allMatch { it.linkState == BrandLinkState.UNLINKED }
        }

        clock.advance(1, TimeUnit.DAYS)
        shopifyServiceApi.throwErrorOnNextCall = true
        taskRunner.runTask<ShopifyAutoRelinkServiceTask>()
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.UNLINKED)

        clock.advance(1, TimeUnit.DAYS)
        shopifyServiceApi.throwErrorOnNextCall = false
        taskRunner.runTask<ShopifyAutoRelinkServiceTask>()
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.UNLINKED)
    }

    @Test
    fun `auto relink brands`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .expiringAccessToken()
            .buildBrandTester()
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)

        repeat(5) {
            clock.advance(2, TimeUnit.HOURS)
            errorListener.onApiError(
                request = fakeRequest,
                error = ShopifyErrorResponse(UNAVAILABLE_SHOP_ERROR),
                context = CallContext(brandsPosTester.posCredentials),
            )
        }
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.UNLINKED)

        clock.advance(1, TimeUnit.DAYS)
        shopifyServiceApi.throwErrorOnNextCall = true
        taskRunner.runTask<ShopifyAutoRelinkServiceTask>()
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.UNLINKED)

        clock.advance(1, TimeUnit.DAYS)
        shopifyServiceApi.throwErrorOnNextCall = false
        taskRunner.runTask<ShopifyAutoRelinkServiceTask>()
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)
    }

    @Test
    fun `auto relink refreshes an expired brand access token before checking access`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        repeat(5) {
            clock.advance(2, TimeUnit.HOURS)
            errorListener.onApiError(
                request = fakeRequest,
                error = ShopifyErrorResponse(UNAVAILABLE_SHOP_ERROR),
                context = CallContext(brandsPosTester.posCredentials),
            )
        }
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.UNLINKED)
        setExpiredAccessToken(brandsPosTester.posLinkToken!!)

        clock.advance(1, TimeUnit.DAYS)
        taskRunner.runTask<ShopifyAutoRelinkServiceTask>()

        assertThat(shopifyClient.refreshAccessTokenCalls).containsExactly(SHOPIFY_SALES_CHANNEL_APP)
        val refreshedAccessToken = brandsPosTester.posCredentials.accessToken
        assertThat(refreshedAccessToken).isNotEqualTo(EXPIRED_ACCESS_TOKEN)
        assertThat(shopifyServiceApi.getShopAccessTokens).containsExactly(refreshedAccessToken)
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)
    }

    private fun setExpiredAccessToken(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            dbPosLink.updatePosAccessToken(
                accessToken = EXPIRED_ACCESS_TOKEN,
                expiresAt = clock.currentInstant().minus(5, ChronoUnit.MINUTES),
            )
            dbPosLink.updatePosRefreshToken(
                refreshToken = EXPIRED_REFRESH_TOKEN,
                expiresAt = clock.currentInstant().plus(90, ChronoUnit.DAYS),
            )
        }
    }
}

private const val EXPIRED_ACCESS_TOKEN = "auto-relink-expired-access-token"
private const val EXPIRED_REFRESH_TOKEN = "auto-relink-refresh-token"
