package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class DefaultMinOrderQuantityBackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116, false)
    }

    @Test
    fun `sets the default minimum order quantity to the default case size on every mismatched brand link`() {
        val firstBrandLink = createBrandLink(defaultCaseSize = 6, defaultMinOrderQuantity = 1)
        val secondBrandLink = createBrandLink(defaultCaseSize = 4, defaultMinOrderQuantity = 10)

        backfila.createWetRun<DefaultMinOrderQuantityBackfill>(
            parameters = DefaultMinOrderQuantityBackfill.Params(),
        ).execute()

        assertThat(defaultMinOrderQuantity(firstBrandLink.brandLinkToken)).isEqualTo(6)
        assertThat(defaultMinOrderQuantity(secondBrandLink.brandLinkToken)).isEqualTo(4)
    }

    @Test
    fun `only updates the brand links of the requested brands`() {
        val firstRequestedBrandLink = createBrandLink(defaultCaseSize = 6, defaultMinOrderQuantity = 1)
        val secondRequestedBrandLink = createBrandLink(defaultCaseSize = 4, defaultMinOrderQuantity = 1)
        val otherBrandLink = createBrandLink(defaultCaseSize = 6, defaultMinOrderQuantity = 1)

        backfila.createWetRun<DefaultMinOrderQuantityBackfill>(
            parameters = DefaultMinOrderQuantityBackfill.Params(
                brandTokens = "${firstRequestedBrandLink.brandToken.id}, ${secondRequestedBrandLink.brandToken.id}",
            ),
        ).execute()

        assertThat(defaultMinOrderQuantity(firstRequestedBrandLink.brandLinkToken)).isEqualTo(6)
        assertThat(defaultMinOrderQuantity(secondRequestedBrandLink.brandLinkToken)).isEqualTo(4)
        assertThat(defaultMinOrderQuantity(otherBrandLink.brandLinkToken)).isEqualTo(1)
    }

    @Test
    fun `leaves a brand link whose default minimum order quantity already matches its case size`() {
        val brandLink = createBrandLink(defaultCaseSize = 3, defaultMinOrderQuantity = 3)
        val updatedAtBefore = updatedAt(brandLink.brandLinkToken)
        clock.advance(1L, TimeUnit.DAYS)

        runWetBackfill(brandLink.brandToken)

        assertThat(defaultMinOrderQuantity(brandLink.brandLinkToken)).isEqualTo(3)
        assertThat(updatedAt(brandLink.brandLinkToken)).isEqualTo(updatedAtBefore)
    }

    @Test
    fun `caps the default minimum order quantity at the limit when the case size is above it`() {
        val brandLink = createBrandLink(defaultCaseSize = 2_000_000, defaultMinOrderQuantity = 1)

        runWetBackfill(brandLink.brandToken)

        assertThat(defaultMinOrderQuantity(brandLink.brandLinkToken)).isEqualTo(1_000_000)
    }

    @Test
    fun `skips brands with the default MOQ toggle on`() {
        val brandLink = createBrandLink(defaultCaseSize = 6, defaultMinOrderQuantity = 1)
        settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116, true)

        runWetBackfill(brandLink.brandToken)

        assertThat(defaultMinOrderQuantity(brandLink.brandLinkToken)).isEqualTo(1)
    }

    @Test
    fun `dry run writes nothing`() {
        val brandLink = createBrandLink(defaultCaseSize = 6, defaultMinOrderQuantity = 1)

        backfila.createDryRun<DefaultMinOrderQuantityBackfill>(
            parameters = DefaultMinOrderQuantityBackfill.Params(brandTokens = brandLink.brandToken.id),
        ).execute()

        assertThat(defaultMinOrderQuantity(brandLink.brandLinkToken)).isEqualTo(1)
    }

    private fun runWetBackfill(brandToken: Token<BRAND>) {
        backfila.createWetRun<DefaultMinOrderQuantityBackfill>(
            parameters = DefaultMinOrderQuantityBackfill.Params(brandTokens = brandToken.id),
        ).execute()
    }

    private fun createBrandLink(defaultCaseSize: Int, defaultMinOrderQuantity: Int): BrandLinkFixture {
        val brandToken = Token.generate<BRAND>()
        val brandLinkToken = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .shopifyStoreId("shop-${brandToken.id}")
            .buildBrandTester()
            .brandLinkToken!!
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
            dbBrandLink.defaultCaseSize = defaultCaseSize
            dbBrandLink.defaultMinOrderQuantity = defaultMinOrderQuantity
            session.update(dbBrandLink)
        }
        return BrandLinkFixture(brandToken = brandToken, brandLinkToken = brandLinkToken)
    }

    private fun defaultMinOrderQuantity(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>): Int {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findByToken(session, brandLinkToken).defaultMinOrderQuantity
        }
    }

    private fun updatedAt(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>): DateTime {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findByToken(session, brandLinkToken).updatedAt
        }
    }

    private data class BrandLinkFixture(
        val brandToken: Token<BRAND>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    )
}
