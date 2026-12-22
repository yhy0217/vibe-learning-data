package com.faire.shop_integration.faire.brand

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandLinkState
import com.faire.shop_integration.faire.brand.admin.AdminGetBrandSummaryAction
import com.faire.shop_integration.link.brand.BrandLinkQueries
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
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class AdminGetBrandSummaryTimestampsTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var adminGetBrandSummaryAction: AdminGetBrandSummaryAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: String

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken.id
    }

    @Test
    fun `admin get brand summary returns content sync field enabled timestamps`() {
        val base = clock.currentInstant()
        // Distinct instant per field so a wrong-field mapping fails.
        val nameAt = base
        val descriptionAt = base.plusMillis(1)
        val imagesAt = base.plusMillis(2)
        val skuAt = base.plusMillis(3)
        val upcAt = base.plusMillis(4)
        val harmonizedSystemCodeAt = base.plusMillis(5)
        val weightAt = base.plusMillis(6)
        val countryOfOriginAt = base.plusMillis(7)

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken.toToken())!!
            dbBrandLink.enablePushNames(nameAt)
            dbBrandLink.enablePushDescriptions(descriptionAt)
            dbBrandLink.enablePushImages(imagesAt)
            dbBrandLink.enablePushSku(skuAt)
            dbBrandLink.enablePushUpc(upcAt)
            dbBrandLink.enablePushHarmonizedSystemCode(harmonizedSystemCodeAt)
            dbBrandLink.enablePushWeight(weightAt)
            dbBrandLink.enablePushCountryOfOrigin(countryOfOriginAt)
            session.update(dbBrandLink)
        }

        val timestamps = adminGetBrandSummaryAction.handleRequest(brandToken).contentSyncFieldEnabledTimestamps

        assertThat(timestamps?.nameEnabledAt).isEqualTo(nameAt.toEpochMilli())
        assertThat(timestamps?.descriptionEnabledAt).isEqualTo(descriptionAt.toEpochMilli())
        assertThat(timestamps?.imagesEnabledAt).isEqualTo(imagesAt.toEpochMilli())
        assertThat(timestamps?.skuEnabledAt).isEqualTo(skuAt.toEpochMilli())
        assertThat(timestamps?.upcEnabledAt).isEqualTo(upcAt.toEpochMilli())
        assertThat(timestamps?.harmonizedSystemCodeEnabledAt).isEqualTo(harmonizedSystemCodeAt.toEpochMilli())
        assertThat(timestamps?.weightEnabledAt).isEqualTo(weightAt.toEpochMilli())
        assertThat(timestamps?.countryOfOriginEnabledAt).isEqualTo(countryOfOriginAt.toEpochMilli())
    }

    @Test
    fun `admin get brand summary returns no content sync field enabled timestamps for unlinked brand`() {
        val nameAt = clock.currentInstant()
        val descriptionAt = nameAt.plusMillis(1)

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken.toToken())!!
            dbBrandLink.enablePushNames(nameAt)
            dbBrandLink.enablePushDescriptions(descriptionAt)
            session.update(dbBrandLink)
        }

        // Unlink clears the content sync flags and their enabled-at timestamps.
        brandsPosTester.unlinkShopifySalesChannel()

        val response = adminGetBrandSummaryAction.handleRequest(brandToken)

        assertThat(response.summary?.brandLinkState).isEqualTo(BrandLinkState.BRAND_LINK_UNLINKED)
        assertThat(response.contentSyncFieldEnabledTimestamps).isNull()
    }
}
