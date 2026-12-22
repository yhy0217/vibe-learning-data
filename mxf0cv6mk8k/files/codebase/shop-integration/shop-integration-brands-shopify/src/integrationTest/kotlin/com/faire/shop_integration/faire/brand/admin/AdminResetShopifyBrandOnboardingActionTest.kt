package com.faire.shop_integration.faire.brand.admin

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.ResetShopifyBrandOnboardingRequest
import com.faire.shop_integration.ResetShopifyBrandOnboardingResponse
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.ShopifySalesChannelBrandSetupJob
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHOPIFY_STORE_ID = "fake-shopify-store"
private const val REASON = "Customer support requested reset after failed integration"
private const val REASON_TICKET_URL = "https://fairewholesale.atlassian.net/browse/FD-123456"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminResetShopifyBrandOnboardingActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var adminResetShopifyBrandOnboardingAction: AdminResetShopifyBrandOnboardingAction

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobRunResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        brandToken = brandsPosTester.brandToken

        jobPublisher.runJobs(false)
        brandsPosTester.setAccessToken(shopifyAppLinker.installSalesChannelApp(SHOPIFY_STORE_ID))
        brandsPosTester.posLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(brandToken, SHOPIFY_STORE_ID)
        brandsPosTester.completeIntegrationOnboarding()
        jobPublisher.clearJobs<ShopifySalesChannelBrandSetupJob>()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `reset onboarding resets integration onboarding stage, leaves setup stage failed and publishes relink job`() {
        markSetupStageFailed()

        val response = resetOnboarding(
            brandToken = brandToken,
            reason = REASON,
            reasonTicketUrl = REASON_TICKET_URL,
        )

        assertThat(response).isEqualTo(ResetShopifyBrandOnboardingResponse())

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            assertThat(dbBrandLink.setupStage).isEqualTo(BrandLinkSetupStage.FAILED)
            assertThat(dbBrandLink.integrationOnboardingStage).isEqualTo(IntegrationOnboardingStage.NOT_STARTED)
        }

        val publishedJobs = jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs[0]) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(relink).isTrue()
        }

        val logEntry = TestInfoAppender.takeLastEntryContaining { logData ->
            logData.message.contains("Admin reset Shopify brand onboarding")
        }
        assertThat(logEntry).isNotNull()
        assertThat(logEntry!!.message).contains(brandToken.toString())
        assertThat(logEntry.message).contains(REASON)
        assertThat(logEntry.message).contains(REASON_TICKET_URL)
    }

    @Test
    fun `relink job published by reset onboarding completes the initial setup`() {
        markSetupStageFailed()

        resetOnboarding(
            brandToken = brandToken,
            reason = REASON,
            reasonTicketUrl = REASON_TICKET_URL,
        )

        jobRunResultsTracker.trackResultsFor<ShopifySalesChannelBrandSetupJob>()
        jobPublisher.processJobOfType<ShopifySalesChannelBrandSetupJob>()

        assertThat(jobRunResultsTracker.getJobRunResults<ShopifySalesChannelBrandSetupJob>().single().state)
            .isEqualTo(RunState.DONE)
        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.LINKED)
            assertThat(setupStage).isEqualTo(BrandLinkSetupStage.COMPLETED)
        }
    }

    @Test
    fun `reset onboarding throws bad request when the initial setup already completed`() {
        completeInitialSetup()
        markSetupStageFailed()

        assertThatThrownBy {
            resetOnboarding(
                brandToken = brandToken,
                reason = REASON,
                reasonTicketUrl = REASON_TICKET_URL,
            )
        }.isBadRequest("Cannot reset onboarding: the initial setup already completed")

        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()).isEmpty()
    }

    @Test
    fun `reset onboarding throws bad request when reason is blank`() {
        markSetupStageFailed()

        assertThatThrownBy {
            resetOnboarding(
                brandToken = brandToken,
                reason = "",
                reasonTicketUrl = REASON_TICKET_URL,
            )
        }.isBadRequest()

        assertSetupStageUnchanged()
        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()).isEmpty()
    }

    @Test
    fun `reset onboarding throws bad request when reason is missing`() {
        markSetupStageFailed()

        assertThatThrownBy {
            resetOnboarding(
                brandToken = brandToken,
                reason = null,
                reasonTicketUrl = REASON_TICKET_URL,
            )
        }.isBadRequest()

        assertSetupStageUnchanged()
        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()).isEmpty()
    }

    @Test
    fun `reset onboarding throws bad request when reasonTicketUrl is blank`() {
        markSetupStageFailed()

        assertThatThrownBy {
            resetOnboarding(
                brandToken = brandToken,
                reason = REASON,
                reasonTicketUrl = "",
            )
        }.isBadRequest()

        assertSetupStageUnchanged()
        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()).isEmpty()
    }

    @Test
    fun `reset onboarding throws bad request when reasonTicketUrl is missing`() {
        markSetupStageFailed()

        assertThatThrownBy {
            resetOnboarding(
                brandToken = brandToken,
                reason = REASON,
                reasonTicketUrl = null,
            )
        }.isBadRequest()

        assertSetupStageUnchanged()
        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()).isEmpty()
    }

    @Test
    fun `reset onboarding throws bad request when no brand link exists`() {
        val fakeBrandToken = "b_XXXXXXX".toToken<BRAND>()

        assertThatThrownBy {
            resetOnboarding(
                brandToken = fakeBrandToken,
                reason = REASON,
                reasonTicketUrl = REASON_TICKET_URL,
            )
        }.isBadRequest("Cannot reset onboarding: brand link is not active")

        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()).isEmpty()
    }

    @Test
    fun `reset onboarding throws bad request when setup stage is not FAILED`() {
        // setupStage stays at the default (NOT_STARTED) for a freshly linked,
        // integration-onboarding-complete brand.
        assertThatThrownBy {
            resetOnboarding(
                brandToken = brandToken,
                reason = REASON,
                reasonTicketUrl = REASON_TICKET_URL,
            )
        }.isBadRequest("Cannot reset onboarding: setup stage is not FAILED")

        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()).isEmpty()
    }

    @Test
    fun `reset onboarding throws bad request when brand link is unlinked`() {
        brandsPosTester.unlinkShopifySalesChannel()
        jobPublisher.clearJobs<ShopifySalesChannelBrandSetupJob>()

        assertThatThrownBy {
            resetOnboarding(
                brandToken = brandToken,
                reason = REASON,
                reasonTicketUrl = REASON_TICKET_URL,
            )
        }.isBadRequest("Cannot reset onboarding: brand link is not active")

        assertThat(jobPublisher.publishedJobs<ShopifySalesChannelBrandSetupJob>()).isEmpty()
    }

    private fun resetOnboarding(
        brandToken: Token<BRAND>,
        reason: String?,
        reasonTicketUrl: String?,
    ): ResetShopifyBrandOnboardingResponse {
        return adminResetShopifyBrandOnboardingAction.resetOnboarding(
            brandToken = brandToken,
            request = ResetShopifyBrandOnboardingRequest(
                reason = reason,
                reasonTicketUrl = reasonTicketUrl,
            ),
        )
    }

    private fun completeInitialSetup() {
        jobPublisher.publish(ShopifySalesChannelBrandSetupJob(brandsPosTester.brandLinkToken!!))
        jobPublisher.processJobOfType<ShopifySalesChannelBrandSetupJob>()
    }

    private fun markSetupStageFailed() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            dbBrandLink.markSetupStageFailed()
            session.save(dbBrandLink)
        }
    }

    private fun assertSetupStageUnchanged() {
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            assertThat(dbBrandLink.setupStage).isEqualTo(BrandLinkSetupStage.FAILED)
        }
    }
}
