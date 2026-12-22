package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.getByToken
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.Product
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportJob
import com.faire.shop_integration.faire.brand.sync.variant_import.TriggerBrandPosProductOptionImportJob
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

private const val EMPTY_TRANSIENT_JSON = "{}"
private const val LINK_SCORE = 0.9
private const val PENDING_SCORE = 0.6
private const val NO_MATCH_SCORE = 0.3
private const val FIRST_SHOPIFY_PRODUCT_ID = 100L
private const val SECOND_SHOPIFY_PRODUCT_ID = 200L
private const val THIRD_SHOPIFY_PRODUCT_ID = 300L
private const val UNKNOWN_VARIANT_ID_BASE = 9_000_000L
private const val OTHER_SHOPIFY_STORE_ID = "other-shopify-store"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class LinkOrImportEntityResolutionMatchesJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var faireProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var faireProductOptionFactory: DbFaireBrandProductOption.Factory

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var requestFactory: DbBrandEntityResolutionRequest.Factory

    @Inject
    private lateinit var requestStateFactory: DbBrandEntityResolutionRequestState.Factory

    @Inject
    private lateinit var requestOptionFactory: DbBrandEntityResolutionRequestOption.Factory

    @Inject
    private lateinit var matchFactory: DbBrandProductOptionMatch.Factory

    @Inject
    private lateinit var pendingLinkFactory: DbBrandEntityResolutionPendingLink.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var matchesDynamoProvider: BrandEntityResolutionMatchesDynamoProvider

    @Inject
    private lateinit var handler: LinkOrImportEntityResolutionMatchesJobHandler

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandLinkId: Id<DbBrandLink>
    private lateinit var brandLinkToken: Token<RETAILER_POS_BRAND_LINK>
    private lateinit var requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>
    private lateinit var runId: String

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
        brandLinkToken = brandsPosTester.brandLinkToken!!
        jobPublisher.runJobs(false)
        seedMatches()
        transactor.callPrimary { session ->
            val dbRequest = requestFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                scheduledAt = DateTime(2026, 11, 12, 9, 30, DateTimeZone.UTC),
                shopifyOptionCount = 0,
                faireOptionCount = 0,
            )
            val dbState = requestStateFactory.create(session, dbRequest)
            dbState.status = BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED
            session.update(dbState)
            requestToken = dbRequest.token
            runId = dbRequest.runId
        }
    }

    @Test
    fun `links highly likely matches with the entity resolution match source and records pending links`() {
        val posProductId = createPosProduct()
        val linkVariant = createVariant(posProductId, variantId = 1001L)
        val pendingVariant = createVariant(posProductId, variantId = 1002L)
        val linkOption = createFaireOption()
        val pendingOption = createFaireOption()
        seedMatches(
            match(FIRST_SHOPIFY_PRODUCT_ID, linkVariant, linkOption, LINK_SCORE),
            match(FIRST_SHOPIFY_PRODUCT_ID, pendingVariant, pendingOption, PENDING_SCORE),
        )

        val jobRun = handle(lastSortKey = null)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Processed 1 products and 2 items.")
        assertThat(findMatches()).containsExactly(
            OptionMatchSnapshot(
                faireOptionToken = linkOption,
                posOptionExternalId = linkVariant.toString(),
                matchStatus = MatchStatus.MATCHED,
                matchSource = BrandMatchSource.AUTOMATIC_BY_ENTITY_RESOLUTION_2,
            ),
        )
        assertThat(findPendingLinks()).containsExactly(
            PendingLinkSnapshot(
                faireOptionToken = pendingOption,
                requestToken = requestToken,
                shopifyVariantId = pendingVariant,
                confidenceScore = PENDING_SCORE,
                status = BrandEntityResolutionPendingLinkStatus.PENDING,
            ),
        )
    }

    @Test
    fun `a product with no links publishes a full product import`() {
        val posProductId = createPosProduct()
        val noMatchVariant = createVariant(posProductId, variantId = 1001L)
        seedMatches(match(FIRST_SHOPIFY_PRODUCT_ID, noMatchVariant, createFaireOption(), NO_MATCH_SCORE))

        handle(lastSortKey = null)

        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).containsExactly(
            CreateFaireBrandProductJob(brandLinkToken = brandLinkToken, posProductId = posProductId),
        )
        assertThat(jobPublisher.publishedJobs<BrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `five pending variants on one Faire product route the no-match variants to that product`() {
        val posProductId = createPosProduct()
        val (faireProductToken, faireOptionTokens) = createFaireProductWithOptions(optionCount = 5)
        val pendingMatches = faireOptionTokens.mapIndexed { index, faireOptionToken ->
            match(FIRST_SHOPIFY_PRODUCT_ID, createVariant(posProductId, 1001L + index), faireOptionToken, PENDING_SCORE)
        }
        val noMatchVariant = createVariant(posProductId, variantId = 1100L)
        seedMatches(
            *pendingMatches.toTypedArray(),
            match(FIRST_SHOPIFY_PRODUCT_ID, noMatchVariant, createFaireOption(), NO_MATCH_SCORE),
        )

        handle(lastSortKey = null)

        assertThat(jobPublisher.publishedJobs<BrandPosProductOptionImportJob>()).containsExactly(
            BrandPosProductOptionImportJob(
                posProductId = posProductId,
                brandLinkToken = brandLinkToken,
                targetFaireProductToken = faireProductToken,
            ),
        )
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).isEmpty()
        assertThat(findPendingLinks().map { it.shopifyVariantId })
            .containsExactlyInAnyOrderElementsOf(pendingMatches.map { it.shopifyVariantExternalId })
    }

    @Test
    fun `four pending variants on one Faire product fall back to a full product import`() {
        val posProductId = createPosProduct()
        val (_, faireOptionTokens) = createFaireProductWithOptions(optionCount = 4)
        val pendingMatches = faireOptionTokens.mapIndexed { index, faireOptionToken ->
            match(FIRST_SHOPIFY_PRODUCT_ID, createVariant(posProductId, 1001L + index), faireOptionToken, PENDING_SCORE)
        }
        val noMatchVariant = createVariant(posProductId, variantId = 1100L)
        seedMatches(
            *pendingMatches.toTypedArray(),
            match(FIRST_SHOPIFY_PRODUCT_ID, noMatchVariant, createFaireOption(), NO_MATCH_SCORE),
        )

        handle(lastSortKey = null)

        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).containsExactly(
            CreateFaireBrandProductJob(brandLinkToken = brandLinkToken, posProductId = posProductId),
        )
        assertThat(jobPublisher.publishedJobs<BrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `a product with links leaves its no-match variants to the variant import triggered by the new match`() {
        val posProductId = createPosProduct()
        val linkVariant = createVariant(posProductId, variantId = 1001L)
        val noMatchVariant = createVariant(posProductId, variantId = 1002L)
        seedMatches(
            match(FIRST_SHOPIFY_PRODUCT_ID, linkVariant, createFaireOption(), LINK_SCORE),
            match(FIRST_SHOPIFY_PRODUCT_ID, noMatchVariant, createFaireOption(), NO_MATCH_SCORE),
        )

        handle(lastSortKey = null)

        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).containsExactly(
            TriggerBrandPosProductOptionImportJob(posProductId = posProductId, brandLinkToken = brandLinkToken),
        )
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<BrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `a product whose only links already existed triggers a variant import for its no-match variants`() {
        val posProductId = createPosProduct()
        val linkedVariant = createVariant(posProductId, variantId = 1001L)
        val noMatchVariant = createVariant(posProductId, variantId = 1002L)
        val linkedOption = createFaireOption()
        createMatch(linkedVariant, linkedOption)
        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()
        seedMatches(
            match(FIRST_SHOPIFY_PRODUCT_ID, linkedVariant, linkedOption, LINK_SCORE),
            match(FIRST_SHOPIFY_PRODUCT_ID, noMatchVariant, createFaireOption(), NO_MATCH_SCORE),
        )

        handle(lastSortKey = null)

        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).containsExactly(
            TriggerBrandPosProductOptionImportJob(posProductId = posProductId, brandLinkToken = brandLinkToken),
        )
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).isEmpty()
    }

    @Test
    fun `items whose Faire option is unusable or already matched are not linked`() {
        val posProductId = createPosProduct()
        val otherBrandVariant = createVariant(posProductId, variantId = 1001L)
        val draftVariant = createVariant(posProductId, variantId = 1002L)
        val alreadyMatchedVariant = createVariant(posProductId, variantId = 1003L)
        val alreadyMatchedOption = createFaireOption()
        createMatch(createVariant(createPosProduct(), variantId = 2001L), alreadyMatchedOption)
        seedMatches(
            match(FIRST_SHOPIFY_PRODUCT_ID, otherBrandVariant, createFaireOption(brandToken = Token.generate()), LINK_SCORE),
            match(
                FIRST_SHOPIFY_PRODUCT_ID,
                draftVariant,
                createFaireOption(optionLifecycleState = Product.LifecycleState.DRAFT),
                LINK_SCORE,
            ),
            match(FIRST_SHOPIFY_PRODUCT_ID, alreadyMatchedVariant, alreadyMatchedOption, LINK_SCORE),
        )

        handle(lastSortKey = null)

        assertThat(findMatches().map { it.posOptionExternalId }).containsExactly("2001")
        with(findState()) {
            assertThat(matchedOptionCount).isEqualTo(0)
            assertThat(importedOptionCount).isEqualTo(3)
        }
    }

    @Test
    fun `a variant whose only match is ignored is linked`() {
        val variantId = createVariant(createPosProduct(), variantId = 1001L)
        val ignoredOption = createFaireOption()
        createMatch(variantId, ignoredOption, isIgnored = true)
        val faireOption = createFaireOption()
        seedMatches(match(FIRST_SHOPIFY_PRODUCT_ID, variantId, faireOption, LINK_SCORE))

        handle(lastSortKey = null)

        assertThat(findMatches().filter { it.matchStatus == MatchStatus.MATCHED }.map { it.faireOptionToken })
            .containsExactly(faireOption)
        assertThat(findState().matchedOptionCount).isEqualTo(1)
    }

    @Test
    fun `a variant missing from the request is counted as failed`() {
        val variantId = createVariant(createPosProduct(), variantId = 1001L, inRequest = false)
        seedMatches(match(FIRST_SHOPIFY_PRODUCT_ID, variantId, createFaireOption(), LINK_SCORE))

        handle(lastSortKey = null)

        assertThat(findMatches()).isEmpty()
        assertThat(findState().failedOptionCount).isEqualTo(1)
    }

    @Test
    fun `a Faire option with a pending link from this request is not taken by a later item`() {
        val variantId = createVariant(createPosProduct(), variantId = 1001L)
        val claimedOption = createFaireOption()
        createPendingLink(claimedOption, requestToken = requestToken, shopifyVariantId = 999L)
        seedMatches(match(FIRST_SHOPIFY_PRODUCT_ID, variantId, claimedOption, LINK_SCORE))

        handle(lastSortKey = null)

        assertThat(findMatches()).isEmpty()
        assertThat(findPendingLinks().single().shopifyVariantId).isEqualTo(999L)
        assertThat(findState().importedOptionCount).isEqualTo(1)
    }

    @Test
    fun `a pending link from an earlier request is overwritten`() {
        val variantId = createVariant(createPosProduct(), variantId = 1001L)
        val faireOption = createFaireOption()
        createPendingLink(faireOption, requestToken = Token.generate(), shopifyVariantId = 999L)
        seedMatches(match(FIRST_SHOPIFY_PRODUCT_ID, variantId, faireOption, PENDING_SCORE))

        handle(lastSortKey = null)

        assertThat(findPendingLinks()).containsExactly(
            PendingLinkSnapshot(
                faireOptionToken = faireOption,
                requestToken = requestToken,
                shopifyVariantId = variantId,
                confidenceScore = PENDING_SCORE,
                status = BrandEntityResolutionPendingLinkStatus.PENDING,
            ),
        )
    }

    @Test
    fun `a pending link held by another brand link moves to this brand link`() {
        val otherBrandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(OTHER_SHOPIFY_STORE_ID)
            .buildBrandTester()
            .getBrandLinkId()
        val variantId = createVariant(createPosProduct(), variantId = 1001L)
        val faireOption = createFaireOption()
        createPendingLink(
            faireOption,
            requestToken = Token.generate(),
            shopifyVariantId = 999L,
            dbBrandLinkId = otherBrandLinkId,
        )
        seedMatches(match(FIRST_SHOPIFY_PRODUCT_ID, variantId, faireOption, PENDING_SCORE))

        handle(lastSortKey = null)

        assertThat(findPendingLinks()).containsExactly(
            PendingLinkSnapshot(
                faireOptionToken = faireOption,
                requestToken = requestToken,
                shopifyVariantId = variantId,
                confidenceScore = PENDING_SCORE,
                status = BrandEntityResolutionPendingLinkStatus.PENDING,
            ),
        )
    }

    @Test
    fun `linking a Faire option removes its pending link from an earlier request`() {
        val variantId = createVariant(createPosProduct(), variantId = 1001L)
        val faireOption = createFaireOption()
        createPendingLink(faireOption, requestToken = Token.generate(), shopifyVariantId = 999L)
        seedMatches(match(FIRST_SHOPIFY_PRODUCT_ID, variantId, faireOption, LINK_SCORE))

        handle(lastSortKey = null)

        assertThat(findMatches().map { it.faireOptionToken }).containsExactly(faireOption)
        assertThat(findPendingLinks()).isEmpty()
    }

    @Test
    fun `adds counts, moves the cursor and marks the request done when the run ends`() {
        val posProductId = createPosProduct()
        val linkVariant = createVariant(posProductId, variantId = 1001L)
        val pendingVariant = createVariant(posProductId, variantId = 1002L)
        val noMatchVariant = createVariant(posProductId, variantId = 1003L)
        val lastItem = match(FIRST_SHOPIFY_PRODUCT_ID, UNKNOWN_VARIANT_ID_BASE, createFaireOption(), LINK_SCORE)
        seedMatches(
            match(FIRST_SHOPIFY_PRODUCT_ID, linkVariant, createFaireOption(), LINK_SCORE),
            match(FIRST_SHOPIFY_PRODUCT_ID, pendingVariant, createFaireOption(), PENDING_SCORE),
            match(FIRST_SHOPIFY_PRODUCT_ID, noMatchVariant, createFaireOption(), NO_MATCH_SCORE),
            lastItem,
        )

        handle(lastSortKey = null)

        with(findState()) {
            assertThat(status).isEqualTo(BrandEntityResolutionRequestStatus.DONE)
            assertThat(completedAt!!.millis).isEqualTo(clock.currentTimeMillis())
            assertThat(matchedOptionCount).isEqualTo(1)
            assertThat(pendingOptionCount).isEqualTo(1)
            assertThat(importedOptionCount).isEqualTo(1)
            assertThat(failedOptionCount).isEqualTo(1)
            assertThat(lastProcessedRunItemKey).isEqualTo(lastItem.runItemKey)
        }
        assertThat(jobPublisher.publishedJobs<LinkOrImportEntityResolutionMatchesJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<NotifyBrandOfEntityResolutionResultsJob>()).containsExactly(
            NotifyBrandOfEntityResolutionResultsJob(brandLinkToken = brandLinkToken, requestToken = requestToken),
        )
    }

    @Test
    fun `a product cut off by a page is held back for the next job`() {
        val firstProductItems = unknownVariantMatches(FIRST_SHOPIFY_PRODUCT_ID, count = 600, variantIdOffset = 0)
        val secondProductItems = unknownVariantMatches(SECOND_SHOPIFY_PRODUCT_ID, count = 400, variantIdOffset = 1_000)
        val thirdProductItems = unknownVariantMatches(THIRD_SHOPIFY_PRODUCT_ID, count = 200, variantIdOffset = 2_000)
        seedMatches(*(firstProductItems + secondProductItems + thirdProductItems).toTypedArray())

        val firstJobRun = handle(lastSortKey = null)

        assertThat(firstJobRun.message).isEqualTo("Processed 1 products and 600 items.")
        val firstCursor = firstProductItems.maxOf { it.runItemKey }
        assertCursorAndNextJob(expectedCursor = firstCursor, expectedFailedCount = 600)

        jobPublisher.clearJobs<LinkOrImportEntityResolutionMatchesJob>()
        val secondJobRun = handle(lastSortKey = firstCursor)

        assertThat(secondJobRun.message).isEqualTo("Processed 1 products and 400 items.")
        val secondCursor = secondProductItems.maxOf { it.runItemKey }
        assertCursorAndNextJob(expectedCursor = secondCursor, expectedFailedCount = 1_000)

        jobPublisher.clearJobs<LinkOrImportEntityResolutionMatchesJob>()
        val thirdJobRun = handle(lastSortKey = secondCursor)

        assertThat(thirdJobRun.message).isEqualTo("Processed 1 products and 200 items.")
        with(findState()) {
            assertThat(status).isEqualTo(BrandEntityResolutionRequestStatus.DONE)
            assertThat(failedOptionCount).isEqualTo(1_200)
            assertThat(lastProcessedRunItemKey).isEqualTo(thirdProductItems.maxOf { it.runItemKey })
        }
        assertThat(jobPublisher.publishedJobs<LinkOrImportEntityResolutionMatchesJob>()).isEmpty()
    }

    @Test
    fun `an empty run marks the request done`() {
        val jobRun = handle(lastSortKey = null)

        assertThat(jobRun.message).isEqualTo("Processed 0 products and 0 items.")
        assertThat(findState().status).isEqualTo(BrandEntityResolutionRequestStatus.DONE)
    }

    @Test
    fun `a duplicate job does not apply the counts twice`() {
        seedMatches(
            *(
                unknownVariantMatches(FIRST_SHOPIFY_PRODUCT_ID, count = 600, variantIdOffset = 0) +
                    unknownVariantMatches(SECOND_SHOPIFY_PRODUCT_ID, count = 400, variantIdOffset = 1_000) +
                    unknownVariantMatches(THIRD_SHOPIFY_PRODUCT_ID, count = 1, variantIdOffset = 2_000)
                ).toTypedArray(),
        )
        handle(lastSortKey = null)
        val stateAfterFirstJob = findState()

        val duplicateJobRun = handle(lastSortKey = null)

        assertThat(duplicateJobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(duplicateJobRun.message).isEqualTo(
            "Job cursor null does not match the request cursor ${stateAfterFirstJob.lastProcessedRunItemKey}.",
        )
        assertThat(findState()).isEqualTo(stateAfterFirstJob)
    }

    @Test
    fun `a cancelled request is skipped`() {
        cancelRequest()

        val jobRun = handle(lastSortKey = null)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Entity resolution request is CANCELLED, not ENTITY_RESOLUTION_COMPLETED.")
        assertThat(findState().status).isEqualTo(BrandEntityResolutionRequestStatus.CANCELLED)
    }

    @Test
    fun `a request is skipped when the toggle is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106, false)

        val jobRun = handle(lastSortKey = null)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106 is off for this brand.")
        assertThat(findState().status).isEqualTo(BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED)
    }

    @Test
    fun `the toggle is checked before the request state`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106, false)
        cancelRequest()

        val jobRun = handle(lastSortKey = null)

        assertThat(jobRun.message).isEqualTo("ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106 is off for this brand.")
    }

    @Test
    fun `a request is skipped when the brand link is not linked`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }

        val jobRun = handle(lastSortKey = null)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Brand link is UNLINKED, not LINKED.")
        assertThat(findState().status).isEqualTo(BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED)
    }

    private fun assertCursorAndNextJob(expectedCursor: String, expectedFailedCount: Int) {
        with(findState()) {
            assertThat(status).isEqualTo(BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED)
            assertThat(failedOptionCount).isEqualTo(expectedFailedCount)
            assertThat(lastProcessedRunItemKey).isEqualTo(expectedCursor)
        }
        assertThat(jobPublisher.publishedJobs<LinkOrImportEntityResolutionMatchesJob>()).containsExactly(
            LinkOrImportEntityResolutionMatchesJob(
                brandLinkToken = brandLinkToken,
                requestToken = requestToken,
                lastSortKey = expectedCursor,
            ),
        )
        assertThat(jobPublisher.publishedJobs<NotifyBrandOfEntityResolutionResultsJob>()).isEmpty()
    }

    private fun handle(lastSortKey: String?): JobRun {
        return handler.handle(
            LinkOrImportEntityResolutionMatchesJob(
                brandLinkToken = brandLinkToken,
                requestToken = requestToken,
                lastSortKey = lastSortKey,
            ),
        )
    }

    private fun unknownVariantMatches(
        shopifyProductId: Long,
        count: Int,
        variantIdOffset: Long,
    ): List<BrandEntityResolutionMatch> {
        return List(count) { index ->
            match(shopifyProductId, UNKNOWN_VARIANT_ID_BASE + variantIdOffset + index, Token.generate(), LINK_SCORE)
        }
    }

    private fun match(
        shopifyProductId: Long,
        shopifyVariantId: Long,
        faireOptionToken: Token<PRODUCT_OPTION>,
        confidenceScore: Double,
    ): BrandEntityResolutionMatch {
        return BrandEntityResolutionMatch(
            brandToken = brandsPosTester.brandToken,
            runItemKey = listOf(runId, shopifyProductId, shopifyVariantId)
                .joinToString(BrandEntityResolutionMatchesTableDef.RUN_ITEM_KEY_SEPARATOR),
            model = "model",
            shopifyProductId = shopifyProductId,
            shopifyVariantExternalId = shopifyVariantId,
            faireOptionToken = faireOptionToken,
            confidenceScore = confidenceScore,
        )
    }

    private fun seedMatches(vararg matches: BrandEntityResolutionMatch) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = matchesDynamoProvider,
            keyToValue = matches.associateBy { it.brandToken to it.runItemKey },
        )
    }

    private fun createMatch(
        shopifyVariantId: Long,
        faireOptionToken: Token<PRODUCT_OPTION>,
        isIgnored: Boolean = false,
    ) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            val dbMatch = matchFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                dbFaireBrandProductOption = FaireBrandProductOptionQueries.findByToken(session, faireOptionToken),
                dbPosProductOption = PosProductOptionQueries.singleByExternalId(
                    session,
                    dbBrandLink.pos_link.id,
                    shopifyVariantId.toString(),
                ),
                matchSourceData = MatchSourceData.Simple(BrandMatchSource.MANUAL),
            )
            if (isIgnored) {
                dbMatch.ignoreMatch()
                session.update(dbMatch)
            }
        }
    }

    private fun createPendingLink(
        faireOptionToken: Token<PRODUCT_OPTION>,
        requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
        shopifyVariantId: Long,
        dbBrandLinkId: Id<DbBrandLink> = brandLinkId,
    ) {
        transactor.callPrimary { session ->
            pendingLinkFactory.create(
                session = session,
                dbBrandLink = session.load(dbBrandLinkId),
                faireProductOptionToken = faireOptionToken,
                requestToken = requestToken,
                shopifyVariantId = shopifyVariantId,
                confidenceScore = NO_MATCH_SCORE,
            )
        }
    }

    private fun createFaireOption(
        brandToken: Token<BRAND> = brandsPosTester.brandToken,
        optionLifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    ): Token<PRODUCT_OPTION> {
        return createFaireProductWithOptions(
            optionCount = 1,
            brandToken = brandToken,
            optionLifecycleState = optionLifecycleState,
        ).second.single()
    }

    private fun createFaireProductWithOptions(
        optionCount: Int,
        brandToken: Token<BRAND> = brandsPosTester.brandToken,
        optionLifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    ): Pair<Token<PRODUCT>, List<Token<PRODUCT_OPTION>>> {
        return transactor.callPrimary { session ->
            val dbProduct = faireProductFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = brandToken,
                name = "Faire product",
                description = null,
                unitMultiplier = null,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            dbProduct.lifecycle_state2 = Product.LifecycleState.PUBLISHED
            session.update(dbProduct)
            val optionTokens = List(optionCount) { index ->
                val dbOption = faireProductOptionFactory.create(
                    session = session,
                    dbFaireBrandProduct = dbProduct,
                    token = Token.generate(),
                    name = "Faire option $index",
                    faireCreatedAt = clock.currentInstant(),
                    faireUpdatedAt = clock.currentInstant(),
                )
                dbOption.lifecycle_state2 = optionLifecycleState
                session.update(dbOption)
                dbOption.token
            }
            dbProduct.token to optionTokens
        }
    }

    private fun createPosProduct(): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbPosProduct = DbPosProduct(session.load(brandLinkId).pos_link, "product-${UUID.randomUUID()}")
            dbPosProduct.external_updated_at = clock.currentInstant()
            dbPosProduct.transientJson = EMPTY_TRANSIENT_JSON
            session.save(dbPosProduct)
            dbPosProduct.id
        }
    }

    private fun createVariant(posProductId: Id<DbPosProduct>, variantId: Long, inRequest: Boolean = true): Long {
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            session.save(
                posProductOptionFactory.createInstance(
                    dbPosLink = dbPosProduct.pos_link,
                    dbPosProduct = dbPosProduct,
                    externalId = variantId.toString(),
                    externalUpdatedAt = clock.currentInstant(),
                    transientJson = EMPTY_TRANSIENT_JSON,
                ),
            )
            if (inRequest) {
                requestOptionFactory.create(session, loadRequest(session), variantId)
            }
        }
        return variantId
    }

    private fun loadRequest(session: WriteSession): DbBrandEntityResolutionRequest {
        return session.getByToken<DbBrandEntityResolutionRequest, BRAND_ENTITY_RESOLUTION_REQUEST>(requestToken)!!
    }

    private fun cancelRequest() {
        transactor.callPrimary { session ->
            val dbState = BrandEntityResolutionRequestStateQueries.singleOrNullByRequestToken(session, requestToken)!!
            dbState.status = BrandEntityResolutionRequestStatus.CANCELLED
            session.update(dbState)
        }
    }

    private fun findState(): RequestStateSnapshot {
        return transactor.callPrimaryReadOnly { session ->
            val dbState = BrandEntityResolutionRequestStateQueries.singleOrNullByRequestToken(session, requestToken)!!
            RequestStateSnapshot(
                status = dbState.status,
                completedAt = dbState.completedAt,
                matchedOptionCount = dbState.matchedOptionCount,
                pendingOptionCount = dbState.pendingOptionCount,
                importedOptionCount = dbState.importedOptionCount,
                failedOptionCount = dbState.failedOptionCount,
                lastProcessedRunItemKey = dbState.lastProcessedRunItemKey,
            )
        }
    }

    private fun findMatches(): List<OptionMatchSnapshot> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
                addEq(matches.brand_link, brandLinkId)
            }.list().map { dbMatch ->
                OptionMatchSnapshot(
                    faireOptionToken = dbMatch.faireProductOptionToken,
                    posOptionExternalId = dbMatch.pos_product_option?.external_id,
                    matchStatus = dbMatch.match_status,
                    matchSource = dbMatch.match_source,
                )
            }
        }
    }

    private fun findPendingLinks(): List<PendingLinkSnapshot> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandEntityResolutionPendingLinkTable) { pendingLinks ->
                addEq(pendingLinks.brandLink, brandLinkId)
            }.list().map { dbPendingLink ->
                PendingLinkSnapshot(
                    faireOptionToken = dbPendingLink.faireProductOptionToken,
                    requestToken = dbPendingLink.requestToken,
                    shopifyVariantId = dbPendingLink.shopifyVariantId,
                    confidenceScore = dbPendingLink.confidenceScore,
                    status = dbPendingLink.status,
                )
            }
        }
    }
}

private data class RequestStateSnapshot(
    val status: BrandEntityResolutionRequestStatus,
    val completedAt: DateTime?,
    val matchedOptionCount: Int,
    val pendingOptionCount: Int,
    val importedOptionCount: Int,
    val failedOptionCount: Int,
    val lastProcessedRunItemKey: String?,
)

private data class OptionMatchSnapshot(
    val faireOptionToken: Token<PRODUCT_OPTION>,
    val posOptionExternalId: String?,
    val matchStatus: MatchStatus,
    val matchSource: BrandMatchSource?,
)

private data class PendingLinkSnapshot(
    val faireOptionToken: Token<PRODUCT_OPTION>,
    val requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
    val shopifyVariantId: Long,
    val confidenceScore: Double,
    val status: BrandEntityResolutionPendingLinkStatus,
)
