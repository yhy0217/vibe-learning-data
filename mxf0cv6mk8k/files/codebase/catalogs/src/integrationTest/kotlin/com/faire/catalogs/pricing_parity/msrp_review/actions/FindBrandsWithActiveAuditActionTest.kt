package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.api.isGrpcInvalidArgumentContaining
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.pricing_parity.PricingParityRPCServiceClientsTestModule
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.FindBrandsWithActiveAuditAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.msrp_review.FindBrandsWithActiveAuditRequest
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewRPCServiceClient
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Mirrors the cap enforced inside [FindBrandsWithActiveAuditAction]; kept private so the production constant stays file-private. */
private const val MAX_BRAND_TOKENS_PER_REQUEST: Int = 500

@TagProductArea(ProductArea.PRICING_PARITY)
@MiskTest(startService = true)
internal class FindBrandsWithActiveAuditActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        PricingParityRPCServiceClientsTestModule,
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var msrpReviewAuditTestHelper: MsrpReviewAuditTestHelper

    @Inject
    private lateinit var msrpReviewRPCServiceClient: MsrpReviewRPCServiceClient

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    private lateinit var brandA: BrandEvent
    private lateinit var brandB: BrandEvent
    private lateinit var brandC: BrandEvent
    private lateinit var allBrandTokens: List<String>

    @BeforeEach
    fun setUp() {
        brandA = brandBuilderProvider.get().build()
        brandB = brandBuilderProvider.get().build()
        brandC = brandBuilderProvider.get().build()
        allBrandTokens = listOf(brandA.token.id, brandB.token.id, brandC.token.id)
    }

    @Test
    fun `returns empty response when no audits exist`() {
        val response = msrpReviewRPCServiceClient.FindBrandsWithActiveAudit().executeBlocking(
            FindBrandsWithActiveAuditRequest(brandTokens = allBrandTokens),
        )

        assertThat(response.activeAuditBrands).isEmpty()
    }

    @Test
    fun `returns brand with audit in non-terminal state`() {
        msrpReviewAuditTestHelper.createAudit(brandToken = brandB.token, state = MsrpReviewAuditState.IN_INITIAL_REVIEW)

        val response = msrpReviewRPCServiceClient.FindBrandsWithActiveAudit().executeBlocking(
            FindBrandsWithActiveAuditRequest(brandTokens = allBrandTokens),
        )

        assertThat(response.activeAuditBrands).containsExactlyInAnyOrder(brandB.token.id)
    }

    @Test
    fun `returns brands across all non-terminal states`() {
        msrpReviewAuditTestHelper.createAudit(brandToken = brandA.token, state = MsrpReviewAuditState.IN_INITIAL_REVIEW)
        msrpReviewAuditTestHelper.createAudit(brandToken = brandB.token, state = MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        msrpReviewAuditTestHelper.createAudit(brandToken = brandC.token, state = MsrpReviewAuditState.REVIEWS_COMPLETED)

        val response = msrpReviewRPCServiceClient.FindBrandsWithActiveAudit().executeBlocking(
            FindBrandsWithActiveAuditRequest(brandTokens = allBrandTokens),
        )

        assertThat(response.activeAuditBrands).containsExactlyInAnyOrder(
            brandA.token.id,
            brandB.token.id,
            brandC.token.id,
        )
    }

    @Test
    fun `excludes brand whose audit is in terminal READY_FOR_BRAND state`() {
        msrpReviewAuditTestHelper.createAudit(brandToken = brandB.token, state = MsrpReviewAuditState.READY_FOR_BRAND)

        val response = msrpReviewRPCServiceClient.FindBrandsWithActiveAudit().executeBlocking(
            FindBrandsWithActiveAuditRequest(brandTokens = allBrandTokens),
        )

        assertThat(response.activeAuditBrands).isEmpty()
    }

    @Test
    fun `duplicate brand tokens are deduplicated in the response`() {
        msrpReviewAuditTestHelper.createAudit(brandToken = brandB.token, state = MsrpReviewAuditState.IN_INITIAL_REVIEW)
        val duplicatedRequest = FindBrandsWithActiveAuditRequest(
            brandTokens = listOf(
                brandB.token.id,
                brandB.token.id,
                brandB.token.id,
                brandA.token.id,
            ),
        )

        val response = msrpReviewRPCServiceClient.FindBrandsWithActiveAudit().executeBlocking(duplicatedRequest)

        assertThat(response.activeAuditBrands).containsExactly(brandB.token.id)
    }

    @Test
    fun `over-cap request is rejected with INVALID_ARGUMENT`() {
        val tooMany = (0..MAX_BRAND_TOKENS_PER_REQUEST).map {
            tokenGenerator.generateToken<BRAND>(BRAND).id
        }
        assertThat(tooMany.size).isEqualTo(MAX_BRAND_TOKENS_PER_REQUEST + 1)

        assertThatThrownBy {
            msrpReviewRPCServiceClient.FindBrandsWithActiveAudit().executeBlocking(
                FindBrandsWithActiveAuditRequest(brandTokens = tooMany),
            )
        }.isGrpcInvalidArgumentContaining("Too many brand tokens in request")
    }

    @Test
    fun `empty request returns empty response without touching DB`() {
        // Even with an audit present, an empty input must return empty (and short-circuit).
        msrpReviewAuditTestHelper.createAudit(brandToken = brandA.token, state = MsrpReviewAuditState.IN_INITIAL_REVIEW)

        val response = msrpReviewRPCServiceClient.FindBrandsWithActiveAudit().executeBlocking(
            FindBrandsWithActiveAuditRequest(brandTokens = listOf()),
        )

        assertThat(response.activeAuditBrands).isEmpty()
    }
}
