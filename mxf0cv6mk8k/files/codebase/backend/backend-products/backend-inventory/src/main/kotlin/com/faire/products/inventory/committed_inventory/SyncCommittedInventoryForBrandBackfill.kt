// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory.committed_inventory

import app.cash.backfila.client.NoParameters
import com.faire.api.common.toValidatedToken
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BackfillParameter
import com.faire.brand.DbBrand
import com.faire.brand.DbBrandTable
import com.faire.common.TokenType.BRAND
import com.faire.common.trimToNull
import com.faire.core.common.NeverNotify
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This backfill is used to re-sync committed inventory.
 *   - If [UPDATE_ON_HAND_INVENTORY_PARAMETER] is true, we adjust on hand inventory by the same
 *     amount as committed inventory.
 *   - If [BRAND_TOKENS_PARAMETER] is specified, we only sync for those brands, otherwise we sync
 *     for all brands.
 *
 * Use [SyncCommittedInventoryForProductOptionS3Backfill] instead when the product options that
 * need correcting are already known, to avoid reading every product option of their brands.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
// This backfill is meant to exist for an indefinite amount of time because it will be used to resolve incorrect
// committed inventory counts.
@NeverNotify
internal class SyncCommittedInventoryForBrandBackfill @Inject constructor(
    private val committedInventorySyncer: CommittedInventorySyncer,
    private val transactor: Transactor,
) : YawnParameterizedBackfill<DbBrand, NoParameters>() {
    /**
     * Overridden because the inherited implementation holds a single transaction open around the
     * whole batch, so any transaction opened inside [backfill] would just join it and never commit.
     * Each page of product options is committed separately to reduce transaction duration; see
     * [CommittedInventorySyncer.syncForBrand].
     */
    override fun runBatch(keys: List<Id<DbBrand>>, config: BackfillConfig<NoParameters>) {
        LoggingMdc.withLoggingContext(mapOf(LogMetadataKeys.TRANSACTION_CALLER_CLASS_NAME to this.javaClass.name)) {
            val brandTokensById = transactor.callPrimaryReadOnly { session ->
                session.createYawnProjectedCriteria(DbBrandTable) { brands ->
                    addIn(brands.id, keys)
                    project(YawnProjections.pair(brands.id, brands.token))
                }.list().toMap()
            }

            val options = CommittedInventorySyncOptions(
                idempotenceTokenOperation = IDEMPOTENCE_TOKEN_OPERATION,
                backfillId = config.backfillId,
                dryRun = config.dryRun,
                updateOnHandInventory = config.parametersMap.getValue(UPDATE_ON_HAND_INVENTORY_PARAMETER)
                    .utf8()
                    .toBoolean(),
            )

            for (id in keys) {
                val brandToken = brandTokensById[id] ?: continue
                committedInventorySyncer.syncForBrand(brandToken, options)
            }
        }
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<NoParameters>,
    ): EntityYawnQueryBuilder<DbBrand, *> {
        val brandTokenStrings = config.parametersMap[BRAND_TOKENS_PARAMETER]?.utf8()?.split(",")
        val brandTokens = if (!brandTokenStrings.isNullOrEmpty()) {
            brandTokenStrings.mapNotNull { it.trimToNull()?.toValidatedToken<BRAND>() }
        } else {
            listOf()
        }

        return session.createYawnCriteria(DbBrandTable) { brands ->
            addEq(brands.isInternal, false)
            if (brandTokens.isNotEmpty()) {
                addIn(brands.token, brandTokens)
            }
        }
    }

    @Deprecated("Use a data class generic argument")
    @Suppress("DoNotUseDeprecatedProductArea")
    override fun parameters(): List<BackfillParameter> {
        return listOf(
            BackfillParameter(
                name = UPDATE_ON_HAND_INVENTORY_PARAMETER,
                description = """
              If true, adjusts the on hand inventory by the same amount as the committed inventory 
              so the current available inventory does not change.
              If false, only adjusts the committed inventory which would decrease the available inventory.
                """.trimIndent(),
                required = true,
            ),
            BackfillParameter(
                name = BRAND_TOKENS_PARAMETER,
                description = """
              A comma-separated list of brand tokens to sync committed inventory for.
              If null, this backfill will sync committed inventory for ALL BRANDS.
                """.trimIndent(),
                required = false,
            ),
        )
    }

    companion object {
        const val UPDATE_ON_HAND_INVENTORY_PARAMETER = "updateOnHandInventory"
        const val BRAND_TOKENS_PARAMETER = "brandTokens"

        private const val IDEMPOTENCE_TOKEN_OPERATION = "SyncCommittedInventoryForBrandBackfill"
    }
}
