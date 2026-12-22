@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.fulfillment.backfills

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CREDENTIALS
import com.faire.common.isValidTokenOf
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.entity_backfill.YawnKeyedBackfill
import com.faire.shipping.fulfillment.jobs.FulfillmentResyncBrandProductsJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DELIMITER = ','

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@NeverNotify
internal class FulfillmentResyncBrandProductsBackfill @Inject constructor(
    private val jobPublisher: JobPublisher,
    @CrdbDefaultCustom private val transactor: Transactor,
) : YawnKeyedBackfill<
    DbFulfillmentCredentials,
    Token<FULFILLMENT_CREDENTIALS>,
    FulfillmentResyncBrandProductsBackfill.Params,
    >() {
    override fun transactor(): Transactor = transactor

    override fun primaryKeyName(): String = "token"

    override fun primaryKeyHibernateName(): String = "token"

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbFulfillmentCredentials, *> {
        val brandTokens = parseBrandTokens(config.parameters.brandTokens)
        require(brandTokens.isNotEmpty()) { "brandTokens must contain at least one brand token" }

        return FulfillmentCredentialsQueries
            .criteriaByBrandTokensAndVendor(
                session = session,
                brandTokens = brandTokens,
                fulfillmentVendor = config.parameters.fulfillmentVendor(),
            )
    }

    override fun runBatch(keys: List<Token<FULFILLMENT_CREDENTIALS>>, config: BackfillConfig<Params>) {
        val keySet = keys.toSet()
        val brandTokens = parseBrandTokens(config.parameters.brandTokens)
        if (brandTokens.isEmpty()) return
        val brandVendors = transactor.callPrimaryReadOnly { session ->
            FulfillmentCredentialsQueries.listBrandAndVendorByTokens(session, keySet)
        }.filter { (brandToken, _) -> brandToken in brandTokens }

        for ((brandToken, fulfillmentVendor) in brandVendors) {
            publishForBrand(brandToken, fulfillmentVendor, config.dryRun)
        }
    }

    private fun publishForBrand(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        dryRun: Boolean,
    ) {
        if (dryRun) {
            logger.info(
                "DRY RUN - Would enqueue resync for brand",
                mapOf(
                    "brandToken" to brandToken.id,
                    "fulfillmentVendor" to fulfillmentVendor,
                ),
            )
            return
        }

        jobPublisher.publish(
            FulfillmentResyncBrandProductsJob(
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
            ),
        )
        logger.info(
            "Enqueued resync coordinator for brand",
            mapOf(
                "brandToken" to brandToken.id,
                "fulfillmentVendor" to fulfillmentVendor,
            ),
        )
    }

    data class Params(
        @Description("Comma-separated brand tokens to resync (e.g. b_abc,b_def). Required.")
        val brandTokens: String,
        @Description("Fulfillment vendor for which to resync products. Defaults to SHIPBOB.")
        val fulfillmentVendor: String = FulfillmentVendor.SHIPBOB.name,
    ) {
        fun fulfillmentVendor(): FulfillmentVendor =
            FulfillmentVendor.valueOf(fulfillmentVendor.trim().ifEmpty { FulfillmentVendor.SHIPBOB.name })
    }

    private fun parseBrandTokens(tokensString: String): Set<Token<BRAND>> {
        return tokensString
            .split(DELIMITER)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapToSet { raw ->
                require(raw.isValidTokenOf(BRAND)) { "invalid brand token: $raw" }
                raw.toToken<BRAND>()
            }
    }
}
