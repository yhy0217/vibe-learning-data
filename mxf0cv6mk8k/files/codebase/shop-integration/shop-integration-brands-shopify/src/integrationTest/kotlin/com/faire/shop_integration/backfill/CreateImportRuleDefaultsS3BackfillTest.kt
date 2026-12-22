package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleConditionType
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleField
import com.faire.shop_integration.faire.brand.catalog.import_rules.PosBrandImportRuleQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CSV_FILE_NAME = "create_import_rule_defaults.csv"
private const val CSV_HEADER = "brand_token"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class CreateImportRuleDefaultsS3BackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Test
    fun `creates a default for every field on the brand's active link`() {
        val brandToken = Token.generate<BRAND>()
        val brandLinkId = linkBrand(brandToken)

        runBackfill(buildCsv(brandToken.id))

        assertThat(liveRules(brandLinkId)).containsExactlyInAnyOrder(
            LiveRule(ImportRuleField.MIN_ORDER_QUANTITY, ImportRuleConditionType.DEFAULT, 0, "1"),
            LiveRule(ImportRuleField.CASE_PACK_SIZE, ImportRuleConditionType.DEFAULT, 0, "1"),
        )
    }

    @Test
    fun `dry run creates nothing`() {
        val brandToken = Token.generate<BRAND>()
        val brandLinkId = linkBrand(brandToken)

        runBackfill(buildCsv(brandToken.id), dryRun = true)

        assertThat(liveRules(brandLinkId)).isEmpty()
    }

    @Test
    fun `skips a brand with no active link and an invalid token and still processes the other rows`() {
        val brandToken = Token.generate<BRAND>()
        val brandLinkId = linkBrand(brandToken)

        runBackfill(buildCsv(Token.generate<BRAND>().id, "not-a-token", brandToken.id))

        assertThat(liveRules(brandLinkId)).hasSize(ImportRuleField.entries.size)
    }

    @Test
    fun `running again changes nothing`() {
        val brandToken = Token.generate<BRAND>()
        val brandLinkId = linkBrand(brandToken)
        runBackfill(buildCsv(brandToken.id))
        val rulesAfterFirstRun = liveRuleTokens(brandLinkId)

        runBackfill(buildCsv(brandToken.id))

        assertThat(liveRuleTokens(brandLinkId)).containsExactlyInAnyOrderElementsOf(rulesAfterFirstRun)
    }

    private fun linkBrand(brandToken: Token<BRAND>): Id<DbBrandLink> {
        return shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .shopifyStoreId("shop-${brandToken.id}")
            .buildBrandTester()
            .getBrandLinkId()
    }

    private fun liveRules(brandLinkId: Id<DbBrandLink>): List<LiveRule> {
        return transactor.callPrimaryReadOnly { session ->
            PosBrandImportRuleQueries.findActiveByBrandLinkId(session, brandLinkId).map {
                LiveRule(it.faireFieldName, it.conditionType, it.position, it.faireFieldValue)
            }
        }
    }

    private fun liveRuleTokens(brandLinkId: Id<DbBrandLink>): List<String> {
        return transactor.callPrimaryReadOnly { session ->
            PosBrandImportRuleQueries.findActiveByBrandLinkId(session, brandLinkId).map { it.token.id }
        }
    }

    private fun runBackfill(csv: String, dryRun: Boolean = false) {
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = CSV_FILE_NAME,
                content = csv,
            )
            backfila.runBackfill<CreateImportRuleDefaultsS3Backfill, CreateImportRuleDefaultsS3Backfill.Parameters>(
                params = CreateImportRuleDefaultsS3Backfill.Parameters(csvFileName = CSV_FILE_NAME),
                dryRun = dryRun,
            )
        }
    }

    private fun buildCsv(vararg rows: String): String {
        return (listOf(CSV_HEADER) + rows).joinToString("\n")
    }

    private data class LiveRule(
        val field: ImportRuleField,
        val conditionType: ImportRuleConditionType,
        val position: Int,
        val fieldValue: String,
    )
}
