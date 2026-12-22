package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.AMAZON
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleIssueMembership
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpCycleIssueCandidate
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpIssueProgramResolver
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val REFERENCE_MSRP_CENTS = 1000L
private const val CURRENCY = "USD"
private val BRAND_TOKEN = Token.generate<BRAND>()
private val CAPTURED_AT = DateTime.parse("2026-10-01T00:00:00Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpIssueProgramResolverTest {
    @Test
    fun `an egregious overpriced non-Amazon issue belongs only to MSRP enforcement`() {
        assertThat(programsFor(source = BRAND_WEBSITE, isEgregious = true)).containsExactly(MSRP_ENFORCEMENT)
        assertThat(programsFor(source = SHOPIFY_INTEGRATION, isEgregious = true)).containsExactly(MSRP_ENFORCEMENT)
    }

    @Test
    fun `a non-egregious overpriced non-Amazon issue belongs to MSRP enforcement and overprice remediation`() {
        assertThat(programsFor(source = BRAND_WEBSITE, isEgregious = false))
            .containsExactly(MSRP_ENFORCEMENT, OVERPRICE_REMEDIATION)
    }

    @Test
    fun `an egregious overpriced Amazon issue belongs only to Amazon enforcement`() {
        assertThat(programsFor(source = AMAZON, isEgregious = true)).containsExactly(AMAZON_ENFORCEMENT)
    }

    @Test
    fun `a non-egregious overpriced Amazon issue belongs to Amazon enforcement and overprice remediation`() {
        assertThat(programsFor(source = AMAZON, isEgregious = false))
            .containsExactly(AMAZON_ENFORCEMENT, OVERPRICE_REMEDIATION)
    }

    @Test
    fun `a non-egregious underpriced issue belongs only to underprice remediation`() {
        assertThat(programsFor(issueType = UNDERPRICED, isEgregious = false)).containsExactly(UNDERPRICE_REMEDIATION)
        assertThat(programsFor(issueType = UNDERPRICED, source = AMAZON, isEgregious = false))
            .containsExactly(UNDERPRICE_REMEDIATION)
    }

    @Test
    fun `an egregious underpriced issue belongs to no program`() {
        assertThat(programsFor(issueType = UNDERPRICED, isEgregious = true)).isEmpty()
    }

    @Test
    fun `a null egregious flag counts as not egregious`() {
        assertThat(programsFor(isEgregious = null)).containsExactly(MSRP_ENFORCEMENT, OVERPRICE_REMEDIATION)
        assertThat(programsFor(issueType = UNDERPRICED, isEgregious = null)).containsExactly(UNDERPRICE_REMEDIATION)
    }

    @Test
    fun `a cycle snapshot maps to the same programs as the issue it was read from`() {
        assertThat(
            MsrpIssueProgramResolver.programsFor(
                BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(source = AMAZON, isEgregious = false),
            ),
        ).isEqualTo(programsFor(source = AMAZON, isEgregious = false))
        assertThat(
            MsrpIssueProgramResolver.programsFor(
                BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(issueType = UNDERPRICED, isEgregious = true),
            ),
        ).isEqualTo(programsFor(issueType = UNDERPRICED, isEgregious = true))
    }

    @Test
    fun `a cycle's issue filter holds the issues counting toward its program, egregious ones only for enforcement`() {
        val enforcementPrograms = setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT)
        val cases = ProductUniverseProductOptionPriceIssueType.entries.flatMap { issueType ->
            ProductUniverseProductOptionPriceSource.entries.flatMap { source ->
                listOf(true, false, null).map { isEgregious -> Triple(issueType, source, isEgregious) }
            }
        }

        for ((issueType, source, isEgregious) in cases) {
            val programs = programsFor(issueType = issueType, source = source, isEgregious = isEgregious)
            val candidate = MsrpCycleIssueCandidate(
                brandToken = BRAND_TOKEN,
                issueType = issueType,
                source = source,
                isEgregious = isEgregious,
                capturedAt = CAPTURED_AT,
                readyForActionsAt = null,
            )
            for (program in PricingProgram.entries) {
                val expected = program in programs && (program !in enforcementPrograms || isEgregious == true)
                assertThat(CycleIssueMembership.msrpIssueFilter(program)?.matches(candidate) == true)
                    .`as`("$program, $issueType, $source, isEgregious=$isEgregious")
                    .isEqualTo(expected)
            }
        }
    }

    private fun programsFor(
        issueType: ProductUniverseProductOptionPriceIssueType = OVERPRICED,
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
        isEgregious: Boolean?,
    ): Set<PricingProgram> = MsrpIssueProgramResolver.programsFor(
        MsrpMispricingIssue(
            brandToken = BRAND_TOKEN,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productToken = Token.generate<PRODUCT>(),
            referenceMsrpCents = REFERENCE_MSRP_CENTS,
            currency = CURRENCY,
            pageOptionToken = null,
            canonicalCrawlToken = null,
            capturedAt = CAPTURED_AT,
            status = PENDING,
            rankingScore = null,
            isEgregious = isEgregious,
            sourceUrl = null,
            sellerRelationship = null,
            source = source,
            issueType = issueType,
            sourceProductOptionName = null,
        ),
    )
}
