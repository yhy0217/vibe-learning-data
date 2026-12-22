package com.faire.shop_integration.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries.MatchedShopifySalesChannelOptionPricePushRow
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPricePusherJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
@NotifyAfter("2026-09-30")
internal class FaireBrandPushProductPricesS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : S3DatasourceBackfill<String, FaireBrandPushProductPricesS3Backfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String =
        S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String =
        config.parameters.csvFileName

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        val productPushPricesRowsByToken =
            linkedMapOf<Token<PRODUCT>, FaireBrandPushProductPricesCsvReader.ProductPushPricesRow>()
        for (record in records) {
            if (FaireBrandPushProductPricesCsvReader.isHeaderLine(record)) continue
            val productPushPricesRow = FaireBrandPushProductPricesCsvReader.parseRow(record) ?: continue
            productPushPricesRowsByToken.putIfAbsent(
                productPushPricesRow.productToken,
                productPushPricesRow,
            )
        }
        if (productPushPricesRowsByToken.isEmpty()) return

        val productTokens = productPushPricesRowsByToken.keys
        val optionMatches = transactor.callReplicaReadOnly { session ->
            BrandProductOptionMatchQueries.findMatchedShopifySalesChannelOptionPricePushRowsByFaireProductTokens(
                session,
                productTokens,
            )
        }
        val productTokensWithMatches = optionMatches.mapToSet { it.productToken }
        for (productToken in productTokens - productTokensWithMatches) {
            logger.warn(
                "FaireBrandPushProductPricesS3Backfill: skipping products with no matched Shopify sales channel option",
                mapOf("productToken" to productToken.id),
            )
        }
        if (optionMatches.isEmpty()) return

        val optionMatchesByProductToken = optionMatches.groupBy { it.productToken }
        val jobs = mutableListOf<FaireBrandPricePusherJob>()
        for (productToken in optionMatchesByProductToken.keys) {
            val productOptionMatches = optionMatchesByProductToken.getValue(productToken)
            val productPushPricesRow = productPushPricesRowsByToken.getValue(productToken)
            logJobPublish(
                productPushPricesRow = productPushPricesRow,
                optionMatchCount = productOptionMatches.size,
                dryRun = config.dryRun,
            )
            if (!config.dryRun) {
                jobs.add(buildPricePushJobForProduct(productPushPricesRow, productOptionMatches))
            }
        }
        if (jobs.isNotEmpty()) {
            jobPublisher.publishInBatch(jobs)
        }
    }

    private fun buildPricePushJobForProduct(
        productPushPricesRow: FaireBrandPushProductPricesCsvReader.ProductPushPricesRow,
        productOptionMatches: List<MatchedShopifySalesChannelOptionPricePushRow>,
    ): FaireBrandPricePusherJob {
        // Only one active brand link should exist for a product. Use the one from the first option match
        val firstOptionMatch = productOptionMatches.first()
        return FaireBrandPricePusherJob(
            identifierToken = firstOptionMatch.brandLinkToken,
            faireProductId = firstOptionMatch.faireProductId,
            optionMatchIds = productOptionMatches.mapToSet { it.optionMatchId },
            preserveMarginOnFaire = !productPushPricesRow.useDefaultMargin,
            marginToPreserveOnFaire = productPushPricesRow.customMarginToPreserve,
            pushPricesOnlyIfPriceSyncIsOn = true,
        )
    }

    private fun logJobPublish(
        productPushPricesRow: FaireBrandPushProductPricesCsvReader.ProductPushPricesRow,
        optionMatchCount: Int,
        dryRun: Boolean,
    ) {
        val message = if (dryRun) {
            "FaireBrandPushProductPricesS3Backfill dry run: would publish FaireBrandPricePusherJob"
        } else {
            "FaireBrandPushProductPricesS3Backfill: publishing FaireBrandPricePusherJob"
        }
        logger.info(
            message,
            mapOf(
                "productToken" to productPushPricesRow.productToken.id,
                "optionMatchCount" to optionMatchCount.toString(),
                "useDefaultMargin" to productPushPricesRow.useDefaultMargin.toString(),
                "csvWholesalePercentageToPreserve" to
                    productPushPricesRow.customMarginToPreserve
                        ?.wholesalePricePercentage
                        ?.toString()
                        .orEmpty(),
                "csvRetailPercentageToPreserve" to
                    productPushPricesRow.customMarginToPreserve
                        ?.retailPricePercentage
                        ?.toString()
                        .orEmpty(),
            ),
        )
    }

    data class Parameters(
        @Description("Name of the CSV file in the temp engineering S3 bucket")
        val csvFileName: String,
    )
}
