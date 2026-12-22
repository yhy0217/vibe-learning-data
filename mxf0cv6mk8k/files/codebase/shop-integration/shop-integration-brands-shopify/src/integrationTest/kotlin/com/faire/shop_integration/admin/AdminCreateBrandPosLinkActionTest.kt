package com.faire.shop_integration.admin

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.AdminCreateBrandPosLinkRequest
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.PosLink
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.BrandLinkDefaultUserTokenQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.ShopifySalesChannelBrandSetupJob
import com.faire.shop_integration.syncpos.common.persistence.DbIntegrationPosLinkPointer
import com.faire.shop_integration.syncpos.common.persistence.IntegrationPosLinkPointerQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class AdminCreateBrandPosLinkActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var adminBrandPosLinkService: AdminBrandPosLinkService

    @Inject
    private lateinit var adminCreateBrandPosLinkAction: AdminCreateBrandPosLinkAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    fun `creates a Shopify Sales Channel brand link with prod defaults, advanced to LINKED`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken)
        val userToken = Token.generate<USER>()

        val request = AdminCreateBrandPosLinkRequest(
            brandToken = brandToken.id,
            posType = RetailerPosType.SHOPIFY,
            merchantId = "test-shop",
            accessToken = "test-access-token",
            refreshToken = "test-refresh-token",
        )

        val response = adminBrandPosLinkService.createBrandPosLink(request, userToken)

        assertThat(response.posLinkToken).isNotNull()
        assertThat(response.brandLinkToken).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            assertThat(dbBrandLink.token.id).isEqualTo(response.brandLinkToken)
            assertThat(dbBrandLink.linkState).isEqualTo(DbBrandLink.BrandLinkState.LINKED)

            assertThat(dbBrandLink.automaticProductMatching).isTrue()
            assertThat(dbBrandLink.push_orders).isTrue()
            assertThat(dbBrandLink.pushPrices).isTrue()
            assertThat(dbBrandLink.orderCancellationSyncPreference)
                .isEqualTo(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE)

            val dbPosLink = dbBrandLink.pos_link
            assertThat(dbPosLink.token.id).isEqualTo(response.posLinkToken)
            assertThat(dbPosLink.linkState).isEqualTo(PosLink.PosLinkState.LINKED)
            assertThat(dbPosLink.posType).isEqualTo(RetailerPosType.SHOPIFY)
            assertThat(dbPosLink.merchantId).isEqualTo("test-shop")
            assertThat(dbPosLink.accessTokenOrNull()).isEqualTo("test-access-token")
            assertThat(dbPosLink.accessRefreshTokenOrNull()).isEqualTo("test-refresh-token")
            assertThat(dbPosLink.posSource).isEqualTo(PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            assertThat(dbPosLink.getAbilities()).isEqualTo(DbBrandLink.SHOPIFY_SALES_CHANNEL_DEFAULT_ABILITIES)

            val dbPointer = IntegrationPosLinkPointerQueries.findByMerchantIdAndType(
                session = session,
                merchantId = "test-shop",
                integrationType = DbIntegrationPosLinkPointer.IntegrationType.SHOPIFY_BRAND,
            )!!
            assertThat(dbPointer.posLink.token).isEqualTo(dbPosLink.token)

            val defaultUserInfo = BrandLinkDefaultUserTokenQueries.findDefaultUserToken(session, dbBrandLink.id)!!
            assertThat(defaultUserInfo.userToken).isEqualTo(userToken)
        }

        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()).hasSize(1)
    }

    @Test
    fun `rejects non-Shopify pos types since brands only have Shopify integrations`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken)
        val userToken = Token.generate<USER>()

        val request = AdminCreateBrandPosLinkRequest(
            brandToken = brandToken.id,
            posType = RetailerPosType.SQUARE,
            merchantId = "test-merchant-id",
            accessToken = "test-access-token",
            refreshToken = "test-refresh-token",
        )

        val exception = assertThrows<IllegalStateException> {
            adminBrandPosLinkService.createBrandPosLink(request, userToken)
        }

        assertThat(exception.message).contains("must use SHOPIFY")
    }

    @Test
    fun `rejects creation when brand does not exist`() {
        val brandToken = Token.generate<BRAND>()
        val userToken = Token.generate<USER>()

        val request = AdminCreateBrandPosLinkRequest(
            brandToken = brandToken.id,
            posType = RetailerPosType.SHOPIFY,
            merchantId = "test-shop",
            accessToken = "test-access-token",
            refreshToken = "test-refresh-token",
        )

        assertThrows<Exception> {
            adminBrandPosLinkService.createBrandPosLink(request, userToken)
        }
    }

    @Test
    fun `rejects creation when brand already has active link`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        val userToken = Token.generate<USER>()

        val request = AdminCreateBrandPosLinkRequest(
            brandToken = brandsPosTester.brandToken.id,
            posType = RetailerPosType.SHOPIFY,
            merchantId = "test-merchant-id",
            accessToken = "test-access-token",
            refreshToken = "test-refresh-token",
        )

        val exception = assertThrows<IllegalStateException> {
            adminBrandPosLinkService.createBrandPosLink(request, userToken)
        }

        assertThat(exception.message).contains("already has an active POS link")
    }

    @Test
    fun `rejects creation for a brand blacklisted from being active without creating a pos link`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken)
        testSetupHelper.publishBrandBlacklistEvent(brandToken)

        val request = AdminCreateBrandPosLinkRequest(
            brandToken = brandToken.id,
            posType = RetailerPosType.SHOPIFY,
            merchantId = "test-shop",
            accessToken = "test-access-token",
        )

        assertThatThrownBy {
            adminBrandPosLinkService.createBrandPosLink(request, Token.generate())
        }.isBadRequest("The Faire brand is not eligible to connect to Faire Shopify integration.")

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                IntegrationPosLinkPointerQueries.findByMerchantIdAndType(
                    session = session,
                    merchantId = "test-shop",
                    integrationType = DbIntegrationPosLinkPointer.IntegrationType.SHOPIFY_BRAND,
                ),
            ).isNull()
        }
    }

    @Test
    fun `rejects request without brandToken`() {
        val request = AdminCreateBrandPosLinkRequest(
            posType = RetailerPosType.SHOPIFY,
            merchantId = "test-shop",
            accessToken = "test-access-token",
            refreshToken = "test-refresh-token",
        )

        val exception = assertThrows<IllegalArgumentException> {
            adminCreateBrandPosLinkAction.createPosLink(request)
        }

        assertThat(exception.message).contains("brandToken is required")
    }

    @Test
    fun `rejects request without posType`() {
        val brandToken = Token.generate<BRAND>()

        val request = AdminCreateBrandPosLinkRequest(
            brandToken = brandToken.id,
            merchantId = "test-shop",
            accessToken = "test-access-token",
            refreshToken = "test-refresh-token",
        )

        val exception = assertThrows<IllegalArgumentException> {
            adminCreateBrandPosLinkAction.createPosLink(request)
        }

        assertThat(exception.message).contains("posType is required")
    }

    @Test
    fun `rejects request without merchantId`() {
        val brandToken = Token.generate<BRAND>()

        val request = AdminCreateBrandPosLinkRequest(
            brandToken = brandToken.id,
            posType = RetailerPosType.SHOPIFY,
            accessToken = "test-access-token",
            refreshToken = "test-refresh-token",
        )

        val exception = assertThrows<IllegalArgumentException> {
            adminCreateBrandPosLinkAction.createPosLink(request)
        }

        assertThat(exception.message).contains("merchantId is required")
    }

    @Test
    fun `rejects request without accessToken`() {
        val brandToken = Token.generate<BRAND>()

        val request = AdminCreateBrandPosLinkRequest(
            brandToken = brandToken.id,
            posType = RetailerPosType.SHOPIFY,
            merchantId = "test-shop",
            refreshToken = "test-refresh-token",
        )

        val exception = assertThrows<IllegalArgumentException> {
            adminCreateBrandPosLinkAction.createPosLink(request)
        }

        assertThat(exception.message).contains("accessToken is required")
    }

    @Test
    fun `accepts optional refreshToken`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken)
        val userToken = Token.generate<USER>()

        val request = AdminCreateBrandPosLinkRequest(
            brandToken = brandToken.id,
            posType = RetailerPosType.SHOPIFY,
            merchantId = "test-shop",
            accessToken = "test-access-token",
        )

        adminBrandPosLinkService.createBrandPosLink(request, userToken)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            assertThat(dbBrandLink.pos_link.accessRefreshTokenOrNull()).isNull()
        }
    }
}
