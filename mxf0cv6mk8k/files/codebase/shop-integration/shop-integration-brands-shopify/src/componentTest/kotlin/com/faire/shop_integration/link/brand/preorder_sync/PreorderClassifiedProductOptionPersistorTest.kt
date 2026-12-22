package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus.DETECTED_PREORDER
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus.NOT_DETECTED_PREORDER
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus.PRODUCTS_UNMATCHED
import com.faire.shop_integration.preorder_sync.PreorderSyncClassifiedProductOptionEvent
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductDbSeeder
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderClassifiedProductOptionPersistorTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var posOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var posProductDbSeeder: PosProductDbSeeder

    @Inject
    private lateinit var faireProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var faireProductOptionFactory: DbFaireBrandProductOption.Factory

    @Inject
    private lateinit var classifiedProductOptionFactory: DbPreorderSyncClassifiedProductOption.Factory

    @Inject
    private lateinit var persistor: PreorderClassifiedProductOptionPersistor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var brandProductOptionMatchFactory: DbBrandProductOptionMatch.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var posLinkId: Id<DbPosLink>

    private lateinit var brandLinkId: Id<DbBrandLink>

    private lateinit var optionPairIds: List<OptionPairIds>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        posLinkId = brandsPosTester.posLinkId!!
        brandLinkId = brandsPosTester.getBrandLinkId()
        optionPairIds = createMatchedProduct(optionCount = 2)
        eventBus.clearAllEvents()
    }

    @Test
    fun `inserts a row only for the preorder options`() {
        val preorderPair = optionPairIds.first()

        val becamePreorderOptionTokens = persist(preorderPosProductOptionIds = setOf(preorderPair.posProductOptionId))

        assertThat(becamePreorderOptionTokens).containsExactly(preorderPair.faireProductOptionToken)
        assertThat(findStatusByOptionToken()).isEqualTo(mapOf(preorderPair.faireProductOptionToken to DETECTED_PREORDER))
        with(findClassifiedOption(preorderPair.faireProductOptionToken)) {
            assertThat(faireProductToken).isEqualTo(preorderPair.faireProductToken)
            assertThat(posProductOptionId).isEqualTo(preorderPair.posProductOptionId)
            assertThat(appliedToFaireProductAt).isNull()
        }
        with(takeEvents().single()) {
            assertThat(faireProductToken).isEqualTo(preorderPair.faireProductToken)
            assertThat(faireProductOptionToken).isEqualTo(preorderPair.faireProductOptionToken)
            assertThat(deleted).isFalse()
            assertThat(status).isEqualTo(PreorderClassificationStatus.DETECTED_PREORDER)
        }
    }

    @Test
    fun `records that preorder fields were applied on rows inserted for options created with them`() {
        val appliedPair = optionPairIds.first()
        val unappliedPair = optionPairIds.last()

        persist(
            preorderPosProductOptionIds = setOf(appliedPair.posProductOptionId, unappliedPair.posProductOptionId),
            appliedPosProductOptionIds = setOf(appliedPair.posProductOptionId),
        )

        with(findClassifiedOption(appliedPair.faireProductOptionToken)) {
            assertThat(appliedToFaireProductAt).isEqualTo(clock.currentInstant())
            assertThat(version).isEqualTo(0L)
        }
        assertThat(findClassifiedOption(unappliedPair.faireProductOptionToken).appliedToFaireProductAt).isNull()
        assertThat(takeEvents().map { it.faireProductOptionToken })
            .containsExactlyInAnyOrder(appliedPair.faireProductOptionToken, unappliedPair.faireProductOptionToken)
    }

    @Test
    fun `records that preorder fields were applied on an existing row that already matches its classification`() {
        val preorderPair = optionPairIds.first()
        createRow(preorderPair, status = DETECTED_PREORDER)
        eventBus.clearAllEvents()

        val becamePreorderOptionTokens = persist(
            preorderPosProductOptionIds = setOf(preorderPair.posProductOptionId),
            appliedPosProductOptionIds = setOf(preorderPair.posProductOptionId),
        )

        assertThat(becamePreorderOptionTokens).isEmpty()
        with(findClassifiedOption(preorderPair.faireProductOptionToken)) {
            assertThat(isDetectedPreorder).isTrue()
            assertThat(appliedToFaireProductAt).isEqualTo(clock.currentInstant())
        }
        assertThat(takeEvents().single().faireProductOptionToken).isEqualTo(preorderPair.faireProductOptionToken)
    }

    @Test
    fun `never clears or moves the applied time, including when the row is soft-deleted and undeleted`() {
        val preorderPair = optionPairIds.first()
        val preorderPosProductOptionIds = setOf(preorderPair.posProductOptionId)
        persist(preorderPosProductOptionIds = preorderPosProductOptionIds, appliedPosProductOptionIds = preorderPosProductOptionIds)
        val firstAppliedAt = clock.currentInstant()
        clock.advance(Duration.ofDays(1))

        persist(preorderPosProductOptionIds = setOf())
        assertThat(findClassifiedOption(preorderPair.faireProductOptionToken).isDetectedPreorder).isFalse()
        persist(preorderPosProductOptionIds = preorderPosProductOptionIds)
        persist(preorderPosProductOptionIds = preorderPosProductOptionIds, appliedPosProductOptionIds = preorderPosProductOptionIds)

        with(findClassifiedOption(preorderPair.faireProductOptionToken)) {
            assertThat(isDetectedPreorder).isTrue()
            assertThat(appliedToFaireProductAt).isEqualTo(firstAppliedAt)
        }
    }

    @Test
    fun `does not record applied for an option that is not a preorder`() {
        val nonPreorderPair = optionPairIds.first()
        createRow(nonPreorderPair, status = NOT_DETECTED_PREORDER)

        persist(preorderPosProductOptionIds = setOf(), appliedPosProductOptionIds = setOf(nonPreorderPair.posProductOptionId))

        assertThat(findClassifiedOption(nonPreorderPair.faireProductOptionToken).appliedToFaireProductAt).isNull()
    }

    @Test
    fun `re-points a detected preorder row at its current POS option`() {
        val preorderPair = optionPairIds.first()
        createRow(
            preorderPair,
            status = DETECTED_PREORDER,
            posProductOptionId = optionPairIds.last().posProductOptionId,
            applied = true,
        )
        eventBus.clearAllEvents()

        val becamePreorderOptionTokens = persist(preorderPosProductOptionIds = setOf(preorderPair.posProductOptionId))

        assertThat(becamePreorderOptionTokens).isEmpty()

        with(findClassifiedOption(preorderPair.faireProductOptionToken)) {
            assertThat(posProductOptionId).isEqualTo(preorderPair.posProductOptionId)
            assertThat(isDetectedPreorder).isTrue()
        }
        with(takeEvents().single()) {
            assertThat(faireProductOptionToken).isEqualTo(preorderPair.faireProductOptionToken)
            assertThat(deleted).isFalse()
        }
    }

    @Test
    fun `records a review-only option as a preorder without returning it for a push`() {
        val reviewOnlyPair = optionPairIds.first()
        val preorderPair = optionPairIds.last()

        val optionTokensToPush = persist(
            preorderPosProductOptionIds = setOf(reviewOnlyPair.posProductOptionId, preorderPair.posProductOptionId),
            reviewOnlyPosProductOptionIds = setOf(reviewOnlyPair.posProductOptionId),
        )

        assertThat(optionTokensToPush).containsExactly(preorderPair.faireProductOptionToken)
        assertThat(findStatusByOptionToken()).isEqualTo(
            mapOf(
                reviewOnlyPair.faireProductOptionToken to DETECTED_PREORDER,
                preorderPair.faireProductOptionToken to DETECTED_PREORDER,
            ),
        )
        assertThat(findClassifiedOption(reviewOnlyPair.faireProductOptionToken).appliedToFaireProductAt).isNull()
    }

    @Test
    fun `keeps an applied row applied and undeleted after the brand switches to review`() {
        val pair = optionPairIds.first()
        createRow(pair, status = DETECTED_PREORDER, applied = true)
        val appliedToFaireProductAt = findClassifiedOption(pair.faireProductOptionToken).appliedToFaireProductAt
        clock.advance(Duration.ofDays(1))
        eventBus.clearAllEvents()

        val optionTokensToPush = persist(
            preorderPosProductOptionIds = setOf(pair.posProductOptionId),
            reviewOnlyPosProductOptionIds = setOf(pair.posProductOptionId),
        )

        assertThat(optionTokensToPush).isEmpty()
        with(findClassifiedOption(pair.faireProductOptionToken)) {
            assertThat(isDetectedPreorder).isTrue()
            assertThat(this.appliedToFaireProductAt).isEqualTo(appliedToFaireProductAt)
        }
        assertThat(takeEvents()).isEmpty()
    }

    @Test
    fun `returns preorders already applied when including preorders already on Faire`() {
        val appliedPair = optionPairIds.first()
        val notPreorderPair = optionPairIds.last()
        createRow(appliedPair, status = DETECTED_PREORDER, applied = true)

        val optionTokensToPush = persist(
            preorderPosProductOptionIds = setOf(appliedPair.posProductOptionId),
            includePreordersAlreadyOnFaire = true,
        )

        assertThat(optionTokensToPush).containsExactly(appliedPair.faireProductOptionToken)
        assertThat(findStatusByOptionToken().keys).doesNotContain(notPreorderPair.faireProductOptionToken)
    }

    @Test
    fun `leaves out a review-only option never applied when including preorders already on Faire`() {
        val reviewOnlyPair = optionPairIds.first()
        val appliedPair = optionPairIds.last()
        createRow(reviewOnlyPair, status = DETECTED_PREORDER)
        createRow(appliedPair, status = DETECTED_PREORDER, applied = true)

        val optionTokensToPush = persist(
            preorderPosProductOptionIds = setOf(reviewOnlyPair.posProductOptionId, appliedPair.posProductOptionId),
            reviewOnlyPosProductOptionIds = setOf(reviewOnlyPair.posProductOptionId),
            includePreordersAlreadyOnFaire = true,
        )

        assertThat(optionTokensToPush).containsExactly(appliedPair.faireProductOptionToken)
    }

    @Test
    fun `publishes no event when an existing row already matches its classification`() {
        val preorderPair = optionPairIds.first()
        createRow(preorderPair, status = DETECTED_PREORDER)
        eventBus.clearAllEvents()

        persist(preorderPosProductOptionIds = setOf(preorderPair.posProductOptionId))

        assertThat(takeEvents()).isEmpty()
    }

    @Test
    fun `detects an existing row as a preorder again and marks one not detected for an option that is no longer a preorder`() {
        val preorderPair = optionPairIds.first()
        val nonPreorderPair = optionPairIds.last()
        createRow(preorderPair, status = NOT_DETECTED_PREORDER)
        createRow(nonPreorderPair, status = DETECTED_PREORDER)
        eventBus.clearAllEvents()

        val becamePreorderOptionTokens = persist(preorderPosProductOptionIds = setOf(preorderPair.posProductOptionId))

        assertThat(becamePreorderOptionTokens).containsExactly(preorderPair.faireProductOptionToken)

        assertThat(findStatusByOptionToken()).isEqualTo(
            mapOf(
                preorderPair.faireProductOptionToken to DETECTED_PREORDER,
                nonPreorderPair.faireProductOptionToken to NOT_DETECTED_PREORDER,
            ),
        )
        assertThat(takeEvents().associate { it.faireProductOptionToken to it.status }).isEqualTo(
            mapOf(
                preorderPair.faireProductOptionToken to DETECTED_PREORDER,
                nonPreorderPair.faireProductOptionToken to NOT_DETECTED_PREORDER,
            ),
        )
    }

    @Test
    fun `rewrites an unmatched row that is still not a preorder as not detected as a preorder`() {
        val pair = optionPairIds.first()
        createRow(pair, status = PRODUCTS_UNMATCHED)
        eventBus.clearAllEvents()

        val becamePreorderOptionTokens = persist(preorderPosProductOptionIds = setOf())

        assertThat(becamePreorderOptionTokens).isEmpty()
        assertThat(findStatusByOptionToken()).isEqualTo(mapOf(pair.faireProductOptionToken to NOT_DETECTED_PREORDER))
        assertThat(takeEvents().single().status).isEqualTo(NOT_DETECTED_PREORDER)
    }

    @Test
    fun `detects an unmatched row that is a preorder again`() {
        val pair = optionPairIds.first()
        createRow(pair, status = PRODUCTS_UNMATCHED)

        val becamePreorderOptionTokens = persist(preorderPosProductOptionIds = setOf(pair.posProductOptionId))

        assertThat(becamePreorderOptionTokens).containsExactly(pair.faireProductOptionToken)
        assertThat(findStatusByOptionToken()).isEqualTo(mapOf(pair.faireProductOptionToken to DETECTED_PREORDER))
    }

    @Test
    fun `publishes no event when a row not detected as a preorder is classified the same way`() {
        val pair = optionPairIds.first()
        createRow(pair, status = NOT_DETECTED_PREORDER)
        eventBus.clearAllEvents()

        persist(preorderPosProductOptionIds = setOf())

        assertThat(takeEvents()).isEmpty()
    }

    private fun takeEvents(): List<PreorderSyncClassifiedProductOptionEvent> {
        return eventBus.takeEvents<PreorderSyncClassifiedProductOptionEvent>()
    }

    @Test
    fun `marks stale classified options unmatched one page at a time`() {
        for (ids in optionPairIds) {
            createRow(ids, status = DETECTED_PREORDER)
        }

        val firstPage = markStaleClassifiedOptionsUnmatchedPage(minIdExclusive = Id.of(0))

        assertThat(firstPage.markedUnmatchedCount).isEqualTo(1)
        assertThat(findStatusByOptionToken()).isEqualTo(
            mapOf(
                optionPairIds.first().faireProductOptionToken to PRODUCTS_UNMATCHED,
                optionPairIds.last().faireProductOptionToken to DETECTED_PREORDER,
            ),
        )

        val secondPage = markStaleClassifiedOptionsUnmatchedPage(minIdExclusive = checkNotNull(firstPage.maxReadId))

        assertThat(secondPage.markedUnmatchedCount).isEqualTo(1)
        assertThat(findStatusByOptionToken().values).containsOnly(PRODUCTS_UNMATCHED)
        val lastPage = markStaleClassifiedOptionsUnmatchedPage(minIdExclusive = checkNotNull(secondPage.maxReadId))

        assertThat(lastPage).isEqualTo(
            PreorderClassifiedProductOptionPersistor.StaleClassifiedOptionsPage(
                maxReadId = null,
                markedUnmatchedCount = 0,
            ),
        )
    }

    @Test
    fun `reads past a page of live classified options to mark a stale one after it unmatched`() {
        val liveIds = optionPairIds.first()
        val staleIds = optionPairIds.last()
        jobPublisher.runJobs(false)
        transactor.callPrimary { session ->
            brandProductOptionMatchFactory.create(
                session = session,
                brandLink = session.load(brandLinkId),
                dbFaireBrandProductOption = FaireBrandProductOptionQueries.findByToken(
                    session,
                    liveIds.faireProductOptionToken,
                ),
            ) {
                pos_product_option = session.load(liveIds.posProductOptionId)
            }
        }
        createRow(liveIds, status = DETECTED_PREORDER)
        createRow(staleIds, status = DETECTED_PREORDER)

        val livePage = markStaleClassifiedOptionsUnmatchedPage(minIdExclusive = Id.of(0))

        assertThat(livePage.markedUnmatchedCount).isEqualTo(0)
        assertThat(livePage.maxReadId).isNotNull()
        assertThat(findStatusByOptionToken().values).containsOnly(DETECTED_PREORDER)

        val stalePage = markStaleClassifiedOptionsUnmatchedPage(minIdExclusive = checkNotNull(livePage.maxReadId))

        assertThat(stalePage.markedUnmatchedCount).isEqualTo(1)
        assertThat(findStatusByOptionToken()).isEqualTo(
            mapOf(
                liveIds.faireProductOptionToken to DETECTED_PREORDER,
                staleIds.faireProductOptionToken to PRODUCTS_UNMATCHED,
            ),
        )
    }

    private fun markStaleClassifiedOptionsUnmatchedPage(
        minIdExclusive: Id<DbPreorderSyncClassifiedProductOption>,
    ): PreorderClassifiedProductOptionPersistor.StaleClassifiedOptionsPage {
        return transactor.callPrimary { session ->
            persistor.markStaleClassifiedOptionsUnmatchedPage(
                session = session,
                brandLinkId = brandLinkId,
                minIdExclusive = minIdExclusive,
                batchSize = 1,
            )
        }
    }

    private fun persist(
        preorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
        reviewOnlyPosProductOptionIds: Set<Id<DbPosProductOption>> = setOf(),
        appliedPosProductOptionIds: Set<Id<DbPosProductOption>> = setOf(),
        includePreordersAlreadyOnFaire: Boolean = false,
    ): Set<Token<PRODUCT_OPTION>> {
        return transactor.callPrimary { session ->
            persistor.persistMatchedOptions(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                dbOptionPairs = optionPairIds.map { ids ->
                    FaireBrandProductOptionQueries.findByToken(session, ids.faireProductOptionToken) to
                        session.load(ids.posProductOptionId)
                },
                preorderPosProductOptionIds = preorderPosProductOptionIds,
                reviewOnlyPosProductOptionIds = reviewOnlyPosProductOptionIds,
                appliedPosProductOptionIds = appliedPosProductOptionIds,
                includePreordersAlreadyOnFaire = includePreordersAlreadyOnFaire,
            )
        }
    }

    private fun findClassifiedOption(optionToken: Token<PRODUCT_OPTION>): ClassifiedOption {
        return transactor.callPrimaryReadOnly { session ->
            val dbRow = PreorderSyncClassifiedProductOptionQueries
                .findByFaireProductOptionTokens(session, listOf(optionToken))
                .single()
            ClassifiedOption(
                faireProductToken = dbRow.faireProductToken,
                posProductOptionId = dbRow.posProductOptionId,
                isDetectedPreorder = dbRow.isDetectedPreorder,
                appliedToFaireProductAt = dbRow.appliedToFaireProductAt,
                version = dbRow.version,
            )
        }
    }

    private fun findStatusByOptionToken(): Map<Token<PRODUCT_OPTION>, PreorderClassificationStatus> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries
                .findByFaireProductOptionTokens(session, optionPairIds.map { it.faireProductOptionToken })
                .associate { dbRow -> dbRow.faireProductOptionToken to dbRow.status }
        }
    }

    private fun createRow(
        ids: OptionPairIds,
        status: PreorderClassificationStatus,
        posProductOptionId: Id<DbPosProductOption> = ids.posProductOptionId,
        applied: Boolean = false,
    ) {
        transactor.callPrimary { session ->
            val dbRow = classifiedProductOptionFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                posProductOptionId = posProductOptionId,
                faireProductToken = ids.faireProductToken,
                faireProductOptionToken = ids.faireProductOptionToken,
            )
            if (status != DETECTED_PREORDER) {
                dbRow.updateStatus(status)
            }
            if (applied) {
                dbRow.recordApplied(clock.currentInstant())
            }
            session.update(dbRow)
        }
    }

    private fun createMatchedProduct(optionCount: Int): List<OptionPairIds> {
        val posProductId = posProductDbSeeder.seed(posLinkId)
        return transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val dbFaireProduct = faireProductFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = session.load(brandLinkId).faire_brand.token,
                name = "Linen Shirt",
                description = null,
                unitMultiplier = null,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            List(optionCount) { index ->
                val dbPosOption = session.save(
                    posOptionFactory.createInstance(
                        dbPosLink = dbPosProduct.pos_link,
                        dbPosProduct = dbPosProduct,
                        externalId = "option-$index",
                        externalUpdatedAt = clock.currentInstant(),
                        transientJson = "{}",
                    ),
                )
                val dbFaireOption = faireProductOptionFactory.create(
                    session = session,
                    dbFaireBrandProduct = dbFaireProduct,
                    token = Token.generate(),
                    name = "Option $index",
                    faireCreatedAt = clock.currentInstant(),
                    faireUpdatedAt = clock.currentInstant(),
                )
                OptionPairIds(
                    posProductOptionId = dbPosOption.id,
                    faireProductToken = dbFaireProduct.token,
                    faireProductOptionToken = dbFaireOption.token,
                )
            }
        }
    }

    private data class ClassifiedOption(
        val faireProductToken: Token<PRODUCT>,
        val posProductOptionId: Id<DbPosProductOption>,
        val isDetectedPreorder: Boolean,
        val appliedToFaireProductAt: Instant?,
        val version: Long,
    )

    private data class OptionPairIds(
        val posProductOptionId: Id<DbPosProductOption>,
        val faireProductToken: Token<PRODUCT>,
        val faireProductOptionToken: Token<PRODUCT_OPTION>,
    )
}
