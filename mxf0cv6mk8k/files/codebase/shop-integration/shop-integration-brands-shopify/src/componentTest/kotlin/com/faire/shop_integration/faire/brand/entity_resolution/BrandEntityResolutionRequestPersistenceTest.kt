package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.getByToken
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.link.brand.DbBrandLink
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

private const val SHOPIFY_OPTION_COUNT = 3
private const val FAIRE_OPTION_COUNT = 5
private const val FIRST_SHOPIFY_VARIANT_ID = 44_000_000_001L
private const val SECOND_SHOPIFY_VARIANT_ID = 44_000_000_002L
private const val SHOPIFY_PRODUCT_ID = 8_000_000_001L
private const val PENDING_CONFIDENCE_SCORE = 0.65
private const val UPDATED_CONFIDENCE_SCORE = 0.72

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandEntityResolutionRequestPersistenceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var requestFactory: DbBrandEntityResolutionRequest.Factory

    @Inject
    private lateinit var requestOptionFactory: DbBrandEntityResolutionRequestOption.Factory

    @Inject
    private lateinit var requestStateFactory: DbBrandEntityResolutionRequestState.Factory

    @Inject
    private lateinit var pendingLinkFactory: DbBrandEntityResolutionPendingLink.Factory

    private val requestScheduledAt = DateTime(2026, 11, 12, 9, 30, 15, 123, DateTimeZone.UTC)

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester().getBrandLinkId()
    }

    @Test
    fun `request round-trips and generates a parseable token and a run id`() {
        val requestToken = createRequest()

        val dbRequest = transactor.callPrimaryReadOnly { session ->
            findRequest(session, requestToken)
        }

        with(dbRequest) {
            assertThat(TokenType.from(token.id)).isEqualTo(BRAND_ENTITY_RESOLUTION_REQUEST)
            assertThat(token.id.toToken<BRAND_ENTITY_RESOLUTION_REQUEST>()).isEqualTo(requestToken)
            assertThat(brandLink.id).isEqualTo(brandLinkId)
            assertThat(runId).isNotBlank()
            assertThat(scheduledAt.millis).isEqualTo(requestScheduledAt.millis)
            assertThat(shopifyOptionCount).isEqualTo(SHOPIFY_OPTION_COUNT)
            assertThat(faireOptionCount).isEqualTo(FAIRE_OPTION_COUNT)
        }
    }

    @Test
    fun `request options round-trip with their own tokens`() {
        val requestToken = createRequest()
        transactor.callPrimary { session ->
            val dbRequest = findRequest(session, requestToken)
            requestOptionFactory.create(session, dbRequest, FIRST_SHOPIFY_VARIANT_ID)
            requestOptionFactory.create(session, dbRequest, SECOND_SHOPIFY_VARIANT_ID)
        }

        val dbOptions = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandEntityResolutionRequestOptionTable) { options ->
                addEq(options.requestToken, requestToken)
            }.list()
        }

        assertThat(dbOptions.map { it.shopifyVariantId })
            .containsExactlyInAnyOrder(FIRST_SHOPIFY_VARIANT_ID, SECOND_SHOPIFY_VARIANT_ID)
        assertThat(dbOptions).allSatisfy { dbOption ->
            assertThat(TokenType.from(dbOption.token.id)).isEqualTo(BRAND_ENTITY_RESOLUTION_REQUEST_OPTION)
        }
    }

    @Test
    fun `request state is created pending with null timestamps and zero counts`() {
        val requestToken = createRequestWithState()

        with(transactor.callPrimaryReadOnly { session -> findState(session, requestToken) }) {
            assertThat(status).isEqualTo(BrandEntityResolutionRequestStatus.PENDING)
            assertThat(resultsReceivedAt).isNull()
            assertThat(completedAt).isNull()
            assertThat(matchedOptionCount).isEqualTo(0)
            assertThat(pendingOptionCount).isEqualTo(0)
            assertThat(importedOptionCount).isEqualTo(0)
            assertThat(failedOptionCount).isEqualTo(0)
            assertThat(lastProcessedRunItemKey).isNull()
        }
    }

    @Test
    fun `request state persists lifecycle updates`() {
        val requestToken = createRequestWithState()
        val resultsReceivedAt = requestScheduledAt.plusHours(1)
        val completedAt = requestScheduledAt.plusHours(2)
        val runId = transactor.callPrimaryReadOnly { session -> findRequest(session, requestToken).runId }
        val runItemKey = listOf(runId, SHOPIFY_PRODUCT_ID, SECOND_SHOPIFY_VARIANT_ID)
            .joinToString(BrandEntityResolutionMatchesTableDef.RUN_ITEM_KEY_SEPARATOR)
        transactor.callPrimary { session ->
            val dbState = findState(session, requestToken)
            dbState.status = BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED
            dbState.resultsReceivedAt = resultsReceivedAt
            dbState.completedAt = completedAt
            dbState.matchedOptionCount = 1
            dbState.pendingOptionCount = 2
            dbState.importedOptionCount = 3
            dbState.failedOptionCount = 4
            dbState.lastProcessedRunItemKey = runItemKey
            session.update(dbState)
        }

        with(transactor.callPrimaryReadOnly { session -> findState(session, requestToken) }) {
            assertThat(status).isEqualTo(BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED)
            assertThat(this.resultsReceivedAt!!.millis).isEqualTo(resultsReceivedAt.millis)
            assertThat(this.completedAt!!.millis).isEqualTo(completedAt.millis)
            assertThat(matchedOptionCount).isEqualTo(1)
            assertThat(pendingOptionCount).isEqualTo(2)
            assertThat(importedOptionCount).isEqualTo(3)
            assertThat(failedOptionCount).isEqualTo(4)
            assertThat(lastProcessedRunItemKey).isEqualTo(runItemKey)
            assertThat(version).isEqualTo(1)
        }
    }

    @Test
    fun `pending link round-trips keyed by the Faire product option token`() {
        val requestToken = createRequest()
        val faireProductOptionToken = Token.generate<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            pendingLinkFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                faireProductOptionToken = faireProductOptionToken,
                requestToken = requestToken,
                shopifyVariantId = FIRST_SHOPIFY_VARIANT_ID,
                confidenceScore = PENDING_CONFIDENCE_SCORE,
            )
        }

        with(transactor.callPrimaryReadOnly { session -> findPendingLink(session, faireProductOptionToken) }) {
            assertThat(brandLink.id).isEqualTo(brandLinkId)
            assertThat(this.requestToken).isEqualTo(requestToken)
            assertThat(shopifyVariantId).isEqualTo(FIRST_SHOPIFY_VARIANT_ID)
            assertThat(confidenceScore).isEqualTo(PENDING_CONFIDENCE_SCORE)
            assertThat(status).isEqualTo(BrandEntityResolutionPendingLinkStatus.PENDING)
        }
    }

    @Test
    fun `pending link persists updates`() {
        val requestToken = createRequest()
        val faireProductOptionToken = Token.generate<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            pendingLinkFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                faireProductOptionToken = faireProductOptionToken,
                requestToken = requestToken,
                shopifyVariantId = FIRST_SHOPIFY_VARIANT_ID,
                confidenceScore = PENDING_CONFIDENCE_SCORE,
            )
        }
        transactor.callPrimary { session ->
            val dbPendingLink = findPendingLink(session, faireProductOptionToken)
            dbPendingLink.shopifyVariantId = SECOND_SHOPIFY_VARIANT_ID
            dbPendingLink.confidenceScore = UPDATED_CONFIDENCE_SCORE
            dbPendingLink.status = BrandEntityResolutionPendingLinkStatus.CONFIRMED
            session.update(dbPendingLink)
        }

        with(transactor.callPrimaryReadOnly { session -> findPendingLink(session, faireProductOptionToken) }) {
            assertThat(shopifyVariantId).isEqualTo(SECOND_SHOPIFY_VARIANT_ID)
            assertThat(confidenceScore).isEqualTo(UPDATED_CONFIDENCE_SCORE)
            assertThat(status).isEqualTo(BrandEntityResolutionPendingLinkStatus.CONFIRMED)
            assertThat(version).isEqualTo(1)
        }
    }

    private fun createRequestWithState(): Token<BRAND_ENTITY_RESOLUTION_REQUEST> {
        val requestToken = createRequest()
        transactor.callPrimary { session ->
            requestStateFactory.create(session, findRequest(session, requestToken))
        }
        return requestToken
    }

    private fun createRequest(): Token<BRAND_ENTITY_RESOLUTION_REQUEST> {
        return transactor.callPrimary { session ->
            requestFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                scheduledAt = requestScheduledAt,
                shopifyOptionCount = SHOPIFY_OPTION_COUNT,
                faireOptionCount = FAIRE_OPTION_COUNT,
            ).token
        }
    }

    private fun findRequest(
        session: ReadSession,
        requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
    ): DbBrandEntityResolutionRequest {
        return session.getByToken<DbBrandEntityResolutionRequest, BRAND_ENTITY_RESOLUTION_REQUEST>(requestToken)!!
    }

    private fun findState(
        session: ReadSession,
        requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
    ): DbBrandEntityResolutionRequestState {
        return session.createYawnCriteria(DbBrandEntityResolutionRequestStateTable) { states ->
            addEq(states.requestToken, requestToken)
        }.uniqueResult()!!
    }

    private fun findPendingLink(
        session: ReadSession,
        faireProductOptionToken: Token<PRODUCT_OPTION>,
    ): DbBrandEntityResolutionPendingLink {
        return session.createYawnCriteria(DbBrandEntityResolutionPendingLinkTable) { pendingLinks ->
            addEq(pendingLinks.faireProductOptionToken, faireProductOptionToken)
        }.uniqueResult()!!
    }
}
