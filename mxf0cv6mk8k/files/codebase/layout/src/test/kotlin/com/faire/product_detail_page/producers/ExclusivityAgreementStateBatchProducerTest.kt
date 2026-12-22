package com.faire.product_detail_page.producers

import com.faire.brand.restrictions.InternalBrandTokensProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.exclusivity_access.ExclusivityAccessService
import com.faire.layout.exclusivity.ExclusivityAgreementRequestSummary
import com.faire.layout.exclusivity.ExclusivityAgreementSummary
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.proto.data.ExclusivityMinimum
import com.faire.proto.data.Retailer
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val BRAND_A = Token.generate<BRAND>()
private val BRAND_B = Token.generate<BRAND>()
private val BRAND_C = Token.generate<BRAND>()
private val BRAND_TOKENS = listOf(BRAND_A, BRAND_B, BRAND_C)
private val RETAILER_PROTO = Retailer(
    token = Token.generate<RETAILER>().id,
    businessCategory = Retailer.BusinessCategory.BRICK_AND_MORTAR,
    blockedFromExclusivity = false,
    bankrupted = false,
)
private val ONLINE_ONLY_RETAILER = RETAILER_PROTO.copy(businessCategory = Retailer.BusinessCategory.ONLINE_ONLY)
private val SOCIAL_SELLER_RETAILER = RETAILER_PROTO.copy(socialSeller = true)
private val SESSION_DATA = mockk<SessionData>()

