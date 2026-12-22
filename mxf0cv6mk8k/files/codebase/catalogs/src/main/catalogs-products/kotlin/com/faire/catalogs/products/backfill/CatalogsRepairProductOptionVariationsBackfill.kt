package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionVariation
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.backfill.CatalogsRepairProductOptionVariationsBackfillMetric.Result
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.splitByWhitespace
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.catalogs.products.backfill.CatalogsRepairProductOptionVariationsBackfillOptionMetric.Result as OptionResult

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)
private const val PRODUCT_REPAIR_LOG_MESSAGE = "Repairing product option variations from the variation map"
private const val CELL_REWRITE_LOG_MESSAGE = "Planning product option variation cell rewrite"
private const val CELL_DROP_LOG_MESSAGE = "Planning product option variation cell drop"
private const val OPTION_SKIP_LOG_MESSAGE = "Skipping deleted option variation repair"

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@NeverNotify
internal class CatalogsRepairProductOptionVariationsBackfill @Inject constructor(
    private val dbProductOptionFactory: DbCatalogProductOption.Factory,
) : YawnExposedEntityParametrizedBackfill<
    DbCatalogProduct,
    PRODUCT,
    CatalogsRepairProductOptionVariationsBackfill.Parameters,
    >() {

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        val options = entity.optionsIncludingDeleted
        val staleVariations = options.asSequence()
            .flatMap { option ->
                option.getOrderedVariations().asSequence()
                    .filter { it.productVariationMapEntryValue == null }
            }
            .toList()
        if (staleVariations.isEmpty()) {
            CatalogsRepairProductOptionVariationsBackfillMetric.record(Result.SKIPPED_NO_STALE, dryRun)
            return
        }

        val aliasIndex = ProductVariationMapAliasIndexFactory.create(session, entity)
        val resolutionByStale = staleVariations.associateWith { variation ->
            ProductOptionVariationMapCellResolver.classify(
                povName = variation.name,
                povValue = variation.value,
                entries = aliasIndex.entries,
                values = aliasIndex.values,
            )
        }
        val liveStaleResolutions = options.asSequence()
            .filterNot { it.states.isDeleted }
            .flatMap { option ->
                option.getOrderedVariations().asSequence().mapNotNull { resolutionByStale[it] }
            }
            .toList()
        if (ProductOptionVariationMapCellResolver.liveStaleBlocksProduct(liveStaleResolutions)) {
            recordAndLog(
                result = Result.SKIPPED_NOT_FULLY_RESOLVED,
                dryRun = dryRun,
                productToken = entity.token,
                extra = mapOf(
                    "statuses" to liveStaleResolutions.asSequence()
                        .map { it.status.name }
                        .distinct()
                        .joinToString(),
                    "staleCount" to staleVariations.size,
                ),
            )
            return
        }

        val repairs = planRepairs(session, entity.token, options, resolutionByStale, dryRun) ?: return
        if (repairs.isEmpty()) {
            return
        }

        logger.info(
            message = PRODUCT_REPAIR_LOG_MESSAGE,
            metadata = mapOf(
                LogMetadataKeys.PRODUCT_TOKEN to entity.token.id,
            ) + CustomLogDetails.metadata(
                "dryRun" to dryRun,
                "optionCount" to repairs.size,
                "deletedOptionCount" to repairs.count { it.optionDeleted },
                "staleCount" to staleVariations.size,
            ),
        )
        logPlannedCellChanges(dryRun, entity.token, repairs)

        if (dryRun) {
            for (repair in repairs) {
                recordOptionResult(OptionResult.REPAIRED, dryRun = true, optionDeleted = repair.optionDeleted)
            }
            CatalogsRepairProductOptionVariationsBackfillMetric.record(Result.REPAIRED, dryRun = true)
            return
        }

        for (repair in repairs) {
            applyRepair(session, repair)
            recordOptionResult(OptionResult.REPAIRED, dryRun = false, optionDeleted = repair.optionDeleted)
        }

        CatalogsRepairProductOptionVariationsBackfillMetric.record(Result.REPAIRED, dryRun = false)
    }

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val productTokens = parseProductTokens(parameters.productTokens)
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            if (!parameters.includeAllProducts) {
                addIn(product.token, productTokens)
            }
            addNotEq(product.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
        }
    }

    override fun validate(config: BaseBackfillConfig<Parameters>): CreateBackfillConfig {
        config.parameters.requireExclusiveSelection()
        return super.validate(config)
    }

    data class Parameters(
        @Description("Space-separated product tokens. Required unless includeAllProducts is true.")
        val productTokens: String? = null,
        @Description("Scan all non-soft-deleted products. Mutually exclusive with productTokens. Defaults to false.")
        val includeAllProducts: Boolean = false,
    ) {
        constructor(vararg productTokens: Token<PRODUCT>) : this(
            productTokens = productTokens.joinToString(" ") { it.id },
        )

        fun requireExclusiveSelection() {
            val hasTokens = !productTokens.isNullOrBlank()
            require(hasTokens xor includeAllProducts) { SELECTION_REQUIRED_MESSAGE }
        }

        companion object {
            internal const val SELECTION_REQUIRED_MESSAGE =
                "Set productTokens or includeAllProducts=true, not both"
        }
    }

    private fun planRepairs(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        options: List<DbCatalogProductOption>,
        resolutionByStale: Map<DbCatalogProductOptionVariation, CellResolution>,
        dryRun: Boolean,
    ): List<OptionRepair>? {
        val currentByOption = options.associateWith { option ->
            option.getOrderedVariations().map { variation ->
                CurrentOptionVariation(
                    name = variation.name,
                    value = variation.value,
                    resolution = resolutionByStale[variation],
                )
            }
        }
        val plannedOrCurrentTuples = options.associateTo(mutableMapOf()) { option ->
            option.token to ProductOptionVariationMapCellResolver.normalizedVariationTuple(
                currentByOption.getValue(option).map { it.name to it.value },
            )
        }

        val repairs = mutableListOf<OptionRepair>()
        val liveOptions = options.asSequence()
            .filterNot { it.states.isDeleted }
            .sortedBy { it.id.longValue() }
            .toList()
        val finalLiveTuples = linkedMapOf<Token<PRODUCT_OPTION>, List<Pair<String, String>>>()
        for (option in liveOptions) {
            val current = currentByOption.getValue(option)
            val currentTuple = ProductOptionVariationMapCellResolver.normalizedVariationTuple(
                current.map { it.name to it.value },
            )
            if (current.none { it.resolution != null }) {
                finalLiveTuples[option.token] = currentTuple
                continue
            }
            val planned = ProductOptionVariationMapCellResolver.planRepairs(current)
            if (planned == null) {
                recordAndLog(Result.SKIPPED_COLLISION, dryRun, productToken)
                return null
            }
            if (ProductOptionVariationMapCellResolver.plannedEqualsCurrent(current, planned)) {
                recordOptionResult(OptionResult.SKIPPED_UNCHANGED, dryRun, optionDeleted = false)
                finalLiveTuples[option.token] = currentTuple
                continue
            }
            val plannedTuple = ProductOptionVariationMapCellResolver.normalizedVariationTuple(
                planned.map { it.name to it.value },
            )
            finalLiveTuples[option.token] = plannedTuple
            repairs.add(
                OptionRepair(
                    option = option,
                    variations = toProductVariations(planned),
                    cellChanges = ProductOptionVariationMapCellResolver.describeCellChanges(current, planned),
                    optionDeleted = false,
                ),
            )
        }
        val liveCollision = duplicateTupleOwner(finalLiveTuples)
        if (liveCollision != null) {
            recordAndLog(
                result = Result.SKIPPED_COLLISION,
                dryRun = dryRun,
                productToken = productToken,
                extra = mapOf("collidesWith" to liveCollision.id),
            )
            return null
        }
        for ((token, tuple) in finalLiveTuples) {
            plannedOrCurrentTuples[token] = tuple
        }

        val deletedOptions = options.asSequence()
            .filter { it.states.isDeleted }
            .sortedBy { it.id.longValue() }
            .toList()
        for (option in deletedOptions) {
            val current = currentByOption.getValue(option)
            if (current.none { it.resolution != null }) {
                continue
            }
            val staleResolutions = current.mapNotNull { it.resolution }
            if (!ProductOptionVariationMapCellResolver.isFullyResolved(staleResolutions)) {
                recordDeletedOptionSkip(
                    result = OptionResult.SKIPPED_DELETED_NOT_RESOLVED,
                    dryRun = dryRun,
                    productToken = productToken,
                    optionToken = option.token,
                )
                continue
            }
            val planned = ProductOptionVariationMapCellResolver.planRepairs(current)
            if (planned == null) {
                recordDeletedOptionSkip(
                    result = OptionResult.SKIPPED_DELETED_COLLISION,
                    dryRun = dryRun,
                    productToken = productToken,
                    optionToken = option.token,
                )
                continue
            }
            if (ProductOptionVariationMapCellResolver.plannedEqualsCurrent(current, planned)) {
                recordOptionResult(OptionResult.SKIPPED_UNCHANGED, dryRun, optionDeleted = true)
                continue
            }
            val plannedTuple = ProductOptionVariationMapCellResolver.normalizedVariationTuple(
                planned.map { it.name to it.value },
            )
            val collidesWith = occupyingOptionToken(
                optionToken = option.token,
                plannedTuple = plannedTuple,
                plannedOrCurrentTuples = plannedOrCurrentTuples,
                among = plannedOrCurrentTuples.keys,
            )
            if (collidesWith != null) {
                recordDeletedOptionSkip(
                    result = OptionResult.SKIPPED_DELETED_TUPLE_OCCUPIED,
                    dryRun = dryRun,
                    productToken = productToken,
                    optionToken = option.token,
                    extra = mapOf("collidesWith" to collidesWith.id),
                )
                continue
            }
            repairs.add(
                OptionRepair(
                    option = option,
                    variations = toProductVariations(planned),
                    cellChanges = ProductOptionVariationMapCellResolver.describeCellChanges(current, planned),
                    optionDeleted = true,
                ),
            )
            plannedOrCurrentTuples[option.token] = plannedTuple
        }
        return repairs
    }

    private fun applyRepair(session: WriteSession, repair: OptionRepair) {
        val plannedNames = repair.variations.map { it.name!!.trim() }
        val caseOnlyNameMismatches = repair.option.variations.filter { existing ->
            plannedNames.any { plannedName ->
                existing.nameIsEqualToTrimmed(plannedName) && existing.name != plannedName
            }
        }
        for (existing in caseOnlyNameMismatches) {
            existing.detach()
            session.update(existing)
        }
        repair.option.variations.removeAll(caseOnlyNameMismatches)

        dbProductOptionFactory.setVariations(session, repair.option, repair.variations)
        session.update(repair.option)
    }

    private fun toProductVariations(planned: List<PlannedOptionVariation>): List<ProductVariation> {
        return planned.map { variation ->
            ProductVariation(
                name = variation.name,
                value_ = variation.value,
            )
        }
    }

    private fun occupyingOptionToken(
        optionToken: Token<PRODUCT_OPTION>,
        plannedTuple: List<Pair<String, String>>,
        plannedOrCurrentTuples: Map<Token<PRODUCT_OPTION>, List<Pair<String, String>>>,
        among: Set<Token<PRODUCT_OPTION>>,
    ): Token<PRODUCT_OPTION>? {
        return plannedOrCurrentTuples.entries.asSequence()
            .filter { it.key != optionToken && it.key in among }
            .firstOrNull { it.value == plannedTuple }
            ?.key
    }

    private fun duplicateTupleOwner(
        tuples: Map<Token<PRODUCT_OPTION>, List<Pair<String, String>>>,
    ): Token<PRODUCT_OPTION>? {
        return tuples.entries
            .groupBy({ it.value }, { it.key })
            .values
            .firstOrNull { it.size > 1 }
            ?.get(1)
    }

    private fun logPlannedCellChanges(
        dryRun: Boolean,
        productToken: Token<PRODUCT>,
        repairs: List<OptionRepair>,
    ) {
        for (repair in repairs) {
            for (change in repair.cellChanges) {
                logger.info(
                    message = if (change.dropped) CELL_DROP_LOG_MESSAGE else CELL_REWRITE_LOG_MESSAGE,
                    metadata = mapOf(
                        LogMetadataKeys.PRODUCT_TOKEN to productToken.id,
                    ) + CustomLogDetails.metadata(
                        "dryRun" to dryRun,
                        "optionToken" to repair.option.token.id,
                        "optionDeleted" to repair.optionDeleted,
                        "oldName" to change.oldName,
                        "oldValue" to change.oldValue,
                        "newName" to change.newName,
                        "newValue" to change.newValue,
                        "dropped" to change.dropped,
                    ),
                )
            }
        }
    }

    private fun recordAndLog(
        result: Result,
        dryRun: Boolean,
        productToken: Token<PRODUCT>,
        extra: Map<String, Any> = mapOf(),
    ) {
        CatalogsRepairProductOptionVariationsBackfillMetric.record(result, dryRun)
        logger.info(
            message = "Skipping product option variation repair",
            metadata = mapOf(
                LogMetadataKeys.PRODUCT_TOKEN to productToken.id,
            ) + CustomLogDetails.metadata(
                mapOf(
                    "dryRun" to dryRun,
                    "result" to result.name,
                ) + extra,
            ),
        )
    }

    private fun recordDeletedOptionSkip(
        result: OptionResult,
        dryRun: Boolean,
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        extra: Map<String, Any> = mapOf(),
    ) {
        recordOptionResult(result, dryRun, optionDeleted = true)
        logger.info(
            message = OPTION_SKIP_LOG_MESSAGE,
            metadata = mapOf(
                LogMetadataKeys.PRODUCT_TOKEN to productToken.id,
            ) + CustomLogDetails.metadata(
                mapOf(
                    "dryRun" to dryRun,
                    "result" to result.name,
                    "optionToken" to optionToken.id,
                    "optionDeleted" to true,
                ) + extra,
            ),
        )
    }

    private fun recordOptionResult(result: OptionResult, dryRun: Boolean, optionDeleted: Boolean) {
        CatalogsRepairProductOptionVariationsBackfillOptionMetric.record(result, dryRun, optionDeleted)
    }

    private data class OptionRepair(
        val option: DbCatalogProductOption,
        val variations: List<ProductVariation>,
        val cellChanges: List<PlannedCellChange>,
        val optionDeleted: Boolean,
    )
}

private fun parseProductTokens(productTokens: String?): List<Token<PRODUCT>> {
    if (productTokens.isNullOrBlank()) {
        return listOf()
    }
    return productTokens.splitByWhitespace().map { it.trim().toToken() }
}
