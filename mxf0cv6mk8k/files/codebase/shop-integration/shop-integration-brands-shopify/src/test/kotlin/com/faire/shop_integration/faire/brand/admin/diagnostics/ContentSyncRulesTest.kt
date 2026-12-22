package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheckStatus
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentChangeTouchedFieldRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentFieldOnRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentGtinsValidRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentMasterOnRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentOneFaireProductRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentProductActiveRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentReleaseGateRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentUpdateAcceptedRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentWeightSkipsMissingRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ProductMatchSnapshot
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class ContentSyncRulesTest {
    @Test
    fun `release gate reuses the release gate guidance`() {
        val check = ContentReleaseGateRule.check(DiagnosticFixtures.syncContext(brandLinks = DiagnosticFixtures.brandLinks(isReleased = false)))

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.guidanceKey).isEqualTo("release_gate")
        assertThat(check.contentField).isNull()
    }

    @Test
    fun `master toggle off sends no content`() {
        val check = ContentMasterOnRule.check(
            DiagnosticFixtures.syncContext(settings = DiagnosticFixtures.syncSettings(contentSyncMasterEnabled = false)),
        )

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.impact).isEqualTo(SyncFailureImpact.CONTENT_NOT_SENT)
    }

    @Test
    fun `a product matched to several Faire products uses the several Faire guidance`() {
        val first = DiagnosticFixtures.faireOption()
        val second = DiagnosticFixtures.faireOption()
        val matches = ProductMatchSnapshot(
            matches = listOf(DiagnosticFixtures.match(1, first), DiagnosticFixtures.match(2, second)),
            faireOptionsByToken = mapOf(first.token to first, second.token to second),
            replicaFaireProductsByToken = mapOf(),
            importFlagsByOptionId = mapOf(),
        )
        val context = DiagnosticFixtures.syncContext(
            product = DiagnosticFixtures.product(listOf(DiagnosticFixtures.variant(id = 1), DiagnosticFixtures.variant(id = 2))),
            matches = matches,
        )

        val check = ContentOneFaireProductRule.check(context)

        assertThat(check.guidanceKey).isEqualTo("content_one_faire_product:several_faire")
    }

    @Test
    fun `a Faire product matched from another Shopify product uses the several Shopify guidance`() {
        val context = DiagnosticFixtures.syncContext(
            settings = DiagnosticFixtures.syncSettings(posProductIdsMatchedToFaireProduct = setOf(1L, 2L)),
        )

        val check = ContentOneFaireProductRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.guidanceKey).isEqualTo("content_one_faire_product:several_pos")
        assertThat(ContentOneFaireProductRule.check(DiagnosticFixtures.syncContext()).status)
            .isEqualTo(DiagnosticCheckStatus.PASS)
    }

    @Test
    fun `a product without a stored status counts as active`() {
        val product = DiagnosticFixtures.product()

        val noStatus = ContentProductActiveRule.check(DiagnosticFixtures.syncContext(product = product.copy(shopifyStatus = null)))
        val draft = ContentProductActiveRule.check(DiagnosticFixtures.syncContext(product = product.copy(shopifyStatus = "draft")))

        assertThat(noStatus.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(noStatus.note).contains("counts as active")
        assertThat(draft.status).isEqualTo(DiagnosticCheckStatus.FAIL)
    }

    @Test
    fun `field toggles give one check per field with a stable id and shared guidance`() {
        val settings = DiagnosticFixtures.syncSettings(
            contentFieldToggles = DiagnosticFixtures.ALL_CONTENT_FIELDS_ON.copy(pushUpc = false),
        )

        val checks = ContentFieldOnRule.evaluate(DiagnosticFixtures.syncContext(settings = settings))

        assertThat(checks.map { it.contentField }).containsExactlyElementsOf(ContentSyncField.entries.map { it.name })
        assertThat(checks.map { it.id }.distinct()).hasSize(ContentSyncField.entries.size)
        assertThat(checks.map { it.guidanceKey }.distinct()).containsExactly("content_field_on")
        assertThat(checks.single { it.status == DiagnosticCheckStatus.FAIL }.contentField).isEqualTo("UPC")
    }

    @Test
    fun `with the master toggle off every field counts as off, and the note says when per-field controls are off`() {
        val settings = DiagnosticFixtures.syncSettings(contentSyncMasterEnabled = false, contentFieldControlsSettingOn = false)

        val checks = ContentFieldOnRule.evaluate(DiagnosticFixtures.syncContext(settings = settings))

        assertThat(checks.map { it.status }).containsOnly(DiagnosticCheckStatus.FAIL)
        assertThat(checks.first().note).contains("no field is sent", "flips all eight fields")
    }

    @ParameterizedTest
    @CsvSource(
        "036000291452, PASS, ''",
        "73513537, PASS, ''",
        "4006381333931, PASS, ''",
        "10012345678902, PASS, ''",
        "12345, FAIL, 'must be 8, 12, 13 or 14 digits long'",
        "03600029145A, FAIL, must be entirely numeric",
        "036000291453, FAIL, has an invalid check digit",
    )
    fun `GTINs are checked with the real classifier`(upc: String, status: DiagnosticCheckStatus, reason: String) {
        val context = DiagnosticFixtures.syncContext(
            syncFields = DiagnosticFixtures.syncFields(DiagnosticFixtures.variantSyncFields(1, upc = upc)),
        )

        val check = ContentGtinsValidRule.check(context)

        assertThat(check.status).isEqualTo(status)
        assertThat(check.contentField).isEqualTo("UPC")
        if (status == DiagnosticCheckStatus.FAIL) {
            assertThat(check.evidence.single()).isEqualTo("Red1: \"$upc\" $reason")
        }
    }

    @Test
    fun `a blank barcode is not an invalid GTIN`() {
        val context = DiagnosticFixtures.syncContext(
            syncFields = DiagnosticFixtures.syncFields(DiagnosticFixtures.variantSyncFields(1, upc = " ")),
        )

        assertThat(ContentGtinsValidRule.check(context).status).isEqualTo(DiagnosticCheckStatus.PASS)
    }

    @Test
    fun `weight never fails and the unstorable checks are always can't verify`() {
        val context = DiagnosticFixtures.syncContext()

        assertThat(ContentWeightSkipsMissingRule.check(context).status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(ContentWeightSkipsMissingRule.check(context).contentField).isEqualTo("WEIGHT")
        assertThat(ContentChangeTouchedFieldRule.check(context).status).isEqualTo(DiagnosticCheckStatus.CANNOT_VERIFY)
        assertThat(ContentUpdateAcceptedRule.check(context).status).isEqualTo(DiagnosticCheckStatus.CANNOT_VERIFY)
    }
}
