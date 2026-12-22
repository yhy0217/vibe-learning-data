package com.faire.catalogs.product_change_history.service.recording

import com.faire.api.common.toValidatedToken
import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val VERSION_ID_LENGTH = 10

/**
 * Transforms raw product change history entries into enriched entries ready for persistence.
 *
 * Enrichment includes: fetching the product option name, generating version IDs,
 * and serializing values to JSON strings.
 */
internal interface ProductChangeHistoryEntryEnricher {
    fun enrichRawEntry(raw: RawProductChangeHistoryEntry): EnrichedProductChangeHistoryEntry
}

@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class RealProductChangeHistoryEntryEnricher @Inject constructor(
    private val gson: Gson,
    private val referenceFetcher: ProductChangeHistoryReferenceFetcher,
) : ProductChangeHistoryEntryEnricher {
    override fun enrichRawEntry(raw: RawProductChangeHistoryEntry): EnrichedProductChangeHistoryEntry {
        return EnrichedProductChangeHistoryEntry(
            token = raw.token,
            productToken = raw.productToken,
            versionId = getVersionId(raw),
            changedAt = DateTime(raw.changedAt),
            entityTableName = raw.entityTableName,
            entityIdentifier = raw.entityId.longValue().toString(),
            changeOperation = raw.changeOperation,
            changeSource = raw.changeSource?.createdWith,
            changeUserToken = raw.changeUserToken,
            changeApiPartnerToken = raw.changeApiPartnerToken,
            productOptionToken = raw.productOptionToken,
            productOptionName = raw.productOptionToken?.let(referenceFetcher::getProductOptionName),
            inventoryLocationToken = raw.inventoryLocationToken,
            fieldName = raw.fieldName,
            fieldType = raw.fieldType,
            beforeValue = raw.oldValue?.serializeToString(),
            afterValue = raw.newValue?.serializeToString(),
            mdcOp = raw.mdcOp ?: getVersionId(raw),
            mdcRop = raw.mdcRop ?: getVersionId(raw),
        )
    }

    private fun getVersionId(raw: RawProductChangeHistoryEntry): String {
        return raw.mdcRop
            ?: raw.mdcOp
            ?: TokenCharGenerators.SECURE.generate(VERSION_ID_LENGTH)
    }

    private val RawProductChangeHistoryEntry.changeUserToken: Token<USER>?
        get() = changeSource?.createdByUserToken?.toValidatedToken<USER>()

    private val RawProductChangeHistoryEntry.changeApiPartnerToken: Token<API_PARTNER>?
        get() = changeSource?.createdWithApiPartnerToken?.toValidatedToken<API_PARTNER>()

    private fun Any.serializeToString(): String {
        // TODO(Marcos): ensure all field types annotated with [ProductChangeHistoryLoggedEntity.Field] are JSON serializable
        return gson.toJson(this)
    }
}
