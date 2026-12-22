package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.link.brand.TemporaryPosLinkKeyCache
import com.faire.shop_integration.link.brand.TemporaryPosLinkKeyCache.Companion.TEMPORARY_POS_LINK_KEY_PREFIX
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.shopify_sales_channel.GetTemporaryPosLinkKeyAction
import com.faire.shop_integration.syncpos.common.persistence.DbPosLinkTable
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.exceptions.BadRequestException
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetTemporaryPosLinkKeyActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var getTemporaryPosLinkKeyAction: GetTemporaryPosLinkKeyAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var temporaryPosLinkKeyCache: TemporaryPosLinkKeyCache

    private val shopifyStoreId = ShopifyStoreId.fromMerchantId("fake-shopify-id")

    @Test
    fun `get temp pos key`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId.merchantId)
        val tempKey = getTemporaryPosLinkKeyAction.generateTemporaryPosLinkKey(shopifyStoreId)
        assertThat(tempKey).startsWith(TEMPORARY_POS_LINK_KEY_PREFIX)

        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId)!!.token
        }
        assertThat(temporaryPosLinkKeyCache.readCacheValue(tempKey)).isEqualTo(posLinkToken)
    }

    @Test
    fun `get temp pos key action throws not found when active pos link is not found for shopify store id`() {
        assertThatThrownBy {
            getTemporaryPosLinkKeyAction.generateTemporaryPosLinkKey(shopifyStoreId)
        }.isInstanceOf<EntityNotFoundException>().hasMessage("Active PosLink not found for merchantId=$shopifyStoreId")
    }

    @Test
    fun `get temp pos key action throws bad request when active pos link is LINKED`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId.merchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandPosTester.brandToken, shopifyStoreId.merchantId)

        assertPosLinkState(shopifyStoreId, PosLinkState.LINKED)

        assertThatThrownBy {
            getTemporaryPosLinkKeyAction.generateTemporaryPosLinkKey(shopifyStoreId)
        }.isInstanceOf<BadRequestException>().hasMessage("PosLink for merchantId=$shopifyStoreId is not in LINKING state")
    }

    @Test
    fun `get temp pos key action throws bad request when active pos link is UNLINKED`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId.merchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandPosTester.brandToken, shopifyStoreId.merchantId)
        brandPosTester.unlinkPos()

        assertPosLinkState(shopifyStoreId, PosLinkState.UNLINKED)

        assertThatThrownBy {
            getTemporaryPosLinkKeyAction.generateTemporaryPosLinkKey(shopifyStoreId)
        }.isInstanceOf<BadRequestException>().hasMessage("PosLink for merchantId=$shopifyStoreId is not in LINKING state")
    }

    private fun assertPosLinkState(shopifyStoreId: ShopifyStoreId, expectedState: PosLinkState) {
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val posLink = session.createYawnCriteria(DbPosLinkTable) { posLinks ->
                addEq(posLinks.merchantId, shopifyStoreId.merchantId)
            }.uniqueResult()
            assertThat(posLink?.linkState).isEqualTo(expectedState)
        }
    }
}
