package com.faire.shop_integration.link.brand

import com.faire.cluster.lock.LockAcquisitionResult
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.BrandLinkSetupStage.COMPLETED
import com.faire.shop_integration.BrandLinkSetupStage.FAILED
import com.faire.shop_integration.BrandLinkSetupStage.MATCHING
import com.faire.shop_integration.BrandLinkSetupStage.NOT_STARTED
import com.faire.shop_integration.BrandLinkSetupStage.PULLING_FROM_FAIRE
import com.faire.shop_integration.BrandLinkSetupStage.PULLING_FROM_POS
import com.faire.shop_integration.BrandLinkSetupStage.STARTED
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.PosLinker
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifySalesChannelBrandSetupJobHandlerDeadLetterTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: ShopifySalesChannelBrandSetupJobHandler

    @Inject
    private lateinit var brandLinkManager: BrandLinkManager

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinker: PosLinker

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private val brandToken: Token<BRAND> = Token.generate()
    private val userToken: Token<USER> = Token.generate()

    @BeforeEach
    fun setUp() {
        jobPublisher.runJobs(false)
    }

    @Test
    fun `marks the setup FAILED when no run holds the lock`() {
        val brandLinkToken = linkBrandToShopifySalesChannel()
        assertThat(linkStatus().setupStage).isEqualTo(NOT_STARTED)

        deadLetter(brandLinkToken)

        with(linkStatus()) {
            assertThat(linkState).isEqualTo(BrandLinkState.LINKING)
            assertThat(setupStage).isEqualTo(FAILED)
        }
    }

    @Test
    fun `leaves the setup FAILED when it already is`() {
        val brandLinkToken = linkBrandToShopifySalesChannel()
        deadLetter(brandLinkToken)

        deadLetter(brandLinkToken)

        with(linkStatus()) {
            assertThat(linkState).isEqualTo(BrandLinkState.LINKING)
            assertThat(setupStage).isEqualTo(FAILED)
        }
    }

    @Test
    fun `leaves an in-progress setup alone while another run holds the lock`() {
        val brandLinkToken = linkBrandToShopifySalesChannel()
        advanceSetupThrough(STARTED, PULLING_FROM_POS)

        val acquisition = refreshableGlobalLock.tryAcquire(
            lockName = ShopifySalesChannelBrandSetupJobHandler.lockNameFor(brandLinkToken),
            lockDuration = 5.minutes,
        ) {
            deadLetter(brandLinkToken)
        }

        assertThat(acquisition).isInstanceOf(LockAcquisitionResult.Held::class.java)
        with(linkStatus()) {
            assertThat(linkState).isEqualTo(BrandLinkState.LINKING)
            assertThat(setupStage).isEqualTo(PULLING_FROM_POS)
        }
    }

    @Test
    fun `leaves a completed setup alone`() {
        val brandLinkToken = linkBrandToShopifySalesChannel()
        completeSetup()

        deadLetter(brandLinkToken)

        with(linkStatus()) {
            assertThat(linkState).isEqualTo(BrandLinkState.LINKED)
            assertThat(setupStage).isEqualTo(COMPLETED)
        }
    }

    private fun deadLetter(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>) {
        handler.onDeadLettered(
            ShopifySalesChannelBrandSetupJob(brandLinkToken, relink = false),
            JobRun.abort("Job failed after max retries"),
            JobHandler.DeadLetterMetricTags(
                productArea = ProductArea.BRAND_SHOPIFY_SETUP,
                jobPriority = JobPriority.NORMAL,
            ),
        )
    }

    private fun linkBrandToShopifySalesChannel(): Token<RETAILER_POS_BRAND_LINK> {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID),
            userToken = userToken,
        )
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!.token
        }
    }

    private fun advanceSetupThrough(vararg stages: BrandLinkSetupStage) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            for (stage in stages) { dbBrandLink.advanceSetupStage(stage) }
        }
    }

    private fun completeSetup() {
        advanceSetupThrough(STARTED, PULLING_FROM_POS, PULLING_FROM_FAIRE, MATCHING, COMPLETED)
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            posLinker.advanceStateFromLinkingToLinked(session, dbBrandLink.pos_link)
            dbBrandLink.moveToLinkedState()
        }
    }

    private fun linkStatus(): LinkStatus {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            LinkStatus(linkState = dbBrandLink.linkState, setupStage = dbBrandLink.setupStage)
        }
    }

    private data class LinkStatus(
        val linkState: BrandLinkState,
        val setupStage: BrandLinkSetupStage,
    )
}
