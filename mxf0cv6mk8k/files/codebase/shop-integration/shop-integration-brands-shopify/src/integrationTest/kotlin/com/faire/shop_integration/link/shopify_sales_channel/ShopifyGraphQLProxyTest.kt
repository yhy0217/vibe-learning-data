package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.CannotRenewAccessTokenException
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyGraphQLProxy
import com.faire.shop_integration.syncpos.shopify.client.MockShopifyGraphQLApi
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import jakarta.inject.Inject
import misk.exceptions.UnauthenticatedException
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.temporal.ChronoUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyGraphQLProxyTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var mockShopifyGraphQLApi: MockShopifyGraphQLApi

    @Inject
    private lateinit var shopifyGraphQLProxy: ShopifyGraphQLProxy

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var accessToken: String

    @BeforeEach
    fun setup() {
        accessToken = shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
    }

    @Test
    fun `get Shopify graphQL response for valid query`() {
        val queryRequest = """{"query":"{ shop { id name } }"}"""
        mockShopifyGraphQLApi.mockGraphQL(
            contentType = "application/json",
            accessToken = accessToken,
            shopName = DEFAULT_TEST_SHOP_ID,
            request = queryRequest,
            response = """{"data":{"shop":{"id":"gid://shopify/Shop/1","name":"Test Shop"}}}""",
        )

        val shopifyStoreId = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)
        val response = shopifyGraphQLProxy.proxyQuery(
            shopifyStoreId = shopifyStoreId,
            request = queryRequest,
            posLinkFetcher = { session -> ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId) },
        )
        assertThat(response).contains("Test Shop")
    }

    @Test
    fun `expiring access token is refreshed before proxying`() {
        val shopifyStoreId = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)
        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId)!!
            dbPosLink.updatePosAccessToken(
                accessToken = accessToken,
                expiresAt = clock.currentInstant().plus(5, ChronoUnit.MINUTES),
            )
            dbPosLink.updatePosRefreshToken(
                refreshToken = "proxy-refresh-token",
                expiresAt = clock.currentInstant().plus(90, ChronoUnit.DAYS),
            )
            session.save(dbPosLink)
        }
        val queryRequest = """{"query":"{ shop { id name } }"}"""
        mockShopifyGraphQLApi.mockGraphQL(
            contentType = "application/json",
            accessToken = "$DEFAULT_TEST_SHOP_ID-refreshed-1",
            shopName = DEFAULT_TEST_SHOP_ID,
            request = queryRequest,
            response = """{"data":{"shop":{"id":"gid://shopify/Shop/1","name":"Refreshed Shop"}}}""",
        )

        val response = shopifyGraphQLProxy.proxyQuery(
            shopifyStoreId = shopifyStoreId,
            request = queryRequest,
            posLinkFetcher = { session -> ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId) },
        )

        assertThat(response).contains("Refreshed Shop")
        assertThat(shopifyClient.refreshAccessTokenCalls).containsExactly(SHOPIFY_SALES_CHANNEL_APP)
    }

    @Test
    fun `expired token that cannot be refreshed is rejected as unauthenticated`() {
        val shopifyStoreId = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)
        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId)!!
            dbPosLink.updatePosAccessToken(
                accessToken = accessToken,
                expiresAt = clock.currentInstant().minus(5, ChronoUnit.MINUTES),
            )
            dbPosLink.updatePosRefreshToken(
                refreshToken = "proxy-refresh-token",
                expiresAt = clock.currentInstant().minus(1, ChronoUnit.DAYS),
            )
            session.save(dbPosLink)
        }

        assertThatThrownBy {
            shopifyGraphQLProxy.proxyQuery(
                shopifyStoreId = shopifyStoreId,
                request = """{"query":"{ shop { id name } }"}""",
                posLinkFetcher = { session -> ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId) },
            )
        }.isInstanceOf<UnauthenticatedException>()
            .hasCauseInstanceOf(CannotRenewAccessTokenException::class.java)
        assertThat(shopifyClient.refreshAccessTokenCalls).isEmpty()
    }

    @Test
    fun `mutation requests are blocked`() {
        val mutationRequest = """{"query":"mutation DeleteProduct { productDelete(input: { id: \"gid://shopify/Product/1\" }) { deletedProductId } }"}"""
        val shopifyStoreId = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)

        assertThatThrownBy {
            shopifyGraphQLProxy.proxyQuery(
                shopifyStoreId = shopifyStoreId,
                request = mutationRequest,
                posLinkFetcher = { session -> ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId) },
            )
        }.isForbidden("GraphQL mutation operations are not allowed in production (operation 'DeleteProduct')")
    }

    @Test
    fun `subscription requests are blocked`() {
        val subscriptionRequest = """{"query":"subscription OnUpdate { shop { id } }"}"""
        val shopifyStoreId = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)

        assertThatThrownBy {
            shopifyGraphQLProxy.proxyQuery(
                shopifyStoreId = shopifyStoreId,
                request = subscriptionRequest,
                posLinkFetcher = { session -> ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId) },
            )
        }.isForbidden("GraphQL subscription operations are not allowed in production (operation 'OnUpdate')")
    }

    @Test
    fun `invalid graphql requests are rejected`() {
        val invalidRequest = "this is not valid graphql {{{"
        val shopifyStoreId = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)

        assertThatThrownBy {
            shopifyGraphQLProxy.proxyQuery(
                shopifyStoreId = shopifyStoreId,
                request = invalidRequest,
                posLinkFetcher = { session -> ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId) },
            )
        }.isBadRequest()
    }
}
