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
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.CLOVER
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductPushAllOutOfStockPoliciesJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class ResyncOutOfStockPolicyBackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Test
    fun `wet run publishes the push all job for an opted in linked Shopify brand link`() {
        val fixture = createLinkedShopifyBrandLink(optedIn = true)
        prepareJobAssertions()

        runWetBackfill(fixture.brandToken)

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>().single().brandLinkToken)
            .isEqualTo(fixture.brandLinkToken)
    }

    @Test
    fun `dry run does not publish the push all job`() {
        val fixture = createLinkedShopifyBrandLink(optedIn = true)
        prepareJobAssertions()

        backfila.createDryRun<ResyncOutOfStockPolicyBackfill>(
            parameters = ResyncOutOfStockPolicyBackfill.Params(brandToken = fixture.brandToken.id),
        ).execute()

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()).isEmpty()
    }

    @Test
    fun `does not publish when the rollout flag is off`() {
        val fixture = createLinkedShopifyBrandLink(optedIn = true)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918, false)
        prepareJobAssertions()

        runWetBackfill(fixture.brandToken)

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()).isEmpty()
    }

    @Test
    fun `criteria excludes other brands unlinked non Shopify and not opted in brand links`() {
        val eligibleFixture = createLinkedShopifyBrandLink(optedIn = true)
        createLinkedShopifyBrandLink(optedIn = true)
        createUnlinkedOptedInShopifyBrandLink()
        createBrandLinkForSourceBrand(
            sourceBrandLinkToken = eligibleFixture.brandLinkToken,
            posType = CLOVER,
            posIntegrationSource = PosIntegrationSource.FAIRE_RETAILER,
            merchantId = "clover-${eligibleFixture.brandLinkToken.id}",
            optedIn = true,
        )
        createBrandLinkForSourceBrand(
            sourceBrandLinkToken = eligibleFixture.brandLinkToken,
            posType = SHOPIFY,
            posIntegrationSource = PosIntegrationSource.FAIRE_RETAILER,
            merchantId = "shopify-retailer-${eligibleFixture.brandLinkToken.id}",
            optedIn = true,
        )
        createBrandLinkForSourceBrand(
            sourceBrandLinkToken = eligibleFixture.brandLinkToken,
            posType = SHOPIFY,
            posIntegrationSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            merchantId = "shopify-not-opted-in-${eligibleFixture.brandLinkToken.id}",
            optedIn = false,
        )
        prepareJobAssertions()

        runWetBackfill(eligibleFixture.brandToken)

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>().map { it.brandLinkToken })
            .containsExactly(eligibleFixture.brandLinkToken)
    }

    private fun runWetBackfill(brandToken: Token<BRAND>) {
        backfila.createWetRun<ResyncOutOfStockPolicyBackfill>(
            parameters = ResyncOutOfStockPolicyBackfill.Params(brandToken = brandToken.id),
        ).execute()
    }

    private fun prepareJobAssertions() {
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    private fun createLinkedShopifyBrandLink(optedIn: Boolean): BrandLinkFixture {
        val brandToken = Token.generate<BRAND>()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .shopifyStoreId("shop-${brandToken.id}")
            .completeIntegrationOnboarding()
            .buildBrandTester()
        if (optedIn) {
            brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = true) }
        }
        return BrandLinkFixture(
            brandToken = brandToken,
            brandLinkToken = brandsPosTester.brandLinkToken!!,
        )
    }

    private fun createUnlinkedOptedInShopifyBrandLink() {
        val brandLinkToken = createLinkedShopifyBrandLink(optedIn = true).brandLinkToken
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }
    }

    private fun createBrandLinkForSourceBrand(
        sourceBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posType: RetailerPosType,
        posIntegrationSource: PosIntegrationSource,
        merchantId: String,
        optedIn: Boolean,
    ) {
        transactor.callPrimary { session ->
            val dbFaireBrand = BrandLinkQueries.findByToken(session, sourceBrandLinkToken).faire_brand
            val dbPosLink = posLinkFactory.create(
                session = session,
                posType = posType,
                linkingData = LinkingData(
                    source = posIntegrationSource,
                    merchantId = merchantId,
                    accessToken = "fake-access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = setOf(),
                    appInstalledAt = null,
                ),
            )
            dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())
            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = dbFaireBrand,
                importProductsToFaireAsPublished = false,
            )
            dbBrandLink.moveToLinkedState()
            if (optedIn) {
                dbBrandLink.enableOutOfStockPolicySync(clock.currentInstant())
            }
            session.update(dbPosLink)
            session.update(dbBrandLink)
        }
    }

    private data class BrandLinkFixture(
        val brandToken: Token<BRAND>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    )
}
