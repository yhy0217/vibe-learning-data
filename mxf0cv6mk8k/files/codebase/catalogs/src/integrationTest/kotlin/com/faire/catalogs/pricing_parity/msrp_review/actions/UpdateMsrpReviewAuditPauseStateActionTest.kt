package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.api.ApiException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.UpdateMsrpReviewAuditPauseStateAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.UpdateMsrpReviewAuditPauseStateRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class UpdateMsrpReviewAuditPauseStateActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var auditTestHelper: MsrpReviewAuditTestHelper

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var admin: AdminUserTester

    @BeforeEach
    fun setUp() {
        admin = adminUserTesterFactory.create()
    }

    @Test
    fun `pauses an audit`() {
        val brandToken = brandBuilderProvider.get().build().token
        val auditToken = auditTestHelper.createAudit(brandToken = brandToken)

        admin.action<UpdateMsrpReviewAuditPauseStateAction>()
            .updateMsrpReviewAuditPauseState(
                UpdateMsrpReviewAuditPauseStateRequest(
                    auditToken = auditToken.id,
                    shouldPause = true,
                ),
            )

        val dbAudit = transactor.callPrimaryReadOnly { session ->
            MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken)!!
        }
        assertThat(dbAudit.isPaused).isTrue()
    }

    @Test
    fun `unpauses an audit`() {
        val brandToken = brandBuilderProvider.get().build().token
        val auditToken = auditTestHelper.createAudit(brandToken = brandToken)

        admin.action<UpdateMsrpReviewAuditPauseStateAction>()
            .updateMsrpReviewAuditPauseState(
                UpdateMsrpReviewAuditPauseStateRequest(
                    auditToken = auditToken.id,
                    shouldPause = true,
                ),
            )

        admin.action<UpdateMsrpReviewAuditPauseStateAction>()
            .updateMsrpReviewAuditPauseState(
                UpdateMsrpReviewAuditPauseStateRequest(
                    auditToken = auditToken.id,
                    shouldPause = false,
                ),
            )

        val dbAudit = transactor.callPrimaryReadOnly { session ->
            MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken)!!
        }
        assertThat(dbAudit.isPaused).isFalse()
    }

    @Test
    fun `returns 400 when pausing an audit that is ready for brand`() {
        val brandToken = brandBuilderProvider.get().build().token
        val auditToken = auditTestHelper.createAudit(
            brandToken = brandToken,
            state = MsrpReviewAuditState.READY_FOR_BRAND,
        )

        assertThatThrownBy {
            admin.action<UpdateMsrpReviewAuditPauseStateAction>()
                .updateMsrpReviewAuditPauseState(
                    UpdateMsrpReviewAuditPauseStateRequest(
                        auditToken = auditToken.id,
                        shouldPause = true,
                    ),
                )
        }.isInstanceOf(ApiException::class.java)
            .extracting("statusCode")
            .isEqualTo(400)
    }

    @Test
    fun `returns 404 for an unknown audit token`() {
        val unknownAuditToken = Token.generate<MSRP_REVIEW_AUDIT>()

        assertThatThrownBy {
            admin.action<UpdateMsrpReviewAuditPauseStateAction>()
                .updateMsrpReviewAuditPauseState(
                    UpdateMsrpReviewAuditPauseStateRequest(
                        auditToken = unknownAuditToken.id,
                        shouldPause = true,
                    ),
                )
        }.isInstanceOf(ApiException::class.java)
            .extracting("statusCode")
            .isEqualTo(404)
    }
}
