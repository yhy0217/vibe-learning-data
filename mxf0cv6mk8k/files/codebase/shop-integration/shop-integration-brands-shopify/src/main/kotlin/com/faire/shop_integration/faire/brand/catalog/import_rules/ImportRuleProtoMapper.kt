package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.shop_integration.ImportRuleConditionType as ImportRuleConditionTypeProto
import com.faire.shop_integration.ImportRuleField as ImportRuleFieldProto

internal object ImportRuleProtoMapper {
    fun toProto(field: ImportRuleField): ImportRuleFieldProto {
        return when (field) {
            ImportRuleField.MIN_ORDER_QUANTITY -> ImportRuleFieldProto.MIN_ORDER_QUANTITY
            ImportRuleField.CASE_PACK_SIZE -> ImportRuleFieldProto.CASE_PACK_SIZE
        }
    }

    fun fromProto(field: ImportRuleFieldProto?): ImportRuleField? {
        return when (field) {
            ImportRuleFieldProto.MIN_ORDER_QUANTITY -> ImportRuleField.MIN_ORDER_QUANTITY
            ImportRuleFieldProto.CASE_PACK_SIZE -> ImportRuleField.CASE_PACK_SIZE
            ImportRuleFieldProto.IMPORT_RULE_FIELD_UNKNOWN, null -> null
        }
    }

    fun toProto(conditionType: ImportRuleConditionType): ImportRuleConditionTypeProto {
        return when (conditionType) {
            ImportRuleConditionType.DEFAULT -> ImportRuleConditionTypeProto.DEFAULT
            ImportRuleConditionType.TAG -> ImportRuleConditionTypeProto.TAG
        }
    }

    fun fromProto(conditionType: ImportRuleConditionTypeProto?): ImportRuleConditionType? {
        return when (conditionType) {
            ImportRuleConditionTypeProto.DEFAULT -> ImportRuleConditionType.DEFAULT
            ImportRuleConditionTypeProto.TAG -> ImportRuleConditionType.TAG
            ImportRuleConditionTypeProto.IMPORT_RULE_CONDITION_TYPE_UNKNOWN, null -> null
        }
    }
}
