package com.faire.shop_integration.link

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shop_integration.link.brand.BrandInboundApplicationLinkQueries
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink.BrandInboundApplicationLinkState.LINKED
import com.faire.shop_integration.link.brand.TemporaryPosLinkKeyCache
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private val SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId("shopify-test-store")

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandInboundApplicationLinkingTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory

    @Inject
    private lateinit var temporaryPosLinkKeyCache: TemporaryPosLinkKeyCache

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setup() {
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_STORE_ID.merchantId)
    }

    @Test
    fun `test read and write from DbBrandInboundApplicationLink`() {
        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findActivePosLink(session, SHOPIFY_STORE_ID)!!
            val applicationLink = brandInboundApplicationLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                applicationToken = Token.generate(),
            )

            with(
                BrandInboundApplicationLinkQueries.findByInboundApplicationToken(
                    session = session,
                    token = applicationLink.brandInboundApplicationToken,
                ),
            ) {
                assertThat(posLink).isEqualTo(applicationLink.posLink)
                assertThat(brandInboundApplicationToken).isEqualTo(applicationLink.brandInboundApplicationToken)
                assertThat(linkState).isEqualTo(LINKED)
            }
        }
    }

    @Test
    fun `test set and read from TemporaryPosLinkKeyCache`() {
        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.findActivePosLink(session, SHOPIFY_STORE_ID)!!.token
        }
        val tempKey = temporaryPosLinkKeyCache.generateTemporaryPosLinkKey(posLinkToken)
        assertThat(temporaryPosLinkKeyCache.readCacheValue(tempKey)).isEqualTo(posLinkToken)

        // temporaryKey will expire after 2 hours
        clock.advance(3, TimeUnit.HOURS)
        assertThat(temporaryPosLinkKeyCache.readCacheValue(tempKey)).isNull()
    }
}
