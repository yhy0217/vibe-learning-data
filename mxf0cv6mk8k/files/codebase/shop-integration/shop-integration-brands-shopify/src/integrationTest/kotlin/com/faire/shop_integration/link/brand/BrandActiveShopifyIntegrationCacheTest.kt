package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.shop_integration.PosLink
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
internal class BrandActiveShopifyIntegrationCacheTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var cache: BrandActiveShopifyIntegrationCache

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    private lateinit var brandPosTester: BrandsPosTester
    private lateinit var brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>

    @BeforeEach
    fun setUp() {
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkToken = brandPosTester.brandLinkToken!!
    }

    @Test
    fun `returns true when brand has active Shopify integration`() {
        assertBrandLinkState(brandLinkToken, DbBrandLink.BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLink.PosLinkState.LINKED)
        assertThat(cache.hasActiveShopifyIntegration(brandPosTester.brandToken)).isTrue()
    }

    @Test
    fun `returns true when brand link is LINKING and pos link is LINKED`() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)

            val dbPosLink = PosLinkQueries.findByToken(session, brandPosTester.posLinkToken!!)
            dbPosLink.moveFromLinkedToLinkingState()
            session.update(dbPosLink)

            dbBrandLink.moveToLinkingState()
            session.update(dbBrandLink)

            dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())
            session.update(dbPosLink)
        }

        assertBrandLinkState(brandLinkToken, DbBrandLink.BrandLinkState.LINKING)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLink.PosLinkState.LINKED)
        assertThat(cache.hasActiveShopifyIntegration(brandPosTester.brandToken)).isTrue()
    }

    @Test
    fun `returns false when brand has no Shopify integration`() {
        assertThat(cache.hasActiveShopifyIntegration(Token.generate<BRAND>())).isFalse()
    }

    @Test
    fun `returns true when brand link is LINKED but pos link is LINKING`() {
        assertBrandLinkState(brandLinkToken, DbBrandLink.BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLink.PosLinkState.LINKED)

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandPosTester.posLinkToken!!)
            dbPosLink.moveFromLinkedToLinkingState()
            session.update(dbPosLink)
        }

        assertBrandLinkState(brandLinkToken, DbBrandLink.BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLink.PosLinkState.LINKING)
        assertThat(cache.hasActiveShopifyIntegration(brandPosTester.brandToken)).isTrue()
    }

    @Test
    fun `returns true when brand link and pos link are both LINKING`() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)

            val dbPosLink = PosLinkQueries.findByToken(session, brandPosTester.posLinkToken!!)
            dbPosLink.moveFromLinkedToLinkingState()
            session.update(dbPosLink)

            dbBrandLink.moveToLinkingState()
            session.update(dbBrandLink)
        }

        assertBrandLinkState(brandLinkToken, DbBrandLink.BrandLinkState.LINKING)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLink.PosLinkState.LINKING)
        assertThat(cache.hasActiveShopifyIntegration(brandPosTester.brandToken)).isTrue()
    }

    @Test
    fun `returns false when unlinking the shopify sales channel`() {
        assertBrandLinkState(brandLinkToken, DbBrandLink.BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLink.PosLinkState.LINKED)

        brandPosTester.unlinkShopifySalesChannel()

        assertBrandLinkState(brandLinkToken, DbBrandLink.BrandLinkState.UNLINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLink.PosLinkState.LINKING)
        assertThat(cache.hasActiveShopifyIntegration(brandPosTester.brandToken)).isFalse()
    }

    @Test
    fun `returns false when uninstalling the shopify sales channel`() {
        assertBrandLinkState(brandLinkToken, DbBrandLink.BrandLinkState.LINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLink.PosLinkState.LINKED)

        brandPosTester.unlinkPos()

        assertBrandLinkState(brandLinkToken, DbBrandLink.BrandLinkState.UNLINKED)
        assertPosLinkState(brandPosTester.posLinkToken!!, PosLink.PosLinkState.UNLINKED)
        assertThat(cache.hasActiveShopifyIntegration(brandPosTester.brandToken)).isFalse()
    }

    private fun assertBrandLinkState(brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>, expected: DbBrandLink.BrandLinkState) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandLinkQueries.findByToken(session, brandLinkToken).linkState).isEqualTo(expected)
        }
    }

    private fun assertPosLinkState(posLinkToken: Token<TokenType.RETAILER_POS_LINK>, expected: PosLink.PosLinkState) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(PosLinkQueries.findByToken(session, posLinkToken).linkState).isEqualTo(expected)
        }
    }
}
