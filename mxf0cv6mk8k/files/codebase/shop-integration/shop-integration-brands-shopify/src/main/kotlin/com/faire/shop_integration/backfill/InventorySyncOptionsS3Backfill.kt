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
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.backfill.InventorySyncOptionsCsvReader.InventorySyncOption
import com.faire.shop_integration.backfill.InventorySyncOptionsCsvReader.InventorySyncOption.CONTINUE_SELLING_WHEN_OUT_OF_STOCK
import com.faire.shop_integration.backfill.InventorySyncOptionsCsvReader.InventorySyncOption.UNTRACKED_INVENTORY
import com.faire.shop_integration.backfill.InventorySyncOptionsCsvReader.InventorySyncOptionRow
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductPushAllOutOfStockPoliciesJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling.IGNORE
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling.MIRROR_POS
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@NotifyAfter("2026-12-01")
internal class InventorySyncOptionsS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val clock: Clock,
) : S3DatasourceBackfill<String, InventorySyncOptionsS3Backfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String =
        S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String =
        config.parameters.csvFileName

    override fun validate(config: PrepareBackfillConfig<Parameters>) {
        require(config.parameters.csvFileName.isNotBlank()) { "csvFileName must not be blank" }
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        val rowsByBrandAndOption = linkedMapOf<Pair<Token<BRAND>, InventorySyncOption>, InventorySyncOptionRow>()
        for (record in records) {
            if (InventorySyncOptionsCsvReader.isHeaderLine(record)) continue
            val row = InventorySyncOptionsCsvReader.parseRow(record) ?: continue
            rowsByBrandAndOption[row.brandToken to row.option] = row
        }
        if (rowsByBrandAndOption.isEmpty()) return
        val rowsByBrandToken = rowsByBrandAndOption.values.groupBy { it.brandToken }

        transactor.callPrimary { session ->
            val inventoryPushJobs = mutableListOf<FaireBrandInventoryPusherJob>()
            val outOfStockPolicyPushJobs = mutableListOf<FaireProductPushAllOutOfStockPoliciesJob>()
            val dbBrandLinks = BrandLinkQueries.findActiveShopifyBrandLinksByBrandTokens(
                session = session,
                brandTokens = rowsByBrandToken.keys,
            )
            for (brandToken in rowsByBrandToken.keys - dbBrandLinks.mapToSet { it.faire_brand.token }) {
                logger.warn(
                    "InventorySyncOptionsS3Backfill: skipping brand with no active Shopify brand link",
                    mapOf("brandToken" to brandToken.id),
                )
            }

            for (dbBrandLink in dbBrandLinks) {
                val brandToken = dbBrandLink.faire_brand.token
                for (row in rowsByBrandToken.getValue(brandToken)) {
                    val untrackedInventoryHandling = if (row.value) MIRROR_POS else IGNORE
                    val alreadySet = when (row.option) {
                        UNTRACKED_INVENTORY -> dbBrandLink.untrackedInventoryHandling == untrackedInventoryHandling
                        CONTINUE_SELLING_WHEN_OUT_OF_STOCK -> dbBrandLink.outOfStockPolicySync == row.value
                    }
                    if (alreadySet) continue

                    logger.info(
                        "InventorySyncOptionsS3Backfill: updating inventory sync option",
                        mapOf(
                            "brandToken" to brandToken.id,
                            "brandLinkToken" to dbBrandLink.token.id,
                            "option" to row.option.name,
                            "value" to row.value.toString(),
                            "dryRun" to config.dryRun.toString(),
                        ),
                    )
                    if (config.dryRun) continue

                    when (row.option) {
                        UNTRACKED_INVENTORY -> {
                            dbBrandLink.untrackedInventoryHandling = untrackedInventoryHandling
                            if (row.value && dbBrandLink.inventory_sync_enabled) {
                                inventoryPushJobs.add(FaireBrandInventoryPusherJob(brandToken, syncAll = true))
                            }
                        }
                        CONTINUE_SELLING_WHEN_OUT_OF_STOCK -> if (row.value) {
                            dbBrandLink.enableOutOfStockPolicySync(clock.currentInstant())
                            if (settings.get(brandToken, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918)) {
                                outOfStockPolicyPushJobs.add(
                                    FaireProductPushAllOutOfStockPoliciesJob(brandLinkToken = dbBrandLink.token),
                                )
                            }
                        } else {
                            dbBrandLink.disableOutOfStockPolicySync()
                        }
                    }
                    session.update(dbBrandLink)
                }
            }

            if (inventoryPushJobs.isNotEmpty()) jobPublisher.publishInBatch(inventoryPushJobs)
            if (outOfStockPolicyPushJobs.isNotEmpty()) jobPublisher.publishInBatch(outOfStockPolicyPushJobs)
        }
    }

    data class Parameters(
        @Description(
            "Name of the CSV file in the temp engineering S3 bucket. " +
                "Columns: brand_token,option,value where option is UNTRACKED_INVENTORY or " +
                "CONTINUE_SELLING_WHEN_OUT_OF_STOCK and value is true or false",
        )
        val csvFileName: String,
    )
}
