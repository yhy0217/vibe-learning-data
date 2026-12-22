package com.faire.shop_integration.link.brand

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.widget.FaireDirectShopifyWidgetSettingService
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJob.Reason.BRAND_REJECTED_FOR_FRAUD
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.DecoyBrandLinkSeeder
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SECOND_TEST_SHOP_ID = "shopify-second-test-store"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandLinkLifecycleBrandLinkBaselineTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var unlinkHandler: UnlinkBrandShopifySalesChannelJobHandler

    @Inject
    private lateinit var brandLinkManager: BrandLinkManager

    @Inject
    private lateinit var brandLinkScoping: BrandLinkScoping

    @Inject
    private lateinit var widgetSettingService: FaireDirectShopifyWidgetSettingService

    @Inject
    private lateinit var shopifyBrandOAuthService: ShopifyBrandOAuthService

    @Inject
    private lateinit var decoyBrandLinkSeeder: DecoyBrandLinkSeeder

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()

    private lateinit var olderPosLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var newerPosLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var olderBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>
    private lateinit var newerBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>

    @BeforeEach
    fun setUp() {
        testSetupHelper.createBrand(brandToken = brandToken)
        val now = clock.currentDateTime()
        olderPosLinkToken = decoyBrandLinkSeeder.seedActiveLink(brandToken, DEFAULT_TEST_SHOP_ID, now.minusHours(2))
        newerPosLinkToken = decoyBrandLinkSeeder.seedActiveLink(brandToken, SECOND_TEST_SHOP_ID, now.minusHours(1))
        olderBrandLinkToken = decoyBrandLinkSeeder.brandLinkToken(olderPosLinkToken)
        newerBrandLinkToken = decoyBrandLinkSeeder.brandLinkToken(newerPosLinkToken)
    }

    @Test
    fun `an unlink queued for one of two active links is skipped and leaves both linked`() {
        val jobRun = unlinkHandler.handle(unlinkJob(listOf(olderBrandLinkToken)))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(activeBrandLinkTokens()).containsExactlyInAnyOrder(
            olderBrandLinkToken,
            newerBrandLinkToken,
        )
    }

    @Test
    fun `an unlink queued for every active link unlinks all of them`() {
        val jobRun = unlinkHandler.handle(
            unlinkJob(listOf(olderBrandLinkToken, newerBrandLinkToken)),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(activeBrandLinkTokens()).isEmpty()
    }

    @Test
    fun `a setup retry for a brand with two failed links republishes setup for the most recently updated link`() {
        val now = clock.currentDateTime()
        decoyBrandLinkSeeder.markSetupFailed(newerPosLinkToken, now.minusHours(2))
        decoyBrandLinkSeeder.markSetupFailed(olderPosLinkToken, now.minusHours(1))

        brandLinkScoping.inFaireBrandScope(brandToken, useReplica = false) {
            brandLinkManager.retrySetupJob()
        }

        with(jobPublisher.takePublishedJobs<ShopifySalesChannelBrandSetupJob>().single()) {
            assertThat(identifierToken).isEqualTo(olderBrandLinkToken)
            assertThat(relink).isTrue()
        }
    }

    @Test
    fun `the widget proxy check does not find a link that is still linking`() {
        assertThatThrownBy {
            widgetSettingService.isAppProxyAvailableByMerchantId(
                merchantId = DEFAULT_TEST_SHOP_ID,
                previewBrandToken = null,
                configurableWholesaleStorefront = false,
            )
        }.isNotFound("No active brand link found for merchant id $DEFAULT_TEST_SHOP_ID")
    }

    @Test
    fun `the widget proxy check finds a linked link and reports the proxy as not enabled`() {
        decoyBrandLinkSeeder.moveToLinked(olderPosLinkToken)

        val available = widgetSettingService.isAppProxyAvailableByMerchantId(
            merchantId = DEFAULT_TEST_SHOP_ID,
            previewBrandToken = null,
            configurableWholesaleStorefront = false,
        )

        assertThat(available).isFalse()
    }

    @Test
    fun `an OAuth relink rejects a store whose link is still linking`() {
        assertThatThrownBy {
            shopifyBrandOAuthService.maybeRelinkPosLink(
                ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID),
                LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = DEFAULT_TEST_SHOP_ID,
                    accessToken = "access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = setOf(),
                    appInstalledAt = null,
                ),
            )
        }.isBadRequest("No integration pos link for shopifyStoreId ${ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)}")
    }

    @Test
    fun `the migration reauth lookup needs both the brand link and the pos link to be linked`() {
        assertThat(findLinkedForMigrationReauth(DEFAULT_TEST_SHOP_ID)).isNull()

        decoyBrandLinkSeeder.moveToLinked(olderPosLinkToken)

        assertThat(findLinkedForMigrationReauth(DEFAULT_TEST_SHOP_ID)).isEqualTo(olderBrandLinkToken)
        assertThat(findLinkedForMigrationReauth(SECOND_TEST_SHOP_ID)).isNull()
    }

    @Test
    fun `the migration reauth lookup does not find a link whose pos link is the only linked one`() {
        decoyBrandLinkSeeder.movePosLinkToLinked(olderPosLinkToken)

        assertThat(findLinkedForMigrationReauth(DEFAULT_TEST_SHOP_ID)).isNull()
    }

    @Test
    fun `the migration reauth lookup does not find a linked brand link whose pos link is still linking`() {
        decoyBrandLinkSeeder.moveBrandLinkToLinkedWhilePosLinkStaysLinking(olderPosLinkToken)

        assertThat(findLinkedForMigrationReauth(DEFAULT_TEST_SHOP_ID)).isNull()
    }

    private fun findLinkedForMigrationReauth(merchantId: String): Token<RETAILER_POS_BRAND_LINK>? {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findLinkedBrandLinkForLinkedPosLinkByMerchantId(
                session = session,
                posType = SHOPIFY,
                posSource = SHOPIFY_SALES_CHANNEL_BRAND,
                merchantId = ShopifyStoreId.fromMerchantId(merchantId).merchantId,
            )?.token
        }
    }

    private fun unlinkJob(
        brandLinkTokens: List<Token<RETAILER_POS_BRAND_LINK>>,
    ): UnlinkBrandShopifySalesChannelJob = UnlinkBrandShopifySalesChannelJob(
        brandToken = brandToken,
        brandLinkTokens = brandLinkTokens,
        reason = BRAND_REJECTED_FOR_FRAUD,
    )

    private fun activeBrandLinkTokens(): List<Token<RETAILER_POS_BRAND_LINK>> {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findAllActiveByBrandToken(session, brandToken).map { it.token }
        }
    }
}
