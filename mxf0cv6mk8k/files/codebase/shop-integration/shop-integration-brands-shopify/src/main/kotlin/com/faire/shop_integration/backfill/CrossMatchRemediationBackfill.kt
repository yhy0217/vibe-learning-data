package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.shop_integration.backfill.CrossMatchRemediationBackfill.RemediationItemConfig
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import java.util.concurrent.ConcurrentHashMap

// ponytail: the injected repo-wide Gson defaults to snake_case, but remediationItemsJson is
// documented (and expected by operators) as camelCase, so parse it with a plain Gson()
// instead (default policy matches field names as declared).
private val gson = Gson()
private val REMEDIATION_ITEM_LIST_TYPE = object : TypeToken<List<RemediationItemConfig>>() {}.type

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
@NeverNotify
internal class CrossMatchRemediationBackfill @Inject constructor(
    private val transactor: Transactor,
    private val crossMatchRemediator: CrossMatchRemediator,
) : YawnParameterizedBackfill<DbPosProduct, CrossMatchRemediationBackfill.Params>() {

    // ponytail: keyed by the raw params JSON (not just a single cached value) since this
    // @Singleton instance could in principle be invoked concurrently for two different backfill
    // runs with different params.
    private val resolvedItemsCache = ConcurrentHashMap<String, Map<Id<DbPosProduct>, ResolvedRemediationItem>>()

    data class Params(
        @Description(
            "POS link token shared by all items in this run. Since each run operates on a single POS link, " +
                "specify this once at the run level rather than per item. The brand link is resolved from this. " +
                "Optional for backward compatibility with queued runs that only persisted remediationItemsJson and " +
                "commitDeletes; in that case each item must include posLinkToken or brandLinkToken.",
        )
        val posLinkToken: String? = null,
        @Description(
            "JSON array of remediation items. Each item must include survivorToken and either " +
                "posProdId or posProductExternalId. staleTokens is optional: when omitted, the " +
                "stale set is inferred at runtime as all Faire products currently matched to the POS product " +
                "except the survivor. deleteStaleProducts (default true) controls whether THIS item's stale " +
                "products are soft-deleted when commitDeletes=true; set it to false for ignore-stray items where " +
                "the stale product must survive and only the misrouted match should be cleared.",
        )
        val remediationItemsJson: String,
        @Description("When true, soft-delete stale Faire products after verification passes.")
        val commitDeletes: Boolean = false,
    )

    data class RemediationItemConfig(
        /** Brand link token (optional; for backward compatibility with queued runs). */
        val brandLinkToken: String? = null,
        /** POS link token (optional; for backward compatibility with queued runs). */
        val posLinkToken: String? = null,
        /** POS product ID (database primary key) identifying which POS product to remediate. */
        @SerializedName("posProdId", alternate = ["posProductId"])
        val posProdId: Long? = null,
        /** POS product external ID (e.g., Shopify product ID) as an alternative to posProdId. */
        val posProductExternalId: String? = null,
        /** Faire product token for the survivor (the one Faire product that should remain matched). */
        @SerializedName("survivorToken", alternate = ["survivorFaireProductToken"])
        val survivorToken: String,
        /** Faire product tokens for stale products to ignore/delete; omit to infer from live DB state. */
        @SerializedName("staleTokens", alternate = ["staleFaireProductTokens"])
        val staleTokens: List<String>? = null,
        /** Whether to soft-delete stale products when commitDeletes=true (false for ignore-only items). */
        val deleteStaleProducts: Boolean = true,
    ) {
        constructor() : this(
            brandLinkToken = null,
            posLinkToken = null,
            posProdId = null,
            posProductExternalId = null,
            survivorToken = "",
            staleTokens = null,
            deleteStaleProducts = true,
        )
    }

    /**
     * Resolves [Params.remediationItemsJson] and scopes the backfill to only the POS products
     * named by the resolved remediation items.
     */
    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbPosProduct, *> {
        val posProductIds = resolveItems(
            session,
            config.parameters.posLinkToken,
            config.parameters.remediationItemsJson,
        ).values.map {
            it.posProductId
        }
        require(posProductIds.isNotEmpty()) { "remediationItemsJson must contain at least one item" }

        return session.createYawnCriteria(DbPosProductTable) { posProducts ->
            addIn(posProducts.id, posProductIds)
        }
    }

    /**
     * Processes each POS product key against its resolved remediation item. Keys without a
     * matching item (e.g. filtered out upstream) are skipped.
     */
    override fun runBatch(keys: List<Id<DbPosProduct>>, config: BackfillConfig<Params>) {
        val itemsByPosProductId = transactor.callPrimaryReadOnly { session ->
            resolveItems(session, config.parameters.posLinkToken, config.parameters.remediationItemsJson)
        }
        crossMatchRemediator.processItems(
            items = keys.mapNotNull { itemsByPosProductId[it] },
            dryRun = config.dryRun,
            commitDeletes = config.parameters.commitDeletes,
        )
    }

    /**
     * Unused: all processing happens in [runBatch] since each POS product needs its own
     * resolved remediation item, not just the entity itself.
     */
    override fun backfill(
        session: WriteSession,
        entity: DbPosProduct,
        config: BackfillConfig<Params>,
    ) {
        error("CrossMatchRemediationBackfill processes POS products in runBatch")
    }

    /**
     * Parses [remediationItemsJson] into [RemediationItemConfig]s and resolves each one to a
     * concrete [ResolvedRemediationItem], keyed by POS product ID. Results are cached by the raw
     * JSON string plus [posLinkToken] since [criteria] and every [runBatch] call would otherwise
     * re-parse and re-resolve the same items.
     *
     * @throws IllegalArgumentException if the JSON is empty or two items resolve to the same POS product.
     */
    @VisibleForTesting
    internal fun resolveItems(
        session: ReadSession,
        posLinkToken: String?,
        remediationItemsJson: String,
    ): Map<Id<DbPosProduct>, ResolvedRemediationItem> {
        val cacheKey = "${posLinkToken.orEmpty()}:$remediationItemsJson"
        return resolvedItemsCache.computeIfAbsent(cacheKey) {
            val itemConfigs = gson.fromJson<List<RemediationItemConfig>>(
                remediationItemsJson,
                REMEDIATION_ITEM_LIST_TYPE,
            )
            require(!itemConfigs.isNullOrEmpty()) { "remediationItemsJson must contain at least one item" }

            val resolvedItems = itemConfigs.map { config ->
                crossMatchRemediator.resolveItemConfig(session, posLinkToken, config)
            }
            val duplicatePosProductIds = resolvedItems.groupingBy { it.posProductId }.eachCount().filterValues { it > 1 }.keys
            require(duplicatePosProductIds.isEmpty()) {
                "remediationItemsJson contains duplicate entries for posProductId(s): $duplicatePosProductIds"
            }
            resolvedItems.associateBy { it.posProductId }
        }
    }
}
