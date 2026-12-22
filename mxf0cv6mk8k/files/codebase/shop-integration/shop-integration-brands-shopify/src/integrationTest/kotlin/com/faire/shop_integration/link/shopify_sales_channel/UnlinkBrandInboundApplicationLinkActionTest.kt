package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.api.isBadRequest
import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.link.brand.BrandInboundApplicationLinkQueries
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink.BrandInboundApplicationLinkState.LINKED
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink.BrandInboundApplicationLinkState.UNLINKED
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.shopify_sales_channel.UnlinkBrandInboundApplicationLinkAction
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.NonUniqueResultException
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UnlinkBrandInboundApplicationLinkActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory

    @Inject
    private lateinit var unlinkBrandInboundApplicationLinkAction: UnlinkBrandInboundApplicationLinkAction

    private val shopifyStoreId = ShopifyStoreId.fromMerchantId("fake-shopify-id")

    @Test
    fun `unlink null Application will raise exception`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId.merchantId)
        assertThatThrownBy {
            unlinkBrandInboundApplicationLinkAction.unlinkApplicationByPosLinkToken(shopifyStoreId)
        }.isBadRequest("no brand inbound application to unlink")
    }

    @Test
    fun `unlink two Applications will throw exception`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId.merchantId)
        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId)!!.token
        }
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            brandInboundApplicationLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                applicationToken = Token.generate(),
            )
            brandInboundApplicationLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                applicationToken = Token.generate(),
            )
        }
        assertThatThrownBy {
            unlinkBrandInboundApplicationLinkAction.unlinkApplicationByPosLinkToken(shopifyStoreId)
        }.isInstanceOf<NonUniqueResultException>()
    }

    @Test
    fun `unlink Application`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId.merchantId)
        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId)!!.token
        }
        val brandInboundApplicationToken = transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbApplicationLink = brandInboundApplicationLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                applicationToken = Token.generate(),
            )
            assertThat(dbApplicationLink.linkState).isEqualTo(LINKED)
            dbApplicationLink.brandInboundApplicationToken
        }
        unlinkBrandInboundApplicationLinkAction.unlinkApplicationByPosLinkToken(shopifyStoreId)
        transactor.callPrimaryReadOnly { session ->
            val dbApplicationLink = BrandInboundApplicationLinkQueries.findByInboundApplicationToken(
                session = session,
                token = brandInboundApplicationToken,
            )
            assertThat(dbApplicationLink.linkState).isEqualTo(UNLINKED)
        }
    }
}
