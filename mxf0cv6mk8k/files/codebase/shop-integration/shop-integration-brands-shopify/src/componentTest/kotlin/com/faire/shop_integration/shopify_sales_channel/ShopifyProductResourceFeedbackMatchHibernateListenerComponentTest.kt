package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
internal class ShopifyProductResourceFeedbackMatchHibernateListenerComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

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
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()
    }

    @Test
    fun `should publish feedback job when a matched option match is inserted`() {
        val (posProductOptionId, faireProductOptionToken) = createUnmatchedProductOptionPair()
        val (posLinkToken, posProductId) = getPosLinkTokenAndPosProductId(posProductOptionId)
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        transactor.callPrimary { session ->
            brandProductOptionMatchFactory.create(
                session = session,
                brandLink = getDbBrandLink(session),
                dbFaireBrandProductOption = getDbFaireBrandProductOption(session, faireProductOptionToken),
            ) {
                pos_product_option = session.load(posProductOptionId)
            }
        }

        val publishedJobs = jobPublisher.publishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.first()) {
            assertThat(this.posLinkToken).isEqualTo(posLinkToken)
            assertThat(this.posProductId).isEqualTo(posProductId)
        }
    }

    @Test
    fun `should publish feedback job when an existing option match is updated to matched`() {
        val optionMatchId = createDbBrandProductOptionMatchForOnPostUpdate(matched = false)
        val expectedPosProductId = getPosProductIdFromOptionMatch(optionMatchId)
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        rematchBrandProductOptionMatch(optionMatchId)

        val publishedJobs = jobPublisher.publishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.first()) {
            assertThat(posLinkToken).isEqualTo(brandsPosTester.posLinkToken!!)
            assertThat(posProductId).isEqualTo(expectedPosProductId)
        }
    }

    @Test
    fun `should not publish feedback job when an unmatched option match is inserted`() {
        val (posProductOptionId, faireProductOptionToken) = createUnmatchedProductOptionPair()
        val (_, posProductId) = getPosLinkTokenAndPosProductId(posProductOptionId)
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        transactor.callPrimary { session ->
            brandProductOptionMatchFactory.create(
                session = session,
                brandLink = getDbBrandLink(session),
                dbFaireBrandProductOption = getDbFaireBrandProductOption(session, faireProductOptionToken),
            )
        }

        val publishedJobs = jobPublisher.publishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `should publish feedback jobs for both old and new products when pos_product_option changes`() {
        val (firstPosProduct, firstFaireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )
        val (secondPosProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )
        val firstFaireOptionToken = firstFaireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val firstExternalOptionId = firstPosProduct.variants.single().id!!.toString()
        val secondExternalOptionId = secondPosProduct.variants.single().id!!.toString()
        val (oldPosProductId, newPosProductId) = transactor.callPrimaryReadOnly { session ->
            val oldId = PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = firstExternalOptionId,
            ).product.id
            val newId = PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = secondExternalOptionId,
            ).product.id
            Pair(oldId, newId)
        }
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        brandsPosTester.matchSingle(
            productOptionToken = firstFaireOptionToken,
            externalOptionId = secondExternalOptionId,

            releaseConflictingMatches = true,
        )

        val publishedJobs = jobPublisher.publishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()
        val publishedPosProductIds = publishedJobs.mapToSet { it.posProductId }
        assertThat(publishedPosProductIds).contains(oldPosProductId, newPosProductId)
        assertThat(publishedJobs).allSatisfy {
            assertThat(it.posLinkToken).isEqualTo(brandsPosTester.posLinkToken!!)
        }
    }

    @Test
    fun `should publish feedback job when match_status changes from MATCHED to unmatched`() {
        val optionMatchId = createDbBrandProductOptionMatchForOnPostUpdate(matched = true)
        val expectedPosProductId = getPosProductIdFromOptionMatch(optionMatchId)
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        unmatchBrandProductOptionMatch(optionMatchId)

        val publishedJobs = jobPublisher.publishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.first()) {
            assertThat(posLinkToken).isEqualTo(brandsPosTester.posLinkToken!!)
            assertThat(posProductId).isEqualTo(expectedPosProductId)
        }
    }

    private fun createUnmatchedProductOptionPair(
        tester: BrandsPosTester = brandsPosTester,
    ): Pair<Id<DbPosProductOption>, Token<PRODUCT_OPTION>> {
        val (posProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = tester,
            numberOfVariants = 1,
            numberOfUnmatchedVariants = 1,
        )
        val unmatchedPosProductOptionExternalId = posProduct.options.last().id
        val unmatchedFaireProductOptionToken = faireProduct.options.last().token!!.toToken<PRODUCT_OPTION>()

        return transactor.callPrimary { session ->
            val dbPosProductOption = PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = tester.posLinkId!!,
                externalId = unmatchedPosProductOptionExternalId!!.toString(),
            )
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = tester.getBrandLinkId(),
                faireOptionToken = unmatchedFaireProductOptionToken,
            )
            session.delete(dbBrandProductOptionMatch)
            Pair(dbPosProductOption.id, unmatchedFaireProductOptionToken)
        }
    }

    private fun createDbBrandProductOptionMatchForOnPostUpdate(
        matched: Boolean,
        tester: BrandsPosTester = brandsPosTester,
    ): Id<DbBrandProductOptionMatch> {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = tester,
            numberOfVariants = 1,
            numberOfUnmatchedVariants = 0,
        )
        val faireProductOption = faireProduct.options.single()

        val optionMatchId = transactor.callPrimary { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = tester.getBrandLinkId(),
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
        return optionMatchId
    }

    private fun rematchBrandProductOptionMatch(optionMatchId: Id<DbBrandProductOptionMatch>) {
        transactor.callPrimary { session ->
            val dbBrandProductOptionMatch = session.load(optionMatchId)
            val dbPosProductOption = dbBrandProductOptionMatch.pos_product_option!!
            dbPosProductOption.undelete(clock)
            session.update(dbPosProductOption)

            dbBrandProductOptionMatch.recomputeMatchStatus()
            session.update(dbBrandProductOptionMatch)
        }
    }

    private fun unmatchBrandProductOptionMatch(optionMatchId: Id<DbBrandProductOptionMatch>) {
        transactor.callPrimary { session ->
            val dbBrandProductOptionMatch = session.load(optionMatchId)
            dbBrandProductOptionMatch.ignoreMatch()
            session.update(dbBrandProductOptionMatch)
        }
    }

    private fun getDbBrandLink(session: ReadSession, tester: BrandsPosTester = brandsPosTester): DbBrandLink {
        return session.load(tester.getBrandLinkId())
    }

    private fun getDbFaireBrandProductOption(
        session: ReadSession,
        token: Token<PRODUCT_OPTION>,
    ): DbFaireBrandProductOption {
        return FaireBrandProductOptionQueries.findByToken(session, token)
    }

    private fun getPosLinkTokenAndPosProductId(
        posProductOptionId: Id<DbPosProductOption>,
    ): Pair<Token<RETAILER_POS_LINK>, Id<DbPosProduct>> {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductOptionId).product
            Pair(dbPosProduct.pos_link.token, dbPosProduct.id)
        }
    }

    private fun getPosProductIdFromOptionMatch(optionMatchId: Id<DbBrandProductOptionMatch>): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            session.load(optionMatchId).pos_product_option!!.product.id
        }
    }
}
