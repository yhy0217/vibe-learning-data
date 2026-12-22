package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.catalog.import_rules.DbPosBrandImportRule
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

private const val CSV_FILE_NAME = "upsert_import_rules.csv"
private const val CSV_HEADER = "brand_token,field,condition_type,condition_value,field_value,position,rule_token"
private const val TAG = "wholesale"
private const val OTHER_TAG = "retail"
private const val MAX_RULES_PER_FIELD = 10

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class UpsertImportRulesS3BackfillTest {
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
    private lateinit var importRuleFactory: DbPosBrandImportRule.Factory

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Test
    fun `creates rules and then updates a rule by its token`() {
        val brand = linkBrand()

        runBackfill(
            row(brand, conditionType = ImportRuleConditionType.DEFAULT, conditionValue = null, fieldValue = "3", position = 0),
            row(brand, conditionValue = TAG, fieldValue = "6", position = 1),
        )
        val createdRules = liveRules(brand)
        val defaultRuleToken = createdRules.single { it.conditionType == ImportRuleConditionType.DEFAULT }.token
        val tagRuleToken = createdRules.single { it.conditionType == ImportRuleConditionType.TAG }.token
        runBackfill(row(brand, conditionValue = " Wholesale ", fieldValue = " 012 ", position = 2, ruleToken = tagRuleToken))

        val defaultRule = LiveRule(
            defaultRuleToken,
            ImportRuleField.MIN_ORDER_QUANTITY,
            ImportRuleConditionType.DEFAULT,
            null,
            0,
            "3",
        )
        assertThat(createdRules).containsExactlyInAnyOrder(
            defaultRule,
            LiveRule(tagRuleToken, ImportRuleField.MIN_ORDER_QUANTITY, ImportRuleConditionType.TAG, TAG, 1, "6"),
        )
        assertThat(liveRules(brand)).containsExactlyInAnyOrder(
            defaultRule,
            LiveRule(tagRuleToken, ImportRuleField.MIN_ORDER_QUANTITY, ImportRuleConditionType.TAG, "Wholesale", 2, "12"),
        )
    }

    @Test
    fun `skips a token from another brand link, another field or another condition type`() {
        val brand = linkBrand()
        val otherBrand = linkBrand()
        val otherBrandRuleToken = createRule(otherBrand, conditionValue = TAG, position = 1)
        val moqRuleToken = createRule(brand, conditionValue = TAG, position = 1)
        val rulesBefore = liveRules(brand) + liveRules(otherBrand)

        runBackfill(
            row(brand, conditionValue = OTHER_TAG, position = 2, ruleToken = otherBrandRuleToken),
            row(brand, field = ImportRuleField.CASE_PACK_SIZE, conditionValue = OTHER_TAG, ruleToken = moqRuleToken),
            row(
                brand,
                conditionType = ImportRuleConditionType.DEFAULT,
                conditionValue = null,
                position = 0,
                ruleToken = moqRuleToken,
            ),
        )

        assertThat(liveRules(brand) + liveRules(otherBrand)).containsExactlyInAnyOrderElementsOf(rulesBefore)
    }

    @Test
    fun `skips a token of a soft deleted rule`() {
        val brand = linkBrand()
        val deletedRuleToken = createRule(brand, conditionValue = TAG, position = 1, deleted = true)

        runBackfill(row(brand, conditionValue = TAG, position = 1, ruleToken = deletedRuleToken))

        assertThat(liveRules(brand)).isEmpty()
    }

    @Test
    fun `skips a tag without a token that a live rule already has`() {
        val brand = linkBrand()
        createRule(brand, conditionValue = TAG, position = 1)
        val rulesBefore = liveRules(brand)

        runBackfill(row(brand, conditionValue = " WHOLESALE ", fieldValue = "12", position = 2))

        assertThat(liveRules(brand)).containsExactlyElementsOf(rulesBefore)
    }

    @Test
    fun `revives a soft deleted rule with the same tag instead of inserting one`() {
        val brand = linkBrand()
        val deletedRuleToken = createRule(brand, conditionValue = TAG, position = 3, deleted = true)

        runBackfill(row(brand, conditionValue = "Wholesale", fieldValue = "12", position = 1))

        assertThat(liveRules(brand)).containsExactly(
            LiveRule(deletedRuleToken, ImportRuleField.MIN_ORDER_QUANTITY, ImportRuleConditionType.TAG, "Wholesale", 1, "12"),
        )
    }

    @Test
    fun `updates a rule by token to the tag of a soft deleted rule`() {
        val brand = linkBrand()
        createRule(brand, conditionValue = OTHER_TAG, position = 2, deleted = true)
        val ruleToken = createRule(brand, conditionValue = TAG, position = 1)

        runBackfill(row(brand, conditionValue = OTHER_TAG, fieldValue = "12", position = 1, ruleToken = ruleToken))

        assertThat(liveRules(brand)).containsExactly(
            LiveRule(ruleToken, ImportRuleField.MIN_ORDER_QUANTITY, ImportRuleConditionType.TAG, OTHER_TAG, 1, "12"),
        )
    }

    @Test
    fun `skips a new rule that would take the field past the rule limit`() {
        val brand = linkBrand()
        createRule(brand, conditionType = ImportRuleConditionType.DEFAULT, conditionValue = null, position = 0)
        for (position in 1 until MAX_RULES_PER_FIELD) {
            createRule(brand, conditionValue = "tag $position", position = position)
        }

        runBackfill(row(brand, conditionValue = TAG, position = MAX_RULES_PER_FIELD))

        assertThat(liveRules(brand)).hasSize(MAX_RULES_PER_FIELD)
        assertThat(liveRules(brand).map { it.conditionValue }).doesNotContain(TAG)
    }

    @Test
    fun `skips a rule at a position another live rule of the field holds`() {
        val brand = linkBrand()
        val rulesBefore = listOf(createRule(brand, conditionValue = TAG, position = 1))

        runBackfill(row(brand, conditionValue = OTHER_TAG, position = 1))

        assertThat(liveRules(brand).map { it.token }).containsExactlyElementsOf(rulesBefore)
    }

    @Test
    fun `skips a rule with an invalid field value and still processes the other rows`() {
        val brand = linkBrand()

        runBackfill(
            row(brand, conditionValue = TAG, fieldValue = "six", position = 1),
            row(brand, field = ImportRuleField.CASE_PACK_SIZE, conditionValue = TAG, fieldValue = "0", position = 1),
            row(brand, conditionValue = OTHER_TAG, fieldValue = "6", position = 2),
        )

        assertThat(liveRules(brand).map { it.conditionValue }).containsExactly(OTHER_TAG)
    }

    @Test
    fun `dry run writes nothing`() {
        val brand = linkBrand()
        val ruleToken = createRule(brand, conditionValue = TAG, position = 1)
        val rulesBefore = liveRules(brand)

        runBackfill(
            row(brand, conditionValue = OTHER_TAG, position = 2),
            row(brand, conditionValue = TAG, fieldValue = "12", position = 1, ruleToken = ruleToken),
            dryRun = true,
        )

        assertThat(liveRules(brand)).containsExactlyElementsOf(rulesBefore)
    }

    private fun linkBrand(): LinkedBrand {
        val brandToken = Token.generate<BRAND>()
        val brandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .shopifyStoreId("shop-${brandToken.id}")
            .buildBrandTester()
            .getBrandLinkId()
        return LinkedBrand(brandToken, brandLinkId)
    }

    private fun createRule(
        brand: LinkedBrand,
        conditionType: ImportRuleConditionType = ImportRuleConditionType.TAG,
        conditionValue: String?,
        position: Int,
        deleted: Boolean = false,
    ): Token<RETAILER_POS_BRAND_IMPORT_RULE> {
        return transactor.callPrimary { session ->
            val dbRule = importRuleFactory.create(
                session = session,
                dbBrandLink = session.load(brand.brandLinkId),
                position = position,
                conditionType = conditionType,
                conditionValue = conditionValue,
                faireFieldName = ImportRuleField.MIN_ORDER_QUANTITY,
                faireFieldValue = "6",
            )
            dbRule.deleted = deleted
            dbRule.token
        }
    }

    private fun liveRules(brand: LinkedBrand): List<LiveRule> {
        return transactor.callPrimaryReadOnly { session ->
            PosBrandImportRuleQueries.findActiveByBrandLinkId(session, brand.brandLinkId).map {
                LiveRule(it.token, it.faireFieldName, it.conditionType, it.conditionValue, it.position, it.faireFieldValue)
            }
        }
    }

    private fun row(
        brand: LinkedBrand,
        field: ImportRuleField = ImportRuleField.MIN_ORDER_QUANTITY,
        conditionType: ImportRuleConditionType = ImportRuleConditionType.TAG,
        conditionValue: String?,
        fieldValue: String = "6",
        position: Int = 1,
        ruleToken: Token<RETAILER_POS_BRAND_IMPORT_RULE>? = null,
    ): String {
        return listOf(
            brand.brandToken.id,
            field.name,
            conditionType.name,
            conditionValue.orEmpty(),
            fieldValue,
            position.toString(),
            ruleToken?.id.orEmpty(),
        ).joinToString(",")
    }

    private fun runBackfill(vararg rows: String, dryRun: Boolean = false) {
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = CSV_FILE_NAME,
                content = (listOf(CSV_HEADER) + rows).joinToString("\n"),
            )
            backfila.runBackfill<UpsertImportRulesS3Backfill, UpsertImportRulesS3Backfill.Parameters>(
                params = UpsertImportRulesS3Backfill.Parameters(csvFileName = CSV_FILE_NAME),
                dryRun = dryRun,
            )
        }
    }

    private data class LinkedBrand(
        val brandToken: Token<BRAND>,
        val brandLinkId: Id<DbBrandLink>,
    )

    private data class LiveRule(
        val token: Token<RETAILER_POS_BRAND_IMPORT_RULE>,
        val field: ImportRuleField,
        val conditionType: ImportRuleConditionType,
        val conditionValue: String?,
        val position: Int,
        val fieldValue: String,
    )
}
