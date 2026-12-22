package com.faire.catalogs.product_change_history.service.recording

import com.faire.catalogs.product_change_history.service.getTableName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val SOURCES_WITH_USER_AND_API_PARTNER = setOf(
    Product.CreatedWith.EXTERNAL_API_V2,
    Product.CreatedWith.BRAND_MCP,
)

/**
 * Validates enriched product change history entries before persistence.
 *
 * @throws ProductChangeHistoryEntryValidationException if any validation rules fail.
 */
internal fun interface ProductChangeHistoryValidator {
    fun validate(enriched: EnrichedProductChangeHistoryEntry)
}

@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class RealProductChangeHistoryValidator @Inject constructor(
    dbEntities: Set<Class<out DbEntity>>,
) : ProductChangeHistoryValidator {
    private val dbEntitiesByTableName = dbEntities.associateBy { it.getTableName() }

    override fun validate(enriched: EnrichedProductChangeHistoryEntry) {
        val errors = mutableListOf<String>()

        validateRequiredFields(enriched, errors)
        validateChangeOperation(enriched, errors)
        validateFieldName(enriched, errors)
        validateChangeAttribution(enriched, errors)

        if (errors.isNotEmpty()) {
            throw ProductChangeHistoryEntryValidationException("Product change history validation failed", errors)
        }
    }

    private fun validateRequiredFields(enriched: EnrichedProductChangeHistoryEntry, errors: MutableList<String>) {
        if (enriched.entityTableName.isBlank()) {
            errors.add("entityName cannot be blank")
        }

        if (enriched.entityTableName !in dbEntitiesByTableName) {
            errors.add("entityName is not registered as a database entity")
        }

        if (enriched.entityIdentifier.isBlank()) {
            errors.add("entityIdentifier cannot be blank")
        }

        if (enriched.fieldName.isBlank()) {
            errors.add("fieldName cannot be blank")
        }

        if (enriched.versionId.isBlank()) {
            errors.add("versionId cannot be blank")
        }

        if (enriched.mdcOp?.isBlank() == true) {
            errors.add("mdcOp cannot be blank")
        }

        if (enriched.mdcRop?.isBlank() == true) {
            errors.add("mdcRop cannot be blank")
        }
    }

    private fun validateChangeOperation(enriched: EnrichedProductChangeHistoryEntry, errors: MutableList<String>) {
        when (enriched.changeOperation) {
            ChangeOperation.ADDED -> {
                if (enriched.beforeValue != null) {
                    errors.add("ADDED operation should have null beforeValue, but got: ${enriched.beforeValue}")
                }

                if (enriched.afterValue == null) {
                    errors.add("ADDED operation must have afterValue")
                }
            }
            ChangeOperation.REMOVED -> {
                if (enriched.afterValue != null) {
                    errors.add("REMOVED operation should have null afterValue, but got: ${enriched.afterValue}")
                }

                if (enriched.beforeValue == null) {
                    errors.add("REMOVED operation must have beforeValue")
                }
            }
            ChangeOperation.MODIFIED -> {
                if (enriched.beforeValue == null) {
                    errors.add("MODIFIED operation must have beforeValue")
                }
                if (enriched.afterValue == null) {
                    errors.add("MODIFIED operation must have afterValue")
                }
            }
            ChangeOperation.CHANGE_OPERATION_UNKNOWN -> {
                errors.add("Unknown change operation: ${enriched.changeOperation}")
            }
        }
    }

    private fun validateFieldName(enriched: EnrichedProductChangeHistoryEntry, errors: MutableList<String>) {
        if (enriched.fieldName.length > 255) {
            errors.add("fieldName exceeds maximum length of 255 characters: ${enriched.fieldName.length}")
        }
    }

    private fun validateChangeAttribution(enriched: EnrichedProductChangeHistoryEntry, errors: MutableList<String>) {
        if (
            enriched.changeUserToken != null &&
            enriched.changeApiPartnerToken != null &&
            enriched.changeSource !in SOURCES_WITH_USER_AND_API_PARTNER
        ) {
            errors.add("Change has both user and API partner tokens")
        }
    }
}
