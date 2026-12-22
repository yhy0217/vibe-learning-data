package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleConditionType.DEFAULT
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleConditionType.TAG
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleField.MIN_ORDER_QUANTITY
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TAG_VALUE = "wholesale"
private const val FIELD_VALUE = "6"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class PosBrandImportRuleQueriesTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var importRuleFactory: DbPosBrandImportRule.Factory

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester().getBrandLinkId()
    }

    @Test
    fun `returns no rules for a brand link without rules`() {
        assertThat(findActiveRuleTokens()).isEmpty()
    }

    @Test
    fun `returns rules ordered by position`() {
        val tagRuleToken = createRule(position = 1, conditionType = TAG)
        val defaultRuleToken = createRule(position = 0, conditionType = DEFAULT)

        assertThat(findActiveRuleTokens()).containsExactly(defaultRuleToken, tagRuleToken)
    }

    @Test
    fun `does not return deleted rules`() {
        val activeRuleToken = createRule(position = 0, conditionType = DEFAULT)
        val deletedRuleToken = createRule(position = 1, conditionType = TAG)
        transactor.callPrimary { session ->
            val dbRule = PosBrandImportRuleQueries.findByToken(session, deletedRuleToken)
            dbRule.deleted = true
            session.update(dbRule)
        }

        assertThat(findActiveRuleTokens()).containsExactly(activeRuleToken)
    }

    private fun createRule(
        position: Int,
        conditionType: ImportRuleConditionType,
    ): Token<RETAILER_POS_BRAND_IMPORT_RULE> {
        return transactor.callPrimary { session ->
            importRuleFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                position = position,
                conditionType = conditionType,
                conditionValue = if (conditionType == TAG) TAG_VALUE else null,
                faireFieldName = MIN_ORDER_QUANTITY,
                faireFieldValue = FIELD_VALUE,
            ).token
        }
    }

    private fun findActiveRuleTokens(): List<Token<RETAILER_POS_BRAND_IMPORT_RULE>> {
        return transactor.callPrimaryReadOnly { session ->
            PosBrandImportRuleQueries.findActiveByBrandLinkId(session, brandLinkId).map { it.token }
        }
    }
}
