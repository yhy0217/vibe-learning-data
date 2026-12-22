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
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.entity_backfill.YawnKeyedBackfill
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueueBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
@NeverNotify
internal class FulfillmentInboundShipmentBackfill @Inject constructor(
    private val jobPublisher: JobPublisher,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
) : YawnKeyedBackfill<
    DbFulfillmentCredentials,
    Token<FULFILLMENT_CREDENTIALS>,
    FulfillmentInboundShipmentBackfill.Params,
    >() {
    override fun transactor(): Transactor = transactor

    override fun primaryKeyName(): String = "token"

    override fun primaryKeyHibernateName(): String = "token"

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbFulfillmentCredentials, *> {
        val brandTokens = parseBrandTokens(config.parameters.brandTokens)
        require(config.parameters.allLinkedBrands xor brandTokens.isNotEmpty()) {
            SELECTION_REQUIRED_MESSAGE
        }

        return FulfillmentCredentialsQueries
            .criteriaByVendorWithValidAuth(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                now = clock.currentDateTime(),
                brandTokens = brandTokens,
            )
    }

    override fun runBatch(keys: List<Token<FULFILLMENT_CREDENTIALS>>, config: BackfillConfig<Params>) {
        val brandVendors = transactor.callPrimaryReadOnly { session ->
            FulfillmentCredentialsQueries.listBrandAndVendorByTokens(session, keys.toSet())
        }
        if (brandVendors.size < keys.size) {
            logger.warn(
                message = "Could not reload some fulfillment credentials for inbound shipment backfill",
                metadata = mapOf(
                    "requestedCount" to keys.size,
                    "loadedCount" to brandVendors.size,
                ),
            )
        }

        for ((brandToken, _) in brandVendors.distinct()) {
            publishEnqueueJob(brandToken = brandToken, dryRun = config.dryRun)
        }
    }

    private fun publishEnqueueJob(brandToken: Token<BRAND>, dryRun: Boolean) {
        if (dryRun) {
            logger.info(
                "DRY RUN - Would enqueue inbound shipment backfill",
                mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id),
            )
            return
        }

        jobPublisher.publish(FulfillmentEnqueueBackfillInboundShipmentsJob(brandToken = brandToken))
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

    data class Params(
        @Description("Comma-separated brand tokens. Required unless allLinkedBrands is true.")
        val brandTokens: String = "",
        @Description("When true, backfill every SHIPBOB brand with valid credentials. Defaults to false.")
        val allLinkedBrands: Boolean = false,
    )

    companion object {
        internal const val SELECTION_REQUIRED_MESSAGE = "Set brandTokens or allLinkedBrands, not both"
        private const val DELIMITER = ','
    }
}