@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ExclusivityAgreementStateBatchProducerTest {
    private val exclusivityAccessService = mockk<ExclusivityAccessService>()
    private val internalBrandTokensProvider = mockk<InternalBrandTokensProvider>()

    private val producer = ExclusivityAgreementStateBatchProducer(
        exclusivityAccessService,
        internalBrandTokensProvider,
    )

    @Test
    fun `returns an empty map when exclusivity computation is skipped`() {
        assertThat(produce(shouldSkipExclusivityComputation = true)).isEmpty()
    }

    @Test
    fun `returns an empty map when the retailer is not resolved`() {
        assertThat(produce(retailer = null)).isEmpty()
    }

    @Test
    fun `reports BLOCKED without consulting eligibility when the brand is area blocked`() {
        stubInternalBrandTokens()

        assertThat(produce(blockedByExclusivityAgreementsInArea = BRAND_TOKENS.associateWith { true }).values)
            .containsOnly(State.BLOCKED)
    }

    @Test
    fun `reports ZIPCODE_BLOCKED without consulting eligibility when the brand is zipcode blocked`() {
        stubInternalBrandTokens()

        assertThat(produce(brandRestrictedByRetailerZipcode = BRAND_TOKENS.associateWith { true }).values)
            .containsOnly(State.ZIPCODE_BLOCKED)
    }

    @Test
    fun `an area block outranks a zipcode block on the same brand`() {
        stubInternalBrandTokens()

        val states = produce(
            blockedByExclusivityAgreementsInArea = BRAND_TOKENS.associateWith { true },
            brandRestrictedByRetailerZipcode = BRAND_TOKENS.associateWith { true },
        )

        assertThat(states.values).containsOnly(State.BLOCKED)
    }

    @Test
    fun `a zipcode block outranks unsettled, active, pending, and requested states on the same brand`() {
        stubInternalBrandTokens()

        val states = produce(
            brandRestrictedByRetailerZipcode = BRAND_TOKENS.associateWith { true },
            unsettledAgreements = mapOf(BRAND_A to true),
            activeAgreements = mapOf(
                BRAND_B to ExclusivityAgreement.State.ACTIVE,
                BRAND_C to ExclusivityAgreement.State.PENDING,
            ),
            agreementRequests = BRAND_TOKENS.associateWith { true },
        )

        assertThat(states.values).containsOnly(State.ZIPCODE_BLOCKED)
    }

    @Test
    fun `an unsettled agreement outranks active, pending, and requested states on the same brand`() {
        stubInternalBrandTokens()

        val states = produce(
            unsettledAgreements = BRAND_TOKENS.associateWith { true },
            activeAgreements = mapOf(
                BRAND_A to ExclusivityAgreement.State.ACTIVE,
                BRAND_B to ExclusivityAgreement.State.PENDING,
            ),
            agreementRequests = mapOf(BRAND_C to true),
        )

        assertThat(states.values).containsOnly(State.UNSETTLED_AGREEMENT)
    }

    @Test
    fun `an unsettled agreement on one brand leaves another brand's active agreement intact while passing unsettled status to eligibility`() {
        stubInternalBrandTokens()
        stubEligibility(hasUnsettledAgreement = true, notEligible = true)

        val states = produce(
            unsettledAgreements = mapOf(BRAND_A to true),
            activeAgreements = mapOf(
                BRAND_A to ExclusivityAgreement.State.ACTIVE,
                BRAND_B to ExclusivityAgreement.State.ACTIVE,
            ),
        )

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.UNSETTLED_AGREEMENT,
                BRAND_B to State.ACTIVE,
                BRAND_C to State.NOT_AVAILABLE,
            ),
        )
    }

    @Test
    fun `active and pending agreements outrank a pending request and eligibility failures on the same brand`() {
        stubInternalBrandTokens()
        stubEligibility(notEligible = true)

        val states = produce(
            activeAgreements = mapOf(
                BRAND_A to ExclusivityAgreement.State.ACTIVE,
                BRAND_B to ExclusivityAgreement.State.PENDING,
            ),
            agreementRequests = BRAND_TOKENS.associateWith { true },
        )

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.ACTIVE,
                BRAND_B to State.PENDING,
                BRAND_C to State.REQUESTED,
            ),
        )
    }

    @Test
    fun `an online only retailer falls through both geographic branches`() {
        stubInternalBrandTokens()
        stubEligibility(retailer = ONLINE_ONLY_RETAILER)

        val states = produce(
            retailer = ONLINE_ONLY_RETAILER,
            blockedByExclusivityAgreementsInArea = BRAND_TOKENS.associateWith { true },
            brandRestrictedByRetailerZipcode = BRAND_TOKENS.associateWith { true },
        )

        assertThat(states.values).containsOnly(State.AVAILABLE)
    }

    @Test
    fun `a brick and mortar social seller falls through both geographic branches`() {
        stubInternalBrandTokens()
        stubEligibility(retailer = SOCIAL_SELLER_RETAILER)

        val states = produce(
            retailer = SOCIAL_SELLER_RETAILER,
            blockedByExclusivityAgreementsInArea = BRAND_TOKENS.associateWith { true },
            brandRestrictedByRetailerZipcode = BRAND_TOKENS.associateWith { true },
        )

        assertThat(states.values).containsOnly(State.AVAILABLE)
    }

    @Test
    fun `an unsettled agreement reports UNSETTLED_AGREEMENT and marks every other brand as unsettled`() {
        stubInternalBrandTokens()
        stubEligibility(hasUnsettledAgreement = true)

        val states = produce(unsettledAgreements = mapOf(BRAND_A to true))

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.UNSETTLED_AGREEMENT,
                BRAND_B to State.AVAILABLE,
                BRAND_C to State.AVAILABLE,
            ),
        )
    }

    @Test
    fun `an active agreement reports ACTIVE and any other agreement state reports PENDING`() {
        stubInternalBrandTokens()
        stubEligibility()

        val states = produce(
            activeAgreements = mapOf(
                BRAND_A to ExclusivityAgreement.State.ACTIVE,
                BRAND_B to ExclusivityAgreement.State.PENDING,
            ),
        )

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.ACTIVE,
                BRAND_B to State.PENDING,
                BRAND_C to State.AVAILABLE,
            ),
        )
    }

    @Test
    fun `only a brand with a pending agreement request reports REQUESTED`() {
        stubInternalBrandTokens()
        stubEligibility()

        val states = produce(agreementRequests = mapOf(BRAND_A to true))

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.REQUESTED,
                BRAND_B to State.AVAILABLE,
                BRAND_C to State.AVAILABLE,
            ),
        )
    }

    @Test
    fun `a brand restricted for the retailer reports NOT_AVAILABLE`() {
        stubInternalBrandTokens()
        stubEligibility()

        assertThat(produce(brandRestrictedByRetailerState = mapOf(BRAND_A to true)))
            .containsEntry(BRAND_A, State.NOT_AVAILABLE)
    }

    @Test
    fun `a brand restricted by the exclusivity credit balance reports NOT_AVAILABLE`() {
        stubInternalBrandTokens()
        stubEligibility()

        assertThat(produce(brandRestrictedByExclusivityCreditBalance = mapOf(BRAND_A to true)))
            .containsEntry(BRAND_A, State.NOT_AVAILABLE)
    }

    @Test
    fun `a brand restricted by agreements within the payment period reports NOT_AVAILABLE`() {
        stubInternalBrandTokens()
        stubEligibility()

        assertThat(produce(brandRestrictedByAgreementsWithinPaymentPeriod = mapOf(BRAND_A to true)))
            .containsEntry(BRAND_A, State.NOT_AVAILABLE)
    }

    @Test
    fun `an ineligible retailer reports NOT_AVAILABLE for every brand`() {
        stubInternalBrandTokens()
        stubEligibility(notEligible = true)

        assertThat(produce().values).containsOnly(State.NOT_AVAILABLE)
    }

    @Test
    fun `a retailer whose blocked from exclusivity flag is not replicated reports NOT_AVAILABLE for every brand`() {
        stubInternalBrandTokens()

        assertThat(produce(retailer = RETAILER_PROTO.copy(blockedFromExclusivity = null)).values)
            .containsOnly(State.NOT_AVAILABLE)
    }

    @Test
    fun `a retailer whose bankrupted flag is not replicated reports NOT_AVAILABLE for every brand`() {
        stubInternalBrandTokens()

        assertThat(produce(retailer = RETAILER_PROTO.copy(bankrupted = null)).values)
            .containsOnly(State.NOT_AVAILABLE)
    }

    @Test
    fun `a retailer whose eligibility flags are not replicated still reports its agreements`() {
        stubInternalBrandTokens()

        val states = produce(
            retailer = RETAILER_PROTO.copy(blockedFromExclusivity = null, bankrupted = null),
            activeAgreements = mapOf(BRAND_A to ExclusivityAgreement.State.ACTIVE),
            agreementRequests = mapOf(BRAND_B to true),
        )

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.ACTIVE,
                BRAND_B to State.REQUESTED,
                BRAND_C to State.NOT_AVAILABLE,
            ),
        )
    }

    @Test
    fun `a recently canceled agreement is passed through to the eligibility check per brand`() {
        stubInternalBrandTokens()
        stubEligibility()
        every {
            exclusivityAccessService.isRetailerNotEligibleForExclusivityWithBrand(
                SESSION_DATA,
                true,
                RETAILER_PROTO,
                true,
                true,
                false,
            )
        } returns true

        val states = produce(retailerHasCanceledExclusivityAgreements = mapOf(BRAND_A to true))

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.NOT_AVAILABLE,
                BRAND_B to State.AVAILABLE,
                BRAND_C to State.AVAILABLE,
            ),
        )
    }

    @Test
    fun `a missing brand order payment is passed through to the eligibility check`() {
        stubInternalBrandTokens()
        stubEligibility(hasCompletedPaymentForBrandOrder = false, notEligible = true)

        assertThat(produce(retailerHasCompletedPaymentForBrandOrder = false).values)
            .containsOnly(State.NOT_AVAILABLE)
    }

    @Test
    fun `an internal brand reports NOT_AVAILABLE`() {
        stubInternalBrandTokens(BRAND_A)
        stubEligibility()

        val states = produce()

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.NOT_AVAILABLE,
                BRAND_B to State.AVAILABLE,
                BRAND_C to State.AVAILABLE,
            ),
        )
    }

    @Test
    fun `an inactive brand reports NOT_AVAILABLE`() {
        stubInternalBrandTokens()
        stubEligibility()

        val states = produce(brandActiveStates = mapOf(BRAND_A to false, BRAND_B to true, BRAND_C to true))

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.NOT_AVAILABLE,
                BRAND_B to State.AVAILABLE,
                BRAND_C to State.AVAILABLE,
            ),
        )
    }

    @Test
    fun `an inactive brand with an agreement request still reports REQUESTED`() {
        stubInternalBrandTokens()
        stubEligibility()

        val states = produce(
            agreementRequests = mapOf(BRAND_A to true),
            brandActiveStates = BRAND_TOKENS.associateWith { false },
        )

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.REQUESTED,
                BRAND_B to State.NOT_AVAILABLE,
                BRAND_C to State.NOT_AVAILABLE,
            ),
        )
    }

    @Test
    fun `a brand with no replicated exclusivity minimum reports AVAILABLE`() {
        stubInternalBrandTokens()
        stubEligibility()

        assertThat(produce(brandExclusivityMinimums = mapOf()).values).containsOnly(State.AVAILABLE)
    }

    @Test
    fun `a brand with exclusivity disabled reports NOT_AVAILABLE`() {
        stubInternalBrandTokens()
        stubEligibility()

        val states = produce(
            brandExclusivityMinimums = mapOf(
                BRAND_A to ExclusivityMinimum(brandExclusivityEnabled = false),
                BRAND_B to ExclusivityMinimum(brandExclusivityEnabled = true),
            ),
        )

        assertThat(states).isEqualTo(
            mapOf(
                BRAND_A to State.NOT_AVAILABLE,
                BRAND_B to State.AVAILABLE,
                BRAND_C to State.AVAILABLE,
            ),
        )
    }

    private fun stubInternalBrandTokens(vararg brandTokens: Token<BRAND>) {
        every { internalBrandTokensProvider.get() } returns brandTokens.toSet()
    }

    private fun stubEligibility(
        retailer: Retailer = RETAILER_PROTO,
        hasCompletedPaymentForBrandOrder: Boolean = true,
        hasUnsettledAgreement: Boolean = false,
        notEligible: Boolean = false,
    ) {
        every {
            exclusivityAccessService.isRetailerNotEligibleForExclusivityWithBrand(
                SESSION_DATA,
                true,
                retailer,
                false,
                hasCompletedPaymentForBrandOrder,
                hasUnsettledAgreement,
            )
        } returns notEligible
    }

    private fun agreement(brandToken: Token<BRAND>, state: ExclusivityAgreement.State): ExclusivityAgreementSummary {
        return ExclusivityAgreementSummary(
            token = Token.generate(),
            retailerToken = null,
            brandToken = brandToken,
            state = state,
            startAt = DateTime.parse("2026-01-01T00:00:00Z"),
            endAt = DateTime.parse("2027-01-01T00:00:00Z"),
            concludedAt = null,
            previousAgreementToken = null,
            minimumSpendAmountCents = null,
            minimumSpendCurrency = null,
        )
    }

    private fun produce(
        activeAgreements: Map<Token<BRAND>, ExclusivityAgreement.State> = mapOf(),
        unsettledAgreements: Map<Token<BRAND>, Boolean> = mapOf(),
        agreementRequests: Map<Token<BRAND>, Boolean> = mapOf(),
        brandExclusivityMinimums: Map<Token<BRAND>, ExclusivityMinimum> = mapOf(),
        shouldSkipExclusivityComputation: Boolean = false,
        retailer: Retailer? = RETAILER_PROTO,
        retailerHasCanceledExclusivityAgreements: Map<Token<BRAND>, Boolean> = mapOf(),
        blockedByExclusivityAgreementsInArea: Map<Token<BRAND>, Boolean> = mapOf(),
        brandRestrictedByRetailerZipcode: Map<Token<BRAND>, Boolean> = mapOf(),
        brandRestrictedByRetailerState: Map<Token<BRAND>, Boolean> = mapOf(),
        brandRestrictedByExclusivityCreditBalance: Map<Token<BRAND>, Boolean> = mapOf(),
        brandRestrictedByAgreementsWithinPaymentPeriod: Map<Token<BRAND>, Boolean> = mapOf(),
        retailerHasCompletedPaymentForBrandOrder: Boolean = true,
        brandActiveStates: Map<Token<BRAND>, Boolean> = BRAND_TOKENS.associateWith { true },
    ): Map<Token<BRAND>, State> {
        return producer.produces(
            activeAgreements = activeAgreements.mapValues { (brandToken, state) -> agreement(brandToken, state) },
            unsettledAgreements = unsettledAgreements.filterValues { it }.mapValues { (brandToken, _) ->
                agreement(brandToken, ExclusivityAgreement.State.PROCESSING_PAYMENTS)
            },
            agreementRequests = agreementRequests.filterValues { it }.mapValues { (brandToken, _) ->
                ExclusivityAgreementRequestSummary(brandToken, ExclusivityAgreementRequest.State.REQUESTED)
            },
            brandExclusivityMinimums = brandExclusivityMinimums,
            shouldSkipExclusivityComputation = shouldSkipExclusivityComputation,
            sessionData = SESSION_DATA,
            retailer = retailer,
            retailerHasCanceledExclusivityAgreements = retailerHasCanceledExclusivityAgreements,
            blockedByExclusivityAgreementsInArea = blockedByExclusivityAgreementsInArea,
            brandRestrictedByRetailerZipcode = brandRestrictedByRetailerZipcode,
            brandRestrictedByRetailerState = brandRestrictedByRetailerState,
            brandRestrictedByExclusivityCreditBalance = brandRestrictedByExclusivityCreditBalance,
            brandRestrictedByAgreementsWithinPaymentPeriod = brandRestrictedByAgreementsWithinPaymentPeriod,
            retailerHasCompletedPaymentForBrandOrder = retailerHasCompletedPaymentForBrandOrder,
            brandActiveStates = brandActiveStates,
            brandTokens = BRAND_TOKENS,
        )
    }
}
