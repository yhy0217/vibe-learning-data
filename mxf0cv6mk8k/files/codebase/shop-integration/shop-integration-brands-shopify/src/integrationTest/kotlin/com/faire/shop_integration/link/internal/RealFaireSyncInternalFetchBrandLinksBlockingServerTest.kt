package com.faire.shop_integration.link.internal

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pos.internal.FaireSyncInternalFetchBrandLinksRequest
import com.faire.retailers.pos.internal.FaireSyncInternalFetchBrandLinksResponse
import com.faire.shop_integration.PosLink
import com.faire.shop_integration.PosLink.PosLinkState.LINKED
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SQUARE
import com.faire.shop_integration.logging.LoggerExtensions.testAction
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class RealFaireSyncInternalFetchBrandLinksBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var realFaireSyncInternalFetchBrandLinksBlockingServer:
        RealFaireSyncInternalFetchBrandLinksBlockingServer

    @Test
    fun `brand without SHOPIFY integration returns UNLINKED state`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        assertThat(brandsPosTester.fetchBrandPosLinks(SHOPIFY)).isEmpty()
        assertThat(brandsPosTester.fetchBrandPosLinks()).isEmpty()
    }

    @Test
    fun `calling by a retailer should throw bad request`() {
        assertThatThrownBy {
            directlyCallFetchBrandPosLinks(
                brandToken = Token.generate<RETAILER>().id,
                requestTypes = listOf(),
            )
        }.isBadRequest().hasMessageEndingWith("is not a valid BRAND token")
    }

    @Test
    fun `brand with one integration (SHOPIFY) returns no value for other integration (SQUARE)`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        assertThat(brandsPosTester.fetchBrandPosLinks(SQUARE)).isEmpty()

        // Fetching all types captures SHOPIFY
        with(brandsPosTester.fetchBrandPosLinks().single()) {
            assertThat(posType).isEqualTo(SHOPIFY)
            assertThat(state).isEqualTo(LINKED)
        }
        with(brandsPosTester.fetchBrandPosLinks(SQUARE, SHOPIFY).single()) {
            assertThat(posType).isEqualTo(SHOPIFY)
            assertThat(state).isEqualTo(LINKED)
        }
    }

    @Test
    fun `brand with SHOPIFY integration returns SHOPIFY`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        with(brandsPosTester.fetchBrandPosLinks().single()) {
            assertThat(posType).isEqualTo(SHOPIFY)
            assertThat(state).isEqualTo(LINKED)
        }

        with(brandsPosTester.fetchBrandPosLinks(SHOPIFY).single()) {
            assertThat(posType).isEqualTo(SHOPIFY)
            assertThat(state).isEqualTo(LINKED)
        }

        with(brandsPosTester.fetchBrandPosLinks(SQUARE, SHOPIFY).single()) {
            assertThat(posType).isEqualTo(SHOPIFY)
            assertThat(state).isEqualTo(LINKED)
        }
    }

    private fun BrandsPosTester.fetchBrandPosLinks(
        vararg requestTypes: RetailerPosType,
    ): List<PosLink> {
        Logger.getLogger(ProductArea.FAIRESYNC).testAction { "Fetch Brand PosLinks" }

        return directlyCallFetchBrandPosLinks(
            brandToken = brandToken.id,
            requestTypes = requestTypes.toList(),
        ).posLinks
    }

    private fun directlyCallFetchBrandPosLinks(
        brandToken: String,
        requestTypes: List<RetailerPosType>,
    ): FaireSyncInternalFetchBrandLinksResponse {
        return realFaireSyncInternalFetchBrandLinksBlockingServer.FetchBrandPosLinks(
            FaireSyncInternalFetchBrandLinksRequest(
                brandToken = brandToken,
                requestTypes = requestTypes,
            ),
        )
    }
}
