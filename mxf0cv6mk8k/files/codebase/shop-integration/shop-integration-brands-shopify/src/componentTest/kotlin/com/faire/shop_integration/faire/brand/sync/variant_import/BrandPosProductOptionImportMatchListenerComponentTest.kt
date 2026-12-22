package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportMatchListenerComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var automaticProductOptionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var brandProductOptionMatchFactory: DbBrandProductOptionMatch.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()
    }

    @Test
    fun `onPostInsert should publish job when option match is valid and conditions are met`() {
        val (posProductOptionId, faireProductOptionToken) = createUnmatchedProductOptionPair()

        clearJobsAndCreateNewBrandProductOptionMatch(faireProductOptionToken, posProductOptionId)

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).hasSize(1)

        val job = publishedJobs.single()
        assertThat(job.brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
        assertThat(job.posProductId).isEqualTo(getPosProductId(posProductOptionId))
    }

    @Test
    fun `onPostInsert should not publish job when option match is not matched`() {
        val faireProductOptionToken = createUnmatchedFaireProductOption()

        clearJobsAndCreateNewBrandProductOptionMatch(
            faireProductOptionToken,
            posProductOptionId = null,
            matchStatus = MatchStatus.UNMATCHED,
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `onPostInsert should not publish job when match source is AUTOMATIC_BY_OPTION_IMPORT`() {
        val (posProductOptionId, faireProductOptionToken) = createUnmatchedProductOptionPair()

        clearJobsAndCreateNewBrandProductOptionMatch(
            faireProductOptionToken = faireProductOptionToken,
            posProductOptionId = posProductOptionId,
            matchSource = BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT,
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `onPostInsert should not publish job when pos product option is null`() {
        val (posProductOptionId, faireProductOptionToken) = createUnmatchedProductOptionPair()

        clearJobsAndCreateNewBrandProductOptionMatch(
            faireProductOptionToken = faireProductOptionToken,
            posProductOptionId = posProductOptionId,
            matchStatus = MatchStatus.UNMATCHED,
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `onPostInsert should not publish job when variant sync setting is disabled`() {
        val (posProductOptionId, faireProductOptionToken) = createUnmatchedProductOptionPair()

        clearJobsAndCreateNewBrandProductOptionMatch(
            faireProductOptionToken = faireProductOptionToken,
            posProductOptionId = posProductOptionId,
            matchStatus = MatchStatus.UNMATCHED,
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `onPostUpdate should publish job when option match is valid and conditions are met`() {
        val optionMatchId = createDbBrandProductOptionMatchForOnPostUpdate(matched = false)

        rematchBrandProductOptionMatch(optionMatchId, BrandMatchSource.AUTOMATIC_BY_SKU)

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).hasSize(1)

        val job = publishedJobs.single()
        assertThat(job.brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
        assertThat(job.posProductId).isEqualTo(getPosProductIdFromOptionMatch(optionMatchId))
    }

    @Test
    fun `onPostUpdate should not publish job when option match is not matched`() {
        val optionMatchId = createDbBrandProductOptionMatchForOnPostUpdate(matched = true)

        unmatchBrandProductOptionMatch(optionMatchId)

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `onPostUpdate should not publish job when match source is AUTOMATIC_BY_OPTION_IMPORT`() {
        val optionMatchId = createDbBrandProductOptionMatchForOnPostUpdate(matched = false)

        rematchBrandProductOptionMatch(optionMatchId, BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT)

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `onPostUpdate should not publish job when relevant properties have not changed`() {
        val optionMatchId = createDbBrandProductOptionMatchForOnPostUpdate(matched = true)

        // match status is irrelevant for triggering the job publication
        updateMatchSourceForBrandProductOptionMatch(optionMatchId, BrandMatchSource.MANUAL)

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    private fun createUnmatchedFaireProductOption(): Token<PRODUCT_OPTION> {
        return createUnmatchedProductOptionPair().second
    }

    private fun createUnmatchedProductOptionPair(): Pair<Id<DbPosProductOption>, Token<PRODUCT_OPTION>> {
        val (posProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 1,
            numberOfUnmatchedVariants = 1,
        )

        val unmatchedPosProductOptionExternalId = posProduct.options.last().id
        val unmatchedFaireProductOptionToken = faireProduct.options.last().token!!.toToken<PRODUCT_OPTION>()

        return transactor.callPrimary { session ->
            val dbPosProductOption = PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = unmatchedPosProductOptionExternalId!!.toString(),
            )

            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = unmatchedFaireProductOptionToken,
            )
            // we need to delete the option match to enable the onPostInsert test scenarios to test the creation in isolation.
            session.delete(dbBrandProductOptionMatch)

            Pair(dbPosProductOption.id, unmatchedFaireProductOptionToken)
        }
    }

    private fun clearJobsAndCreateNewBrandProductOptionMatch(
        faireProductOptionToken: Token<PRODUCT_OPTION>,
        posProductOptionId: Id<DbPosProductOption>?,
        matchSource: BrandMatchSource? = null,
        matchStatus: MatchStatus = MatchStatus.MATCHED,
    ) {
        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()

        transactor.callPrimary { session ->
            val dbPosProductOption = posProductOptionId?.let { session.load(it) }

            // to create an unmatched match, we can delete the pos_product_option
            if (matchStatus != MatchStatus.MATCHED && dbPosProductOption != null) {
                dbPosProductOption.delete()
                session.update(dbPosProductOption)
            }

            val dbBrandProductOptionMatch = brandProductOptionMatchFactory.create(
                session = session,
                brandLink = getDbBrandLink(session),
                dbFaireBrandProductOption = getDbFaireBrandProductOption(session, faireProductOptionToken),
            ) {
                pos_product_option = dbPosProductOption
                match_source = posProductOptionId?.let { matchSource ?: BrandMatchSource.MANUAL }
            }

            assertThat(dbBrandProductOptionMatch.match_status).isEqualTo(matchStatus)
        }
    }

    private fun getDbBrandLink(session: ReadSession): DbBrandLink {
        return session.load(brandsPosTester.getBrandLinkId())
    }

    private fun getDbFaireBrandProductOption(
        session: ReadSession,
        token: Token<PRODUCT_OPTION>,
    ): DbFaireBrandProductOption {
        return FaireBrandProductOptionQueries.findByToken(session, token)
    }

    private fun createDbBrandProductOptionMatchForOnPostUpdate(matched: Boolean): Id<DbBrandProductOptionMatch> {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 1,
            numberOfUnmatchedVariants = 0,
        )

        val faireProductOption = faireProduct.options.single()

        val optionMatchId = transactor.callPrimary { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = faireProductOption.token!!.toToken(),
            )

            if (!matched) {
                val dbPosProductOption = dbBrandProductOptionMatch.pos_product_option!!
                dbPosProductOption.delete()
                session.update(dbPosProductOption)

                dbBrandProductOptionMatch.recomputeMatchStatus()
                session.update(dbBrandProductOptionMatch)
            }

            dbBrandProductOptionMatch.id
        }

        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()

        return optionMatchId
    }

    private fun unmatchBrandProductOptionMatch(optionMatchId: Id<DbBrandProductOptionMatch>) {
        transactor.callPrimary { session ->
            val dbBrandProductOptionMatch = session.load(optionMatchId)

            assertThat(dbBrandProductOptionMatch.isMatched()).isTrue()

            dbBrandProductOptionMatch.pos_product_option = null
            session.update(dbBrandProductOptionMatch)

            assertThat(dbBrandProductOptionMatch.isMatched()).isFalse()
        }
    }

    private fun rematchBrandProductOptionMatch(
        optionMatchId: Id<DbBrandProductOptionMatch>,
        matchSource: BrandMatchSource,
    ) {
        transactor.callPrimary { session ->
            val dbBrandProductOptionMatch = session.load(optionMatchId)
            val dbPosProductOption = dbBrandProductOptionMatch.pos_product_option!!
            dbPosProductOption.undelete(clock)
            session.update(dbPosProductOption)

            dbBrandProductOptionMatch.match_source = matchSource
            dbBrandProductOptionMatch.recomputeMatchStatus()
            session.update(dbBrandProductOptionMatch)
        }
    }

    private fun updateMatchSourceForBrandProductOptionMatch(
        optionMatchId: Id<DbBrandProductOptionMatch>,
        newMatchSource: BrandMatchSource,
    ) {
        transactor.callPrimary { session ->
            val dbBrandProductOptionMatch = session.load(optionMatchId)

            assertThat(dbBrandProductOptionMatch.match_source).isNotEqualTo(newMatchSource)

            dbBrandProductOptionMatch.match_source = newMatchSource
            session.update(dbBrandProductOptionMatch)
        }
    }

    private fun getPosProductId(posProductOptionId: Id<DbPosProductOption>): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            session.load(posProductOptionId).product.id
        }
    }

    private fun getPosProductIdFromOptionMatch(optionMatchId: Id<DbBrandProductOptionMatch>): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            session.load(optionMatchId).pos_product_option!!.product.id
        }
    }
}
