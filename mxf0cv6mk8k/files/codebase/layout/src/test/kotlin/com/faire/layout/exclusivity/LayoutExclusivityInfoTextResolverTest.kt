package com.faire.layout.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.exclusivity_promo.ExclusivityPromoLabelRenderer
import com.faire.layout.persistence.DbExclusivityAgreement
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_detail_page.producers.ExclusivityAgreementStateProducerGraph
import com.faire.proto.data.Brand
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.ExclusivitySetting.EXCLUSIVITY_PROMO_BANNER_ICON
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.NullSource

private const val BRAND_NAME = "b_name"
private const val BANNER_ICON_URL = "https://cdn.faire.com/banner.png"
private val AGREEMENT_END_AT = DateTime.parse("2026-12-31T00:00:00Z")

@TagProductArea(ProductArea.EXCLUSIVITY)
internal class LayoutExclusivityInfoTextResolverTest {
    private val exclusivityPromoLabelRenderer = mockk<ExclusivityPromoLabelRenderer>()
    private val settings = mockk<Settings> {
        every { get(EXCLUSIVITY_PROMO_BANNER_ICON) } returns BANNER_ICON_URL
    }
    private val sessionData = mockk<SessionData>()
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns sessionData
    }
    private val exclusivityCommitmentSpendReader = mockk<LayoutExclusivityCommitmentSpendReader>()
    private val session = mockk<ReadSession>()
    private val transactor = mockk<Transactor> {
        every { callReplicaReadOnly<Any?>(any()) } answers {
            val block = firstArg<(ReadSession) -> Any?>()
            block(session)
        }
    }
    private val exclusivityAgreementStateProducerGraph = mockk<ExclusivityAgreementStateProducerGraph>()
    private val resolver = LayoutExclusivityInfoTextResolver(
        exclusivityAgreementStateProducerGraph = exclusivityAgreementStateProducerGraph,
        exclusivityCommitmentSpendReader = exclusivityCommitmentSpendReader,
        exclusivityPromoLabelRenderer = exclusivityPromoLabelRenderer,
        sessionDataProvider = sessionDataProvider,
        settings = settings,
        transactor = transactor,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(token = retailerToken.id)
    private val brand = Brand(token = brandToken.id, name = BRAND_NAME)
    private val agreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>()
    private val agreementStartAt = AGREEMENT_END_AT.minusYears(1)
    private val activeAgreement = mockk<DbExclusivityAgreement> {
        every { token } returns agreementToken
        every { this@mockk.retailerToken } returns null
        every { this@mockk.brandToken } returns this@LayoutExclusivityInfoTextResolverTest.brandToken
        every { state } returns ExclusivityAgreement.State.ACTIVE
        every { startAt } returns agreementStartAt
        every { endAt } returns AGREEMENT_END_AT
        every { concludedAt } returns null
        every { previousAgreementToken } returns null
        every { minimumSpendAmountCents } returns null
        every { minimumSpendCurrency } returns null
    }

    private val activeAgreementSummary = ExclusivityAgreementSummary(activeAgreement)

    @BeforeEach
    fun setUp() {
        mockkObject(ExclusivityAgreementQueries)
        every {
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = setOf(brandToken),
            )
        } returns listOf(activeAgreement)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ExclusivityAgreementQueries)
    }

    @Test
    fun `renders an available state with the banner icon and no end date or remaining spend`() {
        val message = InformationMessage(type = InformationMessage.Type.EXCLUSIVITY_AVAILABLE)
        every {
            exclusivityPromoLabelRenderer.buildExclusivityInfoText(
                retailerToken = retailerToken,
                brandToken = brandToken,
                brandName = BRAND_NAME,
                exclusivityAvailabilityState = State.AVAILABLE,
                exclusivityAvailabilityExpiresAt = null,
                exclusivityCommitmentRemainingSpending = null,
                hasOtherExclusivityAgreement = true,
                bannerIconUrl = BANNER_ICON_URL,
            )
        } returns message

        val result = resolver.render(
            retailerToken = retailerToken,
            brand = brand,
            state = State.AVAILABLE,
            hasOtherExclusivityAgreement = true,
        )

        assertThat(result).isEqualTo(message)
    }

    @ParameterizedTest
    @EnumSource(value = State::class, names = ["ACTIVE", "PENDING"])
    fun `renders an active or pending state with the agreement end date and remaining commitment spend`(state: State) {
        val commitmentRemaining = moneyOf(55_00L, USD)
        every {
            exclusivityCommitmentSpendReader.getRetailerCommitmentSpend(
                session = session,
                agreement = activeAgreementSummary,
            )
        } returns LayoutExclusivityCommitmentSpend(
            commitmentSpent = moneyOf(145_00L, USD),
            commitmentRemaining = commitmentRemaining,
        )
        val message = InformationMessage(type = InformationMessage.Type.EXCLUSIVITY_ACTIVE)
        every {
            exclusivityPromoLabelRenderer.buildExclusivityInfoText(
                retailerToken = retailerToken,
                brandToken = brandToken,
                brandName = BRAND_NAME,
                exclusivityAvailabilityState = state,
                exclusivityAvailabilityExpiresAt = AGREEMENT_END_AT,
                exclusivityCommitmentRemainingSpending = commitmentRemaining,
                hasOtherExclusivityAgreement = false,
                bannerIconUrl = BANNER_ICON_URL,
            )
        } returns message

        val result = resolver.render(
            retailerToken = retailerToken,
            brand = brand,
            state = state,
            hasOtherExclusivityAgreement = false,
        )

        assertThat(result).isEqualTo(message)
    }

    /**
     * The renderer mock is left unstubbed, so rendering a "spend met" message from the end date alone would fail
     * rather than pass.
     */
    @ParameterizedTest
    @EnumSource(value = State::class, names = ["ACTIVE", "PENDING"])
    fun `renders nothing for an active or pending state whose commitment spend is not backfilled`(state: State) {
        every {
            exclusivityCommitmentSpendReader.getRetailerCommitmentSpend(
                session = session,
                agreement = activeAgreementSummary,
            )
        } returns null

        val result = resolver.render(
            retailerToken = retailerToken,
            brand = brand,
            state = state,
            hasOtherExclusivityAgreement = false,
        )

        assertThat(result).isNull()
    }

    @ParameterizedTest
    @EnumSource(
        value = State::class,
        names = ["BLOCKED", "ZIPCODE_BLOCKED", "UNSETTLED_AGREEMENT", "REQUESTED", "NOT_AVAILABLE"],
    )
    fun `delegates non-active states without reading agreement spend`(state: State) {
        val message = InformationMessage(text = "delegated")
        every {
            exclusivityPromoLabelRenderer.buildExclusivityInfoText(
                retailerToken = retailerToken,
                brandToken = brandToken,
                brandName = BRAND_NAME,
                exclusivityAvailabilityState = state,
                exclusivityAvailabilityExpiresAt = null,
                exclusivityCommitmentRemainingSpending = null,
                hasOtherExclusivityAgreement = false,
                bannerIconUrl = BANNER_ICON_URL,
            )
        } returns message

        val result = resolver.render(
            retailerToken = retailerToken,
            brand = brand,
            state = state,
            hasOtherExclusivityAgreement = false,
        )

        assertThat(result).isEqualTo(message)
        verify(exactly = 0) {
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsForRetailer(any(), any(), any())
        }
        verify(exactly = 0) {
            exclusivityCommitmentSpendReader.getRetailerCommitmentSpend(any(), any())
        }
    }

    @Test
    fun `resolves nothing for a logged-out retailer`() {
        assertThat(resolver.resolve(retailer = null, brand = brand)).isNull()
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = State::class, names = ["BLOCKED"])
    fun `returns the evaluated state even when there is no message`(state: State?) {
        every { settings.get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns true
        every { sessionData.retailerToken } returns retailerToken
        every {
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsBrandTokensForRetailer(session, retailerToken)
        } returns setOf()
        every {
            exclusivityAgreementStateProducerGraph.produces(brandToken)
        } returns state?.let { mapOf(brandToken to it) }.orEmpty()
        every {
            exclusivityPromoLabelRenderer.buildExclusivityInfoText(
                retailerToken = retailerToken,
                brandToken = brandToken,
                brandName = BRAND_NAME,
                exclusivityAvailabilityState = state,
                exclusivityAvailabilityExpiresAt = null,
                exclusivityCommitmentRemainingSpending = null,
                hasOtherExclusivityAgreement = false,
                bannerIconUrl = BANNER_ICON_URL,
            )
        } returns null

        assertThat(resolver.resolve(retailer = retailer, brand = brand))
            .isEqualTo(LayoutExclusivityInfoTextResolver.Resolution(state = state, message = null))
    }

    @Test
    fun `resolves nothing when exclusivity agreements are disabled for the retailer`() {
        every { settings.get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns false

        assertThat(resolver.resolve(retailer = retailer, brand = brand)).isNull()
    }

    @Test
    fun `resolves nothing for a retailer other than the session's`() {
        every { settings.get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns true
        every { sessionData.retailerToken } returns Token.generate<RETAILER>()

        assertThat(resolver.resolve(retailer = retailer, brand = brand)).isNull()
    }
}
