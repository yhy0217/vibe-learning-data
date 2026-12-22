package com.faire.catalogs.pricing_parity.backfill
import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewItemTestHelper
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserRole
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CSV_FILE_NAME = "msrp_review_assignment_backfill.csv"
private const val CSV_HEADER = "review_token,initial_reviewer_token,qa_reviewer_token"

@TagProductArea(ProductArea.PRICING_PARITY)
@MiskTest(startService = true)
internal class MsrpReviewAssignmentBackfillTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var itemTestHelper: MsrpReviewItemTestHelper

    @Inject
    private lateinit var auditTestHelper: MsrpReviewAuditTestHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `assigns initial and qa reviewers and stamps assigned-at timestamps`() {
        val itemToken = seedItemEligibleForInitialAndQaAssignment()
        val initialReviewer = createReviewer(
            role = UserRole.INITIAL_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.INITIALLY_REVIEW_MSRP_PRICING,
        )
        val qaReviewer = createReviewer(
            role = UserRole.QA_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.QA_MSRP_PRICING,
        )

        runBackfill(
            buildCsv(
                buildDataRow(
                    reviewToken = itemToken.id,
                    initialReviewerToken = initialReviewer.userToken().id,
                    qaReviewerToken = qaReviewer.userToken().id,
                ),
            ),
        )

        val dbItem = findItem(itemToken)
        assertThat(dbItem.initialReviewerToken).isEqualTo(initialReviewer.userToken())
        assertThat(dbItem.initialReviewAssignedAt).isEqualTo(clock.currentDateTime())
        assertThat(dbItem.qaReviewerToken).isEqualTo(qaReviewer.userToken())
        assertThat(dbItem.qaReviewAssignedAt).isEqualTo(clock.currentDateTime())
    }

    @Test
    fun `empty reviewer column is silently skipped`() {
        val itemToken = seedUnassignedItem()

        runBackfill(buildCsv(buildDataRow(reviewToken = itemToken.id)))

        val dbItem = findItem(itemToken)
        assertThat(dbItem.initialReviewerToken).isNull()
        assertThat(dbItem.initialReviewAssignedAt).isNull()
        assertThat(dbItem.qaReviewerToken).isNull()
        assertThat(dbItem.qaReviewAssignedAt).isNull()
    }

    @Test
    fun `skips assignment when reviewer user token does not exist`() {
        val itemToken = seedUnassignedItem()
        val nonExistentUserToken = "u:does_not_exist".toToken<USER>()

        runBackfill(
            buildCsv(
                buildDataRow(
                    reviewToken = itemToken.id,
                    initialReviewerToken = nonExistentUserToken.id,
                    qaReviewerToken = nonExistentUserToken.id,
                ),
            ),
        )

        val dbItem = findItem(itemToken)
        assertThat(dbItem.initialReviewerToken).isNull()
        assertThat(dbItem.qaReviewerToken).isNull()
    }

    @Test
    fun `skips initial assignment when initial review is already completed`() {
        val auditToken = auditTestHelper.createAudit(brandToken = brand.token)
        val originalReviewer = createReviewer(
            role = UserRole.INITIAL_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.INITIALLY_REVIEW_MSRP_PRICING,
        )
        itemTestHelper.seedCompletedReviewsFor(
            auditToken = auditToken,
            reviewerToken = originalReviewer.userToken(),
            completedAt = clock.currentDateTime(),
            count = 1,
            brand = brand,
        )
        val itemToken = findItemTokensForAudit(auditToken).single()

        val newReviewer = createReviewer(
            role = UserRole.INITIAL_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.INITIALLY_REVIEW_MSRP_PRICING,
        )

        runBackfill(
            buildCsv(
                buildDataRow(reviewToken = itemToken.id, initialReviewerToken = newReviewer.userToken().id),
            ),
        )

        val dbItem = findItem(itemToken)
        assertThat(dbItem.initialReviewerToken).isEqualTo(originalReviewer.userToken())
    }

    @Test
    fun `skips qa assignment when qa review is already completed`() {
        val auditToken = auditTestHelper.createAudit(brandToken = brand.token)
        val originalReviewer = createReviewer(
            role = UserRole.QA_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.QA_MSRP_PRICING,
        )
        itemTestHelper.seedCompletedQaReviewsFor(
            auditToken = auditToken,
            reviewerToken = originalReviewer.userToken(),
            completedAt = clock.currentDateTime(),
            count = 1,
            brand = brand,
        )
        val itemToken = findItemTokensForAudit(auditToken).single()

        val newReviewer = createReviewer(
            role = UserRole.QA_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.QA_MSRP_PRICING,
        )

        runBackfill(
            buildCsv(
                buildDataRow(reviewToken = itemToken.id, qaReviewerToken = newReviewer.userToken().id),
            ),
        )

        val dbItem = findItem(itemToken)
        assertThat(dbItem.qaReviewerToken).isEqualTo(originalReviewer.userToken())
    }

    @Test
    fun `skips assignment when item is currently escalated`() {
        val itemToken = seedItemEligibleForInitialAndQaAssignment()
        transactor.callPrimary { session ->
            val dbItem = session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
                addEq(items.token, itemToken)
            }.uniqueResult()!!
            dbItem.escalatedAt = clock.currentDateTime()
        }
        val initialReviewer = createReviewer(
            role = UserRole.INITIAL_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.INITIALLY_REVIEW_MSRP_PRICING,
        )
        val qaReviewer = createReviewer(
            role = UserRole.QA_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.QA_MSRP_PRICING,
        )

        runBackfill(
            buildCsv(
                buildDataRow(
                    reviewToken = itemToken.id,
                    initialReviewerToken = initialReviewer.userToken().id,
                    qaReviewerToken = qaReviewer.userToken().id,
                ),
            ),
        )

        val dbItem = findItem(itemToken)
        assertThat(dbItem.initialReviewerToken).isNull()
        assertThat(dbItem.initialReviewAssignedAt).isNull()
        assertThat(dbItem.qaReviewerToken).isNull()
        assertThat(dbItem.qaReviewAssignedAt).isNull()
    }

    @Test
    fun `skips row when review_token does not match an existing item`() {
        val itemToken = seedUnassignedItem()
        val reviewer = createReviewer(
            role = UserRole.INITIAL_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.INITIALLY_REVIEW_MSRP_PRICING,
        )
        val unknownReviewToken = "mri:does_not_exist".toToken<MSRP_REVIEW_ITEM>()

        runBackfill(
            buildCsv(
                buildDataRow(reviewToken = unknownReviewToken.id, initialReviewerToken = reviewer.userToken().id),
            ),
        )

        val dbItem = findItem(itemToken)
        assertThat(dbItem.initialReviewerToken).isNull()
        assertThat(dbItem.initialReviewAssignedAt).isNull()
    }

    @Test
    fun `dry run makes no db changes`() {
        val itemToken = seedItemEligibleForInitialAndQaAssignment()
        val initialReviewer = createReviewer(
            role = UserRole.INITIAL_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.INITIALLY_REVIEW_MSRP_PRICING,
        )
        val qaReviewer = createReviewer(
            role = UserRole.QA_REVIEWER_OF_MSRP_PRICING,
            capability = CapabilityEnum.QA_MSRP_PRICING,
        )

        runBackfill(
            buildCsv(
                buildDataRow(
                    reviewToken = itemToken.id,
                    initialReviewerToken = initialReviewer.userToken().id,
                    qaReviewerToken = qaReviewer.userToken().id,
                ),
            ),
            dryRun = true,
        )

        val dbItem = findItem(itemToken)
        assertThat(dbItem.initialReviewerToken).isNull()
        assertThat(dbItem.initialReviewAssignedAt).isNull()
        assertThat(dbItem.qaReviewerToken).isNull()
        assertThat(dbItem.qaReviewAssignedAt).isNull()
    }

    private fun seedUnassignedItem(): Token<MSRP_REVIEW_ITEM> {
        val auditToken = itemTestHelper.seedAuditWithUnassignedItems(brand = brand, count = 1)
        return findItemTokensForAudit(auditToken).single()
    }

    private fun seedItemEligibleForInitialAndQaAssignment(): Token<MSRP_REVIEW_ITEM> {
        val auditToken = itemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand = brand, count = 1)
        val itemToken = findItemTokensForAudit(auditToken).single()
        transactor.callPrimary { session ->
            val dbItem = session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
                addEq(items.token, itemToken)
            }.uniqueResult()!!
            dbItem.initialReviewCompletedAt = null
        }
        return itemToken
    }

    private fun findItemTokensForAudit(auditToken: Token<MSRP_REVIEW_AUDIT>): List<Token<MSRP_REVIEW_ITEM>> =
        transactor.callPrimaryReadOnly { session -> MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken) }

    private fun createReviewer(role: UserRole, capability: CapabilityEnum): AdminUserTester {
        return adminUserTesterFactory.create(
            additionalRoles = setOf(role),
            capabilities = setOf(capability),
        )
    }

    private fun AdminUserTester.userToken(): Token<USER> = basicUser.token!!.toToken()

    private fun runBackfill(csv: String, dryRun: Boolean = false) {
        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpReviewAssignmentBackfill, MsrpReviewAssignmentBackfill.Parameters>(
                params = MsrpReviewAssignmentBackfill.Parameters(csvFileName = CSV_FILE_NAME),
                dryRun = dryRun,
            )
        }
    }

    private fun uploadCsv(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = CSV_FILE_NAME,
            content = content,
        )
    }

    private fun findItem(itemToken: Token<MSRP_REVIEW_ITEM>) =
        transactor.callPrimaryReadOnly { session -> MsrpReviewItemQueries.findByToken(session, itemToken) }

    private fun buildCsv(vararg rows: String): String {
        val lines = mutableListOf(CSV_HEADER)
        lines.addAll(rows)
        return lines.joinToString("\n")
    }

    private fun buildDataRow(
        reviewToken: String,
        initialReviewerToken: String = "",
        qaReviewerToken: String = "",
    ): String {
        return listOf(reviewToken, initialReviewerToken, qaReviewerToken).joinToString(",")
    }
}
