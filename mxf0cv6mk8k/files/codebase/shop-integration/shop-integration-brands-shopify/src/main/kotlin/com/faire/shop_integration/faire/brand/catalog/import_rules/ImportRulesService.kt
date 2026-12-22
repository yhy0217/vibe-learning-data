package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.FieldImportRules
import com.faire.shop_integration.ImportRules
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosTag
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.shop_integration.ImportRule as ImportRuleProto
import com.faire.shop_integration.ImportRuleConditionType as ImportRuleConditionTypeProto

private const val DEFAULT_MIN_ORDER_QUANTITY = "1"

@Singleton
internal class ImportRulesService @Inject constructor(
    private val transactor: Transactor,
    private val importRuleFactory: DbPosBrandImportRule.Factory,
) {
    fun get(brandLinkId: Id<DbBrandLink>): ImportRules {
        return transactor.callPrimaryReadOnly { session ->
            loadCollection(session, brandLinkId)
        }
    }

    fun resolveActive(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        dbPosProduct: DbPosProduct,
    ): ResolvedImportRules {
        val rulesByField = PosBrandImportRuleQueries.findActiveByBrandLinkId(session, dbBrandLink.id)
            .groupBy(
                keySelector = { it.faireFieldName },
                valueTransform = { ActiveImportRule(conditionKey = it.conditionKey(), fieldValue = it.faireFieldValue) },
            )
        if (rulesByField.isEmpty()) {
            return ResolvedImportRules.NONE
        }
        return ImportRuleEvaluator.resolve(
            rulesByField = rulesByField,
            productTags = dbPosProduct.tags_v2
                .filter { it.tag_type == DbPosTag.TagType.PRODUCT_TAG }
                .map { it.tag },
        )
    }

    fun findFieldsMissingDefault(session: ReadSession, brandLinkId: Id<DbBrandLink>): List<ImportRuleField> {
        val fieldsWithDefault = PosBrandImportRuleQueries.findActiveByBrandLinkId(session, brandLinkId)
            .filter { it.conditionType == ImportRuleConditionType.DEFAULT }
            .mapTo(mutableSetOf()) { it.faireFieldName }
        return ImportRuleField.entries.filter { it !in fieldsWithDefault }
    }

    fun createMissingDefaults(session: WriteSession, dbBrandLink: DbBrandLink): List<ImportRuleField> {
        val missingFields = findFieldsMissingDefault(session, dbBrandLink.id)
        for (field in missingFields) {
            importRuleFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                position = 0,
                conditionType = ImportRuleConditionType.DEFAULT,
                conditionValue = null,
                faireFieldName = field,
                faireFieldValue = defaultFieldValue(field, dbBrandLink.defaultCaseSize),
            )
        }
        return missingFields
    }

    fun save(brandLinkId: Id<DbBrandLink>, collection: ImportRules): ImportRules {
        return transactor.callPrimary { session ->
            val liveRules = PosBrandImportRuleQueries.findActiveByBrandLinkId(session, brandLinkId)
            val validatedCollection = ImportRulesSaveValidator.validate(
                collection = collection,
                liveRules = liveRules.map { rule ->
                    StoredImportRule(
                        token = rule.token,
                        field = rule.faireFieldName,
                        conditionType = rule.conditionType,
                    )
                },
            )
            val brandLink = session.load(brandLinkId)
            val liveRulesByField = liveRules.groupBy { it.faireFieldName }
            for (fieldRules in validatedCollection) {
                val deletedRulesWithSentTags = PosBrandImportRuleQueries.findDeletedTagRulesByConditionValues(
                    session = session,
                    brandLinkId = brandLinkId,
                    field = fieldRules.field,
                    conditionValues = fieldRules.rules.mapNotNull { it.conditionValue },
                )
                saveField(
                    session = session,
                    brandLink = brandLink,
                    fieldRules = fieldRules,
                    storedRules = liveRulesByField[fieldRules.field].orEmpty() + deletedRulesWithSentTags,
                )
            }
            session.flush()
            loadCollection(session, brandLinkId)
        }
    }

    private fun saveField(
        session: WriteSession,
        brandLink: DbBrandLink,
        fieldRules: ValidatedImportRules,
        storedRules: List<DbPosBrandImportRule>,
    ) {
        val storedRulesByToken = storedRules.associateBy { it.token }
        val requestedTokens = fieldRules.rules.mapNotNullTo(mutableSetOf()) { it.token }
        val reusableRulesByKey = storedRules.asSequence()
            .filter { it.token !in requestedTokens }
            .sortedWith(compareBy({ it.deleted }, { it.position }))
            .distinctBy { it.conditionKey() }
            .associateBy { it.conditionKey() }
        val matchedRules = fieldRules.rules.withIndex().mapNotNull { (index, rule) ->
            val storedRule = rule.token?.let { storedRulesByToken.getValue(it) } ?: reusableRulesByKey[rule.conditionKey]
            storedRule?.let { index to it }
        }.toMap()
        val matchedTokens = matchedRules.values.mapTo(mutableSetOf()) { it.token }
        val finalTagKeys = fieldRules.rules
            .filter { it.conditionType == ImportRuleConditionType.TAG }
            .mapTo(mutableSetOf()) { it.conditionKey }
        val (conflictingRules, removedRules) = storedRules
            .filter { it.token !in matchedTokens }
            .partition { it.conditionKey() in finalTagKeys }

        for ((index, storedRule) in matchedRules) {
            if (storedRule.conditionValue != fieldRules.rules[index].conditionValue) {
                storedRule.conditionValue = null
            }
        }
        for (conflictingRule in conflictingRules) {
            conflictingRule.conditionValue = null
            conflictingRule.deleted = true
        }
        session.flush()

        for (removedRule in removedRules) {
            removedRule.deleted = true
        }
        for ((index, rule) in fieldRules.rules.withIndex()) {
            val storedRule = matchedRules[index]
            if (storedRule == null) {
                importRuleFactory.create(
                    session = session,
                    dbBrandLink = brandLink,
                    position = index,
                    conditionType = rule.conditionType,
                    conditionValue = rule.conditionValue,
                    faireFieldName = fieldRules.field,
                    faireFieldValue = rule.fieldValue,
                )
            } else {
                storedRule.position = index
                storedRule.conditionValue = rule.conditionValue
                storedRule.faireFieldValue = rule.fieldValue
                storedRule.deleted = false
            }
        }
    }

    private fun loadCollection(session: ReadSession, brandLinkId: Id<DbBrandLink>): ImportRules {
        val liveRulesByField = PosBrandImportRuleQueries.findActiveByBrandLinkId(session, brandLinkId)
            .groupBy { it.faireFieldName }
        return ImportRules(
            rules = ImportRuleField.entries.map { field ->
                val fieldRules = liveRulesByField[field].orEmpty()
                val defaultRule = fieldRules.firstOrNull {
                    it.conditionType == ImportRuleConditionType.DEFAULT && it.position == 0
                }
                FieldImportRules(
                    field_ = ImportRuleProtoMapper.toProto(field),
                    rules = listOf(
                        defaultRule?.toProto()
                            ?: ImportRuleProto(conditionType = ImportRuleConditionTypeProto.DEFAULT),
                    ) + fieldRules
                        .filter { it.conditionType == ImportRuleConditionType.TAG }
                        .map { it.toProto() },
                )
            },
        )
    }

    private fun defaultFieldValue(field: ImportRuleField, defaultCaseSize: Int): String {
        return when (field) {
            ImportRuleField.MIN_ORDER_QUANTITY -> DEFAULT_MIN_ORDER_QUANTITY
            ImportRuleField.CASE_PACK_SIZE -> defaultCaseSize.toString()
        }
    }
}
