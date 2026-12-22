package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.link.brand.DbBrandLink

private const val MAX_RULES_PER_BRAND_LINK = 1000

internal object PosBrandImportRuleQueries : EntityWithTokenQueries<DbPosBrandImportRule, RETAILER_POS_BRAND_IMPORT_RULE>(
    DbPosBrandImportRule::class.java,
) {
    fun findActiveByBrandLinkId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): List<DbPosBrandImportRule> {
        return session.createYawnCriteria(DbPosBrandImportRuleTable) { rules ->
            addEq(rules.brandLink.foreignKey, brandLinkId)
            addEq(rules.deleted, false)
            orderAsc(rules.faireFieldName)
            orderAsc(rules.position)
        }.maxResults(MAX_RULES_PER_BRAND_LINK).list()
    }

    fun findDeletedTagRulesByConditionValues(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        field: ImportRuleField,
        conditionValues: Collection<String>,
    ): List<DbPosBrandImportRule> {
        if (conditionValues.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbPosBrandImportRuleTable) { rules ->
            addEq(rules.brandLink.foreignKey, brandLinkId)
            addEq(rules.deleted, true)
            addEq(rules.faireFieldName, field)
            addEq(rules.conditionType, ImportRuleConditionType.TAG)
            addIn(rules.conditionValue, conditionValues)
        }.list()
    }
}
