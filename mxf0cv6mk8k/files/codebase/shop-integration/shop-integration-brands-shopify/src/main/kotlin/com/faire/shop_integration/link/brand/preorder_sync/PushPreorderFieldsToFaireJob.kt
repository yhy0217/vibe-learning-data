package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.shop_integration.faire.brand.catalog.sync.ShopIntegrationCatalogSyncConsts.GET_FAIRE_PRODUCTS_MINIMUM_LIMIT
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncFailureResolver
import com.faire.shop_integration.faire.getProductsForBrandWithCursor
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandLocale
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PREORDERS)

internal data class PushPreorderFieldsToFaireJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val faireProductToken: Token<PRODUCT>,
    @Deprecated("Replaced by preorderOptionTokensToPush. Only read for jobs queued before this deploy; remove in the follow-up.")
    val becamePreorderOptionTokens: Set<Token<PRODUCT_OPTION>> = setOf(),
    val preorderOptionTokensToPush: Set<Token<PRODUCT_OPTION>> = setOf(),
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@OperationalDoc(
    purpose = """
        Sets the preorder fields (orderability type, expected ship date, ship window days and stop-selling date) on the
        given options of a matched Faire product that preorder classification marks as preorders, using the dates read
        from the Shopify product or the brand's default ship window. The options can include ones that are already
        preorders on Faire, whose dates are then replaced with the ones read from Shopify. Published by
        RefreshPosProductPreorderStatusJob. Options whose Shopify product has no usable ship window keep their Faire
        dates, and the product's lifecycle state is never changed. After a successful push, records on each updated
        option's preorder_sync_classified_product_options row that its preorder fields were applied. Options that are
        already preorders on Faire are recorded as applied too, even when there is nothing to push.
    """,
    failureImpact = """
        The options stay available to ship on Faire until the next time they become preorders. Transient catalogs
        failures retry; unsyncable products are skipped. No financial impact.
    """,
)
@TagProductArea(ProductArea.PREORDERS)
@Singleton
internal class PushPreorderFieldsToFaireJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val enabledPreorderSyncSettingFinder: EnabledPreorderSyncSettingFinder,
    private val signalFieldsBuilder: PreorderSignalFieldsBuilder,
    private val preorderFieldsPushResolver: PreorderFieldsPushResolver,
    private val brandProductUpdatesPushService: BrandProductUpdatesPushService,
    private val clock: Clock,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, PushPreorderFieldsToFaireJob>() {
    override fun handleInTokenScope(job: PushPreorderFieldsToFaireJob): JobRun {
        val brandSettings = loadBrandSettings(job)
        val product = catalogsServiceClient.getProductsForBrandWithCursor(
            brandToken = brandSettings.brandToken.id,
            productTokens = setOf(job.faireProductToken.id),
            limit = GET_FAIRE_PRODUCTS_MINIMUM_LIMIT,
        ).products.singleOrNull()
            ?: return JobRun.skip("Faire product ${job.faireProductToken} was not found")

        val decision = preorderFieldsPushResolver.resolve(
            brandToken = brandSettings.brandToken,
            product = product,
            posProductOptionIdsByOptionToken = brandSettings.stillPreorderPosOptionIdsByOptionToken,
            signalFields = brandSettings.signalFields,
            preorderDateSettings = brandSettings.preorderDateSettings,
            brandLocale = brandSettings.brandLocale,
        )
        return when (decision) {
            is PreorderFieldsPushDecision.Skip -> {
                recordApplied(decision.alreadyPreorderOptionTokens)
                logger.info(
                    message = "Not pushing preorder fields to Faire: ${decision.reason}",
                    metadata = mapOf(
                        "brandLinkToken" to job.brandLinkToken,
                        "faireProductToken" to job.faireProductToken,
                    ),
                )
                JobRun.skip(decision.reason)
            }
            is PreorderFieldsPushDecision.Update -> pushUpdate(job, brandSettings.brandToken, decision)
        }
    }

    private fun loadBrandSettings(job: PushPreorderFieldsToFaireJob): BrandPreorderPushSettings {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(
                session = session,
                brandLinkToken = job.brandLinkToken,
            )
            enabledPreorderSyncSettingFinder.findEnabledSetting(session, dbBrandLink)
                ?: throw SkipJobException("Preorder classification is not enabled for brand link ${job.brandLinkToken}")
            val optionTokensToPush = job.preorderOptionTokensToPush.ifEmpty { job.becamePreorderOptionTokens }
            val dbStillPreorderOptions = PreorderSyncClassifiedProductOptionQueries
                .findByFaireProductOptionTokens(session, optionTokensToPush)
                .filter { it.isDetectedPreorder }
            if (dbStillPreorderOptions.isEmpty()) {
                throw SkipJobException(
                    "None of the options are still classified as preorders for product ${job.faireProductToken}",
                )
            }
            val dbPosProduct = dbStillPreorderOptions
                .map { session.load(it.posProductOptionId).product }
                .distinct()
                .singleOrNull()
                ?: throw SkipJobException("The preorder options of product ${job.faireProductToken} span several Shopify products")
            val preorderDateSettings = PreorderDateSettings.read(session, dbBrandLink.id)
                ?: throw SkipJobException("Brand link ${job.brandLinkToken} has no preorder sync settings")
            BrandPreorderPushSettings(
                brandToken = dbBrandLink.faire_brand.token,
                stillPreorderPosOptionIdsByOptionToken = dbStillPreorderOptions
                    .associate { it.faireProductOptionToken to it.posProductOptionId },
                signalFields = signalFieldsBuilder.build(session, dbPosProduct),
                preorderDateSettings = preorderDateSettings,
                brandLocale = ShopifyBrandLocaleResolver.resolve(
                    brandCountryCode = dbBrandLink.faire_brand.shippingAddress?.country_code,
                    shopLocale = dbBrandLink.pos_link.shopLocale,
                ),
            )
        }
    }

    private fun pushUpdate(
        job: PushPreorderFieldsToFaireJob,
        brandToken: Token<BRAND>,
        decision: PreorderFieldsPushDecision.Update,
    ): JobRun {
        val optionUpdateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
            .add(BrandProductOptionUpdate::orderabilityType)
            .add(BrandProductOptionUpdate::expectedShipDate)
            .add(BrandProductOptionUpdate::expectedShipWindowDays)
            .add(BrandProductOptionUpdate::stopSellingAt)
            .build()
        val updateProductResult = brandProductUpdatesPushService.updateProduct(
            faireProductToken = job.faireProductToken,
            updateProductRequest = UpdateProductRequest(
                product = BrandProductUpdate(
                    token = job.faireProductToken.id,
                    brandToken = brandToken.id,
                    options = decision.optionFieldsByOptionToken.map { (optionToken, optionFields) ->
                        BrandProductOptionUpdate(
                            token = optionToken.id,
                            orderabilityType = optionFields.orderabilityType,
                            expectedShipDate = optionFields.expectedShipDate,
                            expectedShipWindowDays = optionFields.expectedShipWindowDays,
                            stopSellingAt = optionFields.stopSellingAt,
                            updateMask = optionUpdateMask,
                        )
                    },
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::options)
                        .build(),
                ),
            ),
            productSyncType = "preorder_fields",
        )
        return when (updateProductResult) {
            is UpdateProductResult.Success -> {
                recordApplied(decision.optionFieldsByOptionToken.keys + decision.alreadyPreorderOptionTokens)
                JobRun.done(updateProductResult.message)
            }
            is UpdateProductResult.TransientFailure -> JobRun.retry(updateProductResult.message)
            is UpdateProductResult.Error -> ContentSyncFailureResolver.resolve(
                faireProductToken = job.faireProductToken,
                error = updateProductResult,
            )
        }
    }

    private fun recordApplied(optionTokens: Set<Token<PRODUCT_OPTION>>) {
        if (optionTokens.isEmpty()) {
            return
        }
        transactor.callPrimary { session ->
            val now = clock.currentInstant()
            PreorderSyncClassifiedProductOptionQueries.findByFaireProductOptionTokens(session, optionTokens)
                .filter { dbClassifiedOption -> dbClassifiedOption.recordApplied(now) }
                .forEach { dbClassifiedOption -> session.update(dbClassifiedOption) }
        }
    }

    private data class BrandPreorderPushSettings(
        val brandToken: Token<BRAND>,
        val stillPreorderPosOptionIdsByOptionToken: Map<Token<PRODUCT_OPTION>, Id<DbPosProductOption>>,
        val signalFields: ProductPreorderSignalFields,
        val preorderDateSettings: PreorderDateSettings,
        val brandLocale: BrandLocale,
    )
}
