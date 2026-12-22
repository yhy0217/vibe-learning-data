package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.syncpos.common.UnlinkReason
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class BrandActiveShopifyIntegrationCacheHibernateListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var cache: BrandActiveShopifyIntegrationCache

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandPosTester: BrandsPosTester
    private lateinit var brandToken: Token<TokenType.BRAND>
    private lateinit var brandLinkToken: Token<RETAILER_POS_BRAND_LINK>

    @BeforeEach
    fun setUp() {
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandPosTester.brandToken
        brandLinkToken = brandPosTester.brandLinkToken!!
    }

    @Test
    fun `cache is invalidated when DbBrandLink linkState changes directly`() {
        assertBrandLinkState(brandLinkToken, BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLinkState.LINKED)
        // Prime cache value as true
        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isTrue()

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }

        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isFalse()
    }

    @Test
    fun `cache is invalidated when DbPosLink linkState changes directly`() {
        assertBrandLinkState(brandLinkToken, BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLinkState.LINKED)
        // Prime cache value as true
        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isTrue()

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandPosTester.posLinkToken!!)
            dbPosLink.unlink(now = clock.currentInstant(), reason = UnlinkReason.UNLINKED_BY_USER, invalidateCredentials = false)
            session.update(dbPosLink)
        }

        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isFalse()
    }

    @Test
    fun `cache is invalidated when DbBrandLink and DbPosLink linkState both change in the same transaction`() {
        assertBrandLinkState(brandLinkToken, BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLinkState.LINKED)
        // Prime cache as true
        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isTrue()

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)

            val dbPosLink = PosLinkQueries.findByToken(session, brandPosTester.posLinkToken!!)
            dbPosLink.unlink(now = clock.currentInstant(), reason = UnlinkReason.UNLINKED_BY_USER, invalidateCredentials = false)
            session.update(dbPosLink)
        }

        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isFalse()
    }

    @Test
    fun `cache is invalidated after brand installs Shopify integration`() {
        val brandToken = Token.generate<TokenType.BRAND>()
        // Prime cache value as false
        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isFalse()

        // Trigger the install flow
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get()
            .brand(brandToken)
            .shopifyStoreId("pos-merchant-id-2")
            .completeIntegrationOnboarding()
            .buildBrandTester()

        assertBrandLinkState(brandPosTester.brandLinkToken!!, BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLinkState.LINKED)
        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isTrue()
    }

    @Test
    fun `cache is invalidated after brand link is unlinked`() {
        assertBrandLinkState(brandLinkToken, BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLinkState.LINKED)
        // Prime cache value as true
        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isTrue()

        brandPosTester.unlinkShopifySalesChannel()

        assertBrandLinkState(brandLinkToken, BrandLinkState.UNLINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLinkState.LINKING)
        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isFalse()
    }

    @Test
    fun `cache is invalidated after pos is unlinked`() {
        assertBrandLinkState(brandLinkToken, BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLinkState.LINKED)
        // Prime cache value as true
        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isTrue()

        brandPosTester.unlinkPos()

        assertBrandLinkState(brandLinkToken, BrandLinkState.UNLINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLinkState.UNLINKED)
        assertThat(cache.hasActiveShopifyIntegration(brandToken)).isFalse()
    }

    private fun assertBrandLinkState(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>, expected: BrandLinkState) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandLinkQueries.findByToken(session, brandLinkToken).linkState).isEqualTo(expected)
        }
    }

    private fun assertPosLinkState(posLinkToken: Token<RETAILER_POS_LINK>, expected: PosLinkState) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(PosLinkQueries.findByToken(session, posLinkToken).linkState).isEqualTo(expected)
        }
    }
}
