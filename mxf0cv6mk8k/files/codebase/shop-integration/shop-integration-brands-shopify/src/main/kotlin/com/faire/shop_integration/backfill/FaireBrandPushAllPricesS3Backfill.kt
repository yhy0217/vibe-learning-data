package com.faire.shop_integration.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.catalog.toDataObject
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPushAllPricesJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
@NotifyAfter("2026-09-30")
internal class FaireBrandPushAllPricesS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : S3DatasourceBackfill<String, FaireBrandPushAllPricesS3Backfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String =
        S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String =
        config.parameters.csvFileName

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        val brandPushAllPricesRowsByToken =
            linkedMapOf<Token<BRAND>, FaireBrandPushAllPricesCsvReader.BrandPushAllPricesRow>()
        for (record in records) {
            if (FaireBrandPushAllPricesCsvReader.isHeaderLine(record)) continue
            val brandPushAllPricesRow = FaireBrandPushAllPricesCsvReader.parseRow(record) ?: continue
            brandPushAllPricesRowsByToken.putIfAbsent(
                brandPushAllPricesRow.brandToken,
                brandPushAllPricesRow,
            )
        }
        if (brandPushAllPricesRowsByToken.isEmpty()) return

        val brandTokens = brandPushAllPricesRowsByToken.keys
        val brandLinkPriceConversionSettings = transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.findActiveShopifyBrandLinkPriceConversionSettingsByBrandTokens(session, brandTokens)
        }
        for (brandToken in brandTokens - brandLinkPriceConversionSettings.mapToSet { it.brandToken }) {
            logger.warn(
                "FaireBrandPushAllPricesS3Backfill: skipping brand with no active Shopify brand link",
                mapOf("brandToken" to brandToken.id),
            )
        }
        if (brandLinkPriceConversionSettings.isEmpty()) return

        if (config.dryRun) {
            for (brandLinkPriceConversionSetting in brandLinkPriceConversionSettings) {
                val brandPushAllPricesRow =
                    brandPushAllPricesRowsByToken.getValue(brandLinkPriceConversionSetting.brandToken)
                logJobPublish(
                    brandToken = brandLinkPriceConversionSetting.brandToken,
                    brandPushAllPricesRow = brandPushAllPricesRow,
                    dryRun = true,
                )
            }
            return
        }

        jobPublisher.publishInBatch(
            brandLinkPriceConversionSettings.map { brandLinkPriceConversionSetting ->
                val brandPushAllPricesRow =
                    brandPushAllPricesRowsByToken.getValue(brandLinkPriceConversionSetting.brandToken)
                logJobPublish(
                    brandToken = brandLinkPriceConversionSetting.brandToken,
                    brandPushAllPricesRow = brandPushAllPricesRow,
                    dryRun = false,
                )
                FaireBrandPushAllPricesJob(
                    identifierToken = brandLinkPriceConversionSetting.brandLinkToken,
                    pushPricesOnlyIfPriceSyncIsOn = true,
                    marginToPreserveOnFaire = when {
                        brandPushAllPricesRow.useDefaultMargin -> null
                        brandPushAllPricesRow.customMarginToPreserve != null ->
                            brandPushAllPricesRow.customMarginToPreserve
                        else -> brandLinkPriceConversionSetting.priceConversionSetting.toDataObject()
                    },
                )
            },
        )
    }

    private fun logJobPublish(
        brandToken: Token<BRAND>,
        brandPushAllPricesRow: FaireBrandPushAllPricesCsvReader.BrandPushAllPricesRow,
        dryRun: Boolean,
    ) {
        val message = if (dryRun) {
            "FaireBrandPushAllPricesS3Backfill dry run: would publish FaireBrandPushAllPricesJob"
        } else {
            "FaireBrandPushAllPricesS3Backfill: publishing FaireBrandPushAllPricesJob"
        }
        logger.info(
            message,
            mapOf(
                "brandToken" to brandToken.id,
                "useDefaultMargin" to brandPushAllPricesRow.useDefaultMargin.toString(),
                "csvWholesalePercentageToPreserve" to
                    brandPushAllPricesRow.customMarginToPreserve
                        ?.wholesalePricePercentage
                        ?.toString()
                        .orEmpty(),
                "csvRetailPercentageToPreserve" to
                    brandPushAllPricesRow.customMarginToPreserve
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
