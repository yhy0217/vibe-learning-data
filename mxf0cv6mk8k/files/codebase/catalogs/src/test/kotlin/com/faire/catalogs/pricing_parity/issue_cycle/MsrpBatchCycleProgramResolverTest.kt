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
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpBatchCycleProgramResolver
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
internal class MsrpBatchCycleProgramResolverTest {
    @Test
    fun `an egregious overpriced issue from a non-Amazon source fits MSRP enforcement`() {
        assertThat(programs(issue(source = BRAND_WEBSITE, isEgregious = true))).containsExactly(MSRP_ENFORCEMENT)
        assertThat(programs(issue(source = SHOPIFY_INTEGRATION, isEgregious = true))).containsExactly(MSRP_ENFORCEMENT)
    }

    @Test
    fun `an egregious overpriced Amazon issue fits Amazon enforcement`() {
        assertThat(programs(issue(source = AMAZON, isEgregious = true))).containsExactly(AMAZON_ENFORCEMENT)
    }

    @Test
    fun `a non-egregious overpriced issue fits overprice remediation from any source`() {
        assertThat(programs(issue(source = BRAND_WEBSITE, isEgregious = false))).containsExactly(OVERPRICE_REMEDIATION)
        assertThat(programs(issue(source = AMAZON, isEgregious = false))).containsExactly(OVERPRICE_REMEDIATION)
    }

    @Test
    fun `a non-egregious underpriced issue fits underprice remediation`() {
        assertThat(programs(issue(issueType = UNDERPRICED, isEgregious = false)))
            .containsExactly(UNDERPRICE_REMEDIATION)
    }

    @Test
    fun `a null egregious flag counts as not egregious`() {
        assertThat(programs(issue(isEgregious = null))).containsExactly(OVERPRICE_REMEDIATION)
        assertThat(programs(issue(issueType = UNDERPRICED, isEgregious = null))).containsExactly(UNDERPRICE_REMEDIATION)
    }

    @Test
    fun `issues that fit no program yield no programs`() {
        assertThat(programs(issue(issueType = UNDERPRICED, isEgregious = true))).isEmpty()
        assertThat(programs(issue(issueType = UNDERPRICED, source = AMAZON, isEgregious = true))).isEmpty()
        assertThat(programs()).isEmpty()
    }

    @Test
    fun `a mixed batch lists each program present once in priority order`() {
        val msrpEnforcement = issue(source = BRAND_WEBSITE, isEgregious = true)
        val amazonEnforcement = issue(source = AMAZON, isEgregious = true)
        val overpriceRemediation = issue(isEgregious = false)
        val underpriceRemediation = issue(issueType = UNDERPRICED, isEgregious = false)
        val noProgram = issue(issueType = UNDERPRICED, isEgregious = true)

        assertThat(
            programs(
                underpriceRemediation,
                overpriceRemediation,
                noProgram,
                amazonEnforcement,
                msrpEnforcement,
                msrpEnforcement,
            ),
        ).containsExactly(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT, OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION)
        assertThat(programs(underpriceRemediation, noProgram, overpriceRemediation))
            .containsExactly(OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION)
    }

    private fun programs(vararg issues: MsrpMispricingIssue): List<PricingProgram> =
        MsrpBatchCycleProgramResolver.programsByPriority(issues.toList())

    private fun issue(
        issueType: ProductUniverseProductOptionPriceIssueType = OVERPRICED,
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
        isEgregious: Boolean?,
    ): MsrpMispricingIssue = MsrpMispricingIssue(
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
    )
}
