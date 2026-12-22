package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.getByToken
import com.faire.shop_integration.faire.brand.entity_resolution.BrandEntityResolutionRequestStatus
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequest
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequestOptionTable
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequestStateTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REQUESTS_FILE_KEY = "entity_resolution/requests.csv"
private const val OPTIONS_FILE_KEY = "entity_resolution/request_options.csv"
private const val FIRST_VARIANT_ID = 44_000_000_001L
private const val SECOND_VARIANT_ID = 44_000_000_002L
private const val THIRD_VARIANT_ID = 44_000_000_003L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class LoadEntityResolutionRequestsS3BackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private val requestToken = Token.generate<BRAND_ENTITY_RESOLUTION_REQUEST>()
    private val requestScheduledAt = DateTime(2026, 11, 13, 15, 30, 0, 123, DateTimeZone.UTC)

    private lateinit var brandLinkToken: Token<RETAILER_POS_BRAND_LINK>
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandLinkToken = brandsPosTester.brandLinkToken!!
        brandLinkId = brandsPosTester.getBrandLinkId()
    }

    @Test
    fun `loads requests with their pending state and skips malformed lines and unknown brand links`() {
        val unknownBrandLinkRequestToken = Token.generate<BRAND_ENTITY_RESOLUTION_REQUEST>()

        loadRequests(
            "token,brand_link_token,scheduled_at,shopify_option_count,faire_option_count",
            requestLine(),
            "not,a,request",
            requestLine(token = unknownBrandLinkRequestToken, brandLinkToken = Token.generate()),
        )

        transactor.callPrimaryReadOnly { session ->
            with(findRequest(session, requestToken)!!) {
                assertThat(brandLink.id).isEqualTo(brandLinkId)
                assertThat(runId).isNotBlank()
                assertThat(scheduledAt.millis).isEqualTo(requestScheduledAt.millis)
                assertThat(shopifyOptionCount).isEqualTo(2)
                assertThat(faireOptionCount).isEqualTo(5)
            }
            assertThat(findStatuses(session, requestToken)).containsExactly(BrandEntityResolutionRequestStatus.PENDING)
            assertThat(findRequest(session, unknownBrandLinkRequestToken)).isNull()
        }
    }

    @Test
    fun `re-running the requests file does not duplicate rows`() {
        loadRequests(requestLine())
        loadRequests(requestLine())

        transactor.callPrimaryReadOnly { session ->
            assertThat(findStatuses(session, requestToken)).hasSize(1)
        }
    }

    @Test
    fun `loads options for an existing request and skips duplicates and unknown requests`() {
        loadRequests(requestLine())
        val firstOptionToken = Token.generate<BRAND_ENTITY_RESOLUTION_REQUEST_OPTION>()

        loadOptions(
            optionLine(firstOptionToken, requestToken, FIRST_VARIANT_ID),
            optionLine(Token.generate(), requestToken, SECOND_VARIANT_ID),
            optionLine(firstOptionToken, requestToken, THIRD_VARIANT_ID),
            optionLine(Token.generate(), requestToken, FIRST_VARIANT_ID),
            optionLine(Token.generate(), Token.generate(), FIRST_VARIANT_ID),
            "not,an,option,line",
        )

        transactor.callPrimaryReadOnly { session ->
            val options = findOptions(session, requestToken)
            assertThat(options.map { it.second }).containsExactlyInAnyOrder(FIRST_VARIANT_ID, SECOND_VARIANT_ID)
            assertThat(options.map { it.first }).contains(firstOptionToken)
        }
    }

    @Test
    fun `dry runs write nothing`() {
        loadRequests(requestLine(), dryRun = true)

        transactor.callPrimaryReadOnly { session ->
            assertThat(findRequest(session, requestToken)).isNull()
            assertThat(findStatuses(session, requestToken)).isEmpty()
        }

        loadRequests(requestLine())
        loadOptions(optionLine(Token.generate(), requestToken, FIRST_VARIANT_ID), dryRun = true)

        transactor.callPrimaryReadOnly { session ->
            assertThat(findOptions(session, requestToken)).isEmpty()
        }
    }

    @Test
    fun `rejects a file link that is not an S3 link`() {
        assertThatThrownBy {
            backfila.runBackfill<LoadEntityResolutionRequestsS3Backfill, EntityResolutionS3CsvBackfillParameters>(
                params = EntityResolutionS3CsvBackfillParameters(s3FileLink = "https://example.com/requests.csv"),
            )
        }.hasMessageContaining("S3 URL")
    }

    private fun requestLine(
        token: Token<BRAND_ENTITY_RESOLUTION_REQUEST> = requestToken,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK> = this.brandLinkToken,
    ) = "${token.id},${brandLinkToken.id},$requestScheduledAt,2,5"

    private fun optionLine(
        token: Token<BRAND_ENTITY_RESOLUTION_REQUEST_OPTION>,
        requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
        shopifyVariantId: Long,
    ) = "${token.id},${requestToken.id},$shopifyVariantId"

    private fun loadRequests(vararg lines: String, dryRun: Boolean = false) {
        runLoad<LoadEntityResolutionRequestsS3Backfill>(REQUESTS_FILE_KEY, lines, dryRun)
    }

    private fun loadOptions(vararg lines: String, dryRun: Boolean = false) {
        runLoad<LoadEntityResolutionRequestOptionsS3Backfill>(OPTIONS_FILE_KEY, lines, dryRun)
    }

    private inline fun <reified B : EntityResolutionS3CsvBackfill<*, *>> runLoad(
        fileKey: String,
        lines: Array<out String>,
        dryRun: Boolean,
    ) {
        env.of(STAGING2) {
            val bucket = S3Buckets.getTempEngineeringBucket(env)
            s3Client.put(bucketName = bucket, fileName = fileKey, content = lines.joinToString("\n"))
            backfila.runBackfill<B, EntityResolutionS3CsvBackfillParameters>(
                params = EntityResolutionS3CsvBackfillParameters(s3FileLink = "s3://$bucket/$fileKey"),
                dryRun = dryRun,
            )
        }
    }

    private fun findRequest(
        session: ReadSession,
        token: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
    ): DbBrandEntityResolutionRequest? =
        session.getByToken<DbBrandEntityResolutionRequest, BRAND_ENTITY_RESOLUTION_REQUEST>(token)

    private fun findStatuses(session: ReadSession, token: Token<BRAND_ENTITY_RESOLUTION_REQUEST>) =
        session.createYawnCriteria(DbBrandEntityResolutionRequestStateTable) { states ->
            addEq(states.requestToken, token)
        }.list().map { it.status }

    private fun findOptions(session: ReadSession, token: Token<BRAND_ENTITY_RESOLUTION_REQUEST>) =
        session.createYawnCriteria(DbBrandEntityResolutionRequestOptionTable) { options ->
            addEq(options.requestToken, token)
        }.list().map { it.token to it.shopifyVariantId }
}
