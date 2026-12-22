package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PREFERENCES)

internal data class ImportRuleUpsert(
    val brandToken: Token<BRAND>,
    val field: String,
    val conditionType: String,
    val conditionValue: String?,
    val fieldValue: String,
    val position: Int,
    val ruleToken: Token<RETAILER_POS_BRAND_IMPORT_RULE>?,
)

internal enum class ImportRuleUpsertOutcome {
    CREATED,
    UPDATED,
    UNCHANGED,
    SKIPPED,
}

@Singleton
internal class ImportRuleUpserter @Inject constructor(
    private val importRuleFactory: DbPosBrandImportRule.Factory,
) {
    fun upsert(session: WriteSession, upsert: ImportRuleUpsert, dryRun: Boolean): ImportRuleUpsertOutcome {
        val (field, rule) = try {
            val field = ImportRulesSaveValidator.parseField(upsert.field)
            field to ImportRulesSaveValidator.validateRuleValues(
                field = field,
                position = upsert.position,
                conditionType = ImportRulesSaveValidator.parseConditionType(upsert.conditionType),
                conditionValue = upsert.conditionValue,
                fieldValue = upsert.fieldValue,
            )
        } catch (e: ImportRulesValidationException) {
            return skip(upsert, e.message)
        }

        val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, upsert.brandToken)
            ?: return skip(upsert, "the brand has no active brand link")
        val liveFieldRules = PosBrandImportRuleQueries.findActiveByBrandLinkId(session, dbBrandLink.id)
            .filter { it.faireFieldName == field }

        val storedRule = if (upsert.ruleToken != null) {
            liveFieldRules.firstOrNull { it.token == upsert.ruleToken && it.conditionType == rule.conditionType }
                ?: return skip(upsert, "the rule token is not a live ${rule.conditionType} rule of $field on the brand link")
        } else {
            if (liveFieldRules.size >= ImportRulesSaveValidator.MAX_RULES_PER_FIELD) {
                return skip(upsert, "$field already has ${ImportRulesSaveValidator.MAX_RULES_PER_FIELD} live rules")
            }
            findDeletedTagRules(session, dbBrandLink.id, field, rule.conditionValue).firstOrNull()
        }

        val otherLiveRules = liveFieldRules.filter { it.token != storedRule?.token }
        if (otherLiveRules.any { it.conditionKey() == rule.conditionKey }) {
            return skip(upsert, "another live rule of $field has the same condition")
        }
        if (otherLiveRules.any { it.position == upsert.position }) {
            return skip(upsert, "another live rule of $field is at position ${upsert.position}")
        }

        if (storedRule == null) {
            if (!dryRun) {
                importRuleFactory.create(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    position = upsert.position,
                    conditionType = rule.conditionType,
                    conditionValue = rule.conditionValue,
                    faireFieldName = field,
                    faireFieldValue = rule.fieldValue,
                )
            }
            return ImportRuleUpsertOutcome.CREATED
        }

        val unchanged = !storedRule.deleted &&
            storedRule.position == upsert.position &&
            storedRule.conditionValue == rule.conditionValue &&
            storedRule.faireFieldValue == rule.fieldValue
        if (unchanged) {
            return ImportRuleUpsertOutcome.UNCHANGED
        }
        if (!dryRun) {
            if (storedRule.conditionKey() != rule.conditionKey) {
                releaseDeletedTagRules(session, dbBrandLink.id, field, rule.conditionValue)
            }
            storedRule.position = upsert.position
            storedRule.conditionValue = rule.conditionValue
            storedRule.faireFieldValue = rule.fieldValue
            storedRule.deleted = false
        }
        return ImportRuleUpsertOutcome.UPDATED
    }

    private fun findDeletedTagRules(
        session: WriteSession,
        brandLinkId: Id<DbBrandLink>,
        field: ImportRuleField,
        conditionValue: String?,
    ): List<DbPosBrandImportRule> {
        return PosBrandImportRuleQueries.findDeletedTagRulesByConditionValues(
            session = session,
            brandLinkId = brandLinkId,
            field = field,
            conditionValues = listOfNotNull(conditionValue),
        )
    }

    private fun releaseDeletedTagRules(
        session: WriteSession,
        brandLinkId: Id<DbBrandLink>,
        field: ImportRuleField,
        conditionValue: String?,
    ) {
        for (deletedTagRule in findDeletedTagRules(session, brandLinkId, field, conditionValue)) {
            deletedTagRule.conditionValue = null
        }
        session.flush()
    }

    private fun skip(upsert: ImportRuleUpsert, reason: String): ImportRuleUpsertOutcome {
        logger.warn(
            "ImportRuleUpserter: skipping import rule",
            mapOf(
                "reason" to reason,
                "brandToken" to upsert.brandToken.id,
                "field" to upsert.field,
                "conditionType" to upsert.conditionType,
                "position" to upsert.position.toString(),
                "ruleToken" to upsert.ruleToken?.id.orEmpty(),
            ),
        )
        return ImportRuleUpsertOutcome.SKIPPED
    }
}
