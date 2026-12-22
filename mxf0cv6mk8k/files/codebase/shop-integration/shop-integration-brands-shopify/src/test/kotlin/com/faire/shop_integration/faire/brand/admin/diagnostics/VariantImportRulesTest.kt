package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheckStatus
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.CrossMatchRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ImporterHasNewVariantsRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.OnboardingStageRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.VariantEligibilityEvaluator
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ProductMatchSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.VariantImportVerdicts
import com.faire.shop_integration.shopify_sales_channel.BrandPosProductOptionValidator.ValidationError
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class VariantImportRulesTest {
    @Test
    fun `onboarding stage fails as a silent skip until preferences are saved`() {
        val context = DiagnosticFixtures.context(
            brandLinks = DiagnosticFixtures.brandLinks(
                DiagnosticFixtures.brandLink(onboardingStage = IntegrationOnboardingStage.NOT_STARTED),
            ),
        )

        val check = OnboardingStageRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.impact).isEqualTo(SyncFailureImpact.SILENT_SKIP)
    }

    @Test
    fun `onboarding stage can't be verified without an active brand link`() {
        val context = DiagnosticFixtures.context(brandLinks = DiagnosticFixtures.brandLinks(links = arrayOf()))

        val check = OnboardingStageRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.CANNOT_VERIFY)
        assertThat(check.guidanceKey).isEqualTo("needs_active_brand_link")
    }

    @Test
    fun `cross match is a brand warning only when the real validator warns the brand`() {
        val matches = matchesTo(Token.generate(), Token.generate())

        val warned = CrossMatchRule.check(
            DiagnosticFixtures.context(matches = matches, verdicts = VariantImportVerdicts(true, mapOf())),
        )
        val silent = CrossMatchRule.check(DiagnosticFixtures.context(matches = matches))

        assertThat(warned.impact).isEqualTo(SyncFailureImpact.BRAND_WARNING)
        assertThat(silent.impact).isEqualTo(SyncFailureImpact.SILENT_SKIP)
        assertThat(silent.note).contains("different failure first")
    }

    @Test
    fun `a variant without a price fails eligibility on the price rule`() {
        val context = DiagnosticFixtures.context(
            product = DiagnosticFixtures.product(
                listOf(DiagnosticFixtures.variant(id = 1, validationErrors = setOf(ValidationError.MISSING_PRICE))),
            ),
        )

        val row = VariantEligibilityEvaluator.evaluate(context).single()

        assertThat(row.check.guidanceKey).isEqualTo("option_has_price")
        assertThat(row.eligible).isFalse()
    }

    @Test
    fun `a variant made available more than 30 days ago is skipped`() {
        val context = DiagnosticFixtures.context(
            product = DiagnosticFixtures.product(
                listOf(DiagnosticFixtures.variant(id = 1, lastMadeAvailableAt = DiagnosticFixtures.NOW.minusDays(31))),
            ),
        )

        val row = VariantEligibilityEvaluator.evaluate(context).single()

        assertThat(row.check.guidanceKey).isEqualTo("option_made_available_recently")
    }

    @Test
    fun `a variant lookup only evaluates the focused variant`() {
        val context = DiagnosticFixtures.context(
            subject = DiagnosticFixtures.context().subject.copy(focusedOptionId = 2L.toId()),
            product = DiagnosticFixtures.product(listOf(DiagnosticFixtures.variant(id = 1), DiagnosticFixtures.variant(id = 2))),
        )

        val rows = VariantEligibilityEvaluator.evaluate(context)

        assertThat(rows.map { it.check.id }).containsExactly("option_2")
    }

    @Test
    fun `eligibility becomes unverifiable when the live checker disagrees`() {
        val context = DiagnosticFixtures.context(
            product = DiagnosticFixtures.product(
                listOf(DiagnosticFixtures.variant(id = 1, validationErrors = setOf(ValidationError.MISSING_PRICE))),
            ),
            verdicts = VariantImportVerdicts(brandIsWarned = false, liveEligibilityByOptionId = mapOf(1L.toId<DbPosProductOption>() to true)),
        )

        val row = VariantEligibilityEvaluator.evaluate(context).single()

        assertThat(row.check.status).isEqualTo(DiagnosticCheckStatus.CANNOT_VERIFY)
        assertThat(row.eligible).isNull()
    }

    @Test
    fun `importer has no new variants when every variant is already linked`() {
        val faireProductToken = Token.generate<PRODUCT>()
        val context = DiagnosticFixtures.context(matches = matchesTo(faireProductToken))

        val check = ImporterHasNewVariantsRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.evidence).containsExactly("0 eligible unlinked variants")
    }

    private fun matchesTo(vararg faireProductTokens: Token<PRODUCT>): ProductMatchSnapshot {
        val faireOptions = faireProductTokens.map { DiagnosticFixtures.faireOption(productToken = it) }
        return ProductMatchSnapshot(
            matches = faireOptions.mapIndexed { index, faireOption ->
                DiagnosticFixtures.match(posOptionId = index + 1L, faireOption = faireOption)
            },
            faireOptionsByToken = faireOptions.associateBy { it.token },
            replicaFaireProductsByToken = mapOf(),
            importFlagsByOptionId = mapOf(),
        )
    }
}
