package com.faire.brand.exclusivity

import com.faire.brand.BrandViewExclusivityData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandPageExclusivityDataProducerTest {
    private val brandToken = Token.generate<BRAND>()
    private val info = BrandPageExclusivityInfo(
        state = State.AVAILABLE,
        agreementToken = null,
        agreementEndAt = null,
        agreementRequestState = null,
        retailerMinimumSpendProposal = null,
        brandMinimumSpendCounterOffer = null,
        commitmentRemaining = null,
    )
    private val data = BrandViewExclusivityData(promoCard = null, brandInfoCtaText = "details", brandInfoCtaLink = null)

    private val cardBuilder = mockk<BrandPageExclusivityCardBuilder>()
    private val requestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val producer = BrandPageExclusivityDataProducer(cardBuilder, requestInformation)

    @Test
    fun `produces nothing, and builds nothing, when the viewer has no exclusivity info`() {
        assertThat(producer.produce(brandToken, exclusivityInfo = null)).isNull()
    }

    @Test
    fun `builds the card for a mobile app request`() {
        every { requestInformation.getIfInScope() } returns mockk { every { isMobileApp } returns true }
        every { cardBuilder.build(info, brandToken, isMobile = true) } returns data

        assertThat(producer.produce(brandToken, info)).isSameAs(data)
    }

    @Test
    fun `builds the card for a request that is not from a mobile app`() {
        every { requestInformation.getIfInScope() } returns mockk { every { isMobileApp } returns false }
        every { cardBuilder.build(info, brandToken, isMobile = false) } returns data

        assertThat(producer.produce(brandToken, info)).isSameAs(data)
    }

    @Test
    fun `builds the card as not mobile when no request is in scope`() {
        every { requestInformation.getIfInScope() } returns null
        every { cardBuilder.build(info, brandToken, isMobile = false) } returns null

        assertThat(producer.produce(brandToken, info)).isNull()
    }
}
