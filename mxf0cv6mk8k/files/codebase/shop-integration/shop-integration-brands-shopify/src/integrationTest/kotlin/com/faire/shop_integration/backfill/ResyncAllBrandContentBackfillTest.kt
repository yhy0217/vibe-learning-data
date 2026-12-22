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
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.CLOVER
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushAllContentJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushScopedContentJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ResyncAllBrandContentBackfillTest {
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
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Test
    fun `wet run publishes all content sync job for linked Shopify brand link`() {
        val fixture = createLinkedShopifyBrandLinkWithContentSync()
        createLinkedShopifyBrandLinkWithTextContentSync(fixture.brandLinkToken)
        prepareJobAssertions()

        backfila.createWetRun<ResyncAllBrandContentBackfill>(
            parameters = ResyncAllBrandContentBackfill.Params(
                brandToken = fixture.brandToken.id,
                pushImagesOnly = true,
            ),
        ).execute()

        with(jobPublisher.takePublishedJobs<FaireProductPushAllContentJob>().single()) {
            assertThat(this.brandLinkToken).isEqualTo(fixture.brandLinkToken)
            assertThat(pushImagesOnly).isTrue()
        }
    }

    @Test
    fun `wet run with fields publishes a scoped content sync job for those fields only`() {
        val brandToken = Token.generate<BRAND>()
        val brandsPosTester = createLinkedShopifyBrandTester(brandToken)
        brandsPosTester.updateContentSyncSettings(disableUnsetFields = true, syncNames = true)
        prepareJobAssertions()

        backfila.createWetRun<ResyncAllBrandContentBackfill>(
            parameters = ResyncAllBrandContentBackfill.Params(
                brandToken = brandToken.id,
                fields = "NAME",
            ),
        ).execute()

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllContentJob>()).isEmpty()
        with(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>().single()) {
            assertThat(this.brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(fields).containsExactly(ContentSyncField.NAME)
        }
    }

    @Test
    fun `dry run does not publish all content sync job`() {
        val fixture = createLinkedShopifyBrandLinkWithContentSync()
        prepareJobAssertions()

        backfila.createDryRun<ResyncAllBrandContentBackfill>(
            parameters = ResyncAllBrandContentBackfill.Params(
                brandToken = fixture.brandToken.id,
                pushImagesOnly = true,
            ),
        ).execute()

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllContentJob>()).isEmpty()
    }

    @Test
    fun `criteria excludes other brands unlinked non Shopify master off and content sync disabled brand links`() {
        val eligibleFixture = createLinkedShopifyBrandLinkWithContentSync()
        createLinkedShopifyBrandLinkWithContentSync()
        createUnlinkedShopifyBrandLinkWithContentSync()
        createLinkedNonShopifyBrandLinkWithContentSync(eligibleFixture.brandLinkToken)
        createLinkedShopifyRetailerSourceBrandLinkWithContentSync(eligibleFixture.brandLinkToken)
        createLinkedShopifyBrandLinkWithFieldsButMasterOff(eligibleFixture.brandLinkToken)
        createLinkedShopifyBrandLinkWithoutContentSync(eligibleFixture.brandLinkToken)
        prepareJobAssertions()

        backfila.createWetRun<ResyncAllBrandContentBackfill>(
            parameters = ResyncAllBrandContentBackfill.Params(brandToken = eligibleFixture.brandToken.id),
        ).execute()

        val jobs = jobPublisher.takePublishedJobs<FaireProductPushAllContentJob>()
        assertThat(jobs.map { it.brandLinkToken }).containsExactly(eligibleFixture.brandLinkToken)
        assertThat(jobs.single().pushImagesOnly).isFalse()
    }

    private fun prepareJobAssertions() {
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    private fun createLinkedShopifyBrandLinkWithContentSync(): BrandLinkFixture {
        val brandToken = Token.generate<BRAND>()
        val brandsPosTester = createLinkedShopifyBrandTester(brandToken)
        brandsPosTester.updateContentSyncSettings(disableUnsetFields = true, syncImages = true)
        return BrandLinkFixture(
            brandToken = brandToken,
            brandLinkToken = brandsPosTester.brandLinkToken!!,
        )
    }

    private fun createLinkedShopifyBrandTester(brandToken: Token<BRAND> = Token.generate()): BrandsPosTester {
        return shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .shopifyStoreId("shop-${brandToken.id}")
            .completeIntegrationOnboarding()
            .buildBrandTester()
    }

    private fun createUnlinkedShopifyBrandLinkWithContentSync() {
        val brandLinkToken = createLinkedShopifyBrandLinkWithContentSync().brandLinkToken
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }
    }

    private fun createLinkedNonShopifyBrandLinkWithContentSync(
        sourceBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    ) {
        createBrandLinkForSourceBrand(
            sourceBrandLinkToken = sourceBrandLinkToken,
            posType = CLOVER,
            posIntegrationSource = PosIntegrationSource.FAIRE_RETAILER,
            merchantId = "clover-${sourceBrandLinkToken.id}",
            contentSyncSetup = ContentSyncSetup.ALL,
        )
    }

    private fun createLinkedShopifyRetailerSourceBrandLinkWithContentSync(
        sourceBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    ) {
        createBrandLinkForSourceBrand(
            sourceBrandLinkToken = sourceBrandLinkToken,
            posType = SHOPIFY,
            posIntegrationSource = PosIntegrationSource.FAIRE_RETAILER,
            merchantId = "shopify-retailer-${sourceBrandLinkToken.id}",
            contentSyncSetup = ContentSyncSetup.ALL,
        )
    }

    private fun createLinkedShopifyBrandLinkWithTextContentSync(
        sourceBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    ) {
        createBrandLinkForSourceBrand(
            sourceBrandLinkToken = sourceBrandLinkToken,
            posType = SHOPIFY,
            posIntegrationSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            merchantId = "shopify-text-${sourceBrandLinkToken.id}",
            contentSyncSetup = ContentSyncSetup.TEXT_ONLY,
        )
    }

    private fun createLinkedShopifyBrandLinkWithFieldsButMasterOff(
        sourceBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    ) {
        createBrandLinkForSourceBrand(
            sourceBrandLinkToken = sourceBrandLinkToken,
            posType = SHOPIFY,
            posIntegrationSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            merchantId = "shopify-master-off-${sourceBrandLinkToken.id}",
            contentSyncSetup = ContentSyncSetup.FIELDS_ONLY,
        )
    }

    private fun createLinkedShopifyBrandLinkWithoutContentSync(
        sourceBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    ) {
        createBrandLinkForSourceBrand(
            sourceBrandLinkToken = sourceBrandLinkToken,
            posType = SHOPIFY,
            posIntegrationSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            merchantId = "shopify-disabled-${sourceBrandLinkToken.id}",
            contentSyncSetup = ContentSyncSetup.NONE,
        )
    }

    private fun createBrandLinkForSourceBrand(
        sourceBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posType: RetailerPosType,
        posIntegrationSource: PosIntegrationSource,
        merchantId: String,
        contentSyncSetup: ContentSyncSetup,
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
            when (contentSyncSetup) {
                ContentSyncSetup.ALL -> dbBrandLink.enableContentSync(clock.currentInstant())
                ContentSyncSetup.TEXT_ONLY -> {
                    dbBrandLink.enablePushSku(clock.currentInstant())
                    dbBrandLink.enableContentSyncMaster(clock.currentInstant())
                }
                // Master off with the field selection preserved, i.e. what a brand looks like after
                // toggling content sync off.
                ContentSyncSetup.FIELDS_ONLY -> dbBrandLink.enablePushSku(clock.currentInstant())
                ContentSyncSetup.NONE -> Unit
            }
            session.update(dbPosLink)
            session.update(dbBrandLink)
        }
    }

    private data class BrandLinkFixture(
        val brandToken: Token<BRAND>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    )

    private enum class ContentSyncSetup {
        ALL,
        TEXT_ONLY,
        FIELDS_ONLY,
        NONE,
    }
}
