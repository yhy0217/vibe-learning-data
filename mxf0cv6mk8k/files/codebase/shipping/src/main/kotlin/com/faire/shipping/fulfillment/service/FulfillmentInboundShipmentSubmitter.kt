package com.faire.shipping.fulfillment.service

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalGetOwningBrandsRequest
import com.faire.catalogs.proto.InternalGetOwningBrandsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.jobs.InboundShipmentSubmitJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentStatusChange
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentValidationIssue.Code
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import java.time.Instant

private const val OWNING_BRANDS_MAX_TOKENS = 1_000
private const val FULFILLMENT_PREFERENCES_MAX_TOKENS = 500
private const val OWNING_BRANDS_MAX_ITEMS = OWNING_BRANDS_MAX_TOKENS / 2
private const val LOGGED_PRODUCT_OPTION_TOKENS_MAX = 20
private val OWNING_BRANDS_TIMEOUT = Duration.ofSeconds(30)
private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentSubmitter @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val fulfillmentInboundShipmentDraftSaver: FulfillmentInboundShipmentDraftSaver,
    private val dbFulfillmentInboundShipmentStatusChangeFactory: DbFulfillmentInboundShipmentStatusChange.Factory,
    private val jobPublisher: JobPublisher,
) {
    fun submit(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        requestedDraft: FulfillmentInboundShipmentDraft,
    ): List<FulfillmentInboundShipmentValidationIssue> {
        FulfillmentInboundShipmentDraftValidator.validate(requestedDraft)
        FulfillmentInboundShipmentSubmitValidator.validateRequest(requestedDraft, clock.currentDateTime())

        val requestedItems = requestedDraft.containers.flatMap { it.items }
        FulfillmentInboundShipmentSubmitValidator.validateOwnership(
            requestedDraft = requestedDraft,
            brandToken = brandToken,
            owningBrandsResponses = findOwningBrands(requestedItems),
        )
        val productOptionTokens = requestedItems.mapToSet { it.productOptionToken }
        val barcodedProductOptionTokens = FulfillmentInboundShipmentSubmitValidator.findBarcodedProductOptionTokens(
            fetchFulfillmentPreferencesByOptionToken(productOptionTokens),
        )
        val vendorInventoryIdByProductOptionToken = findShipbobVendorInventoryIds(productOptionTokens)

        val issues = transactor.callPrimary { session ->
            val savedDraft = fulfillmentInboundShipmentDraftSaver.save(
                session = session,
                brandToken = brandToken,
                inboundShipmentToken = inboundShipmentToken,
                requestedDraft = requestedDraft,
            )
            val draftIssues = FulfillmentInboundShipmentSubmitValidator.findIssues(
                requestedDraft = requestedDraft,
                savedContainerTokens = savedDraft.savedContainerTokens,
                barcodedProductOptionTokens = barcodedProductOptionTokens,
                shipbobMatchedProductOptionTokens = vendorInventoryIdByProductOptionToken.keys,
            )
            if (draftIssues.isEmpty()) {
                queueSubmission(session, brandToken, savedDraft.dbInboundShipment, vendorInventoryIdByProductOptionToken)
            }
            draftIssues
        }
        if (issues.isNotEmpty()) {
            logger.warn(
                message = "Inbound shipment submit found products that aren't ready for ShipBob",
                metadata = mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) + CustomLogDetails.metadata(
                    "inboundShipmentToken" to inboundShipmentToken.id,
                    "missingBarcodeCount" to issues.count { it.code == Code.MISSING_BARCODE },
                    "notSyncedCount" to issues.count { it.code == Code.PRODUCT_NOT_SYNCED },
                    "productOptionTokens" to issues.take(LOGGED_PRODUCT_OPTION_TOKENS_MAX)
                        .joinToString(",") { it.productOptionToken.id },
                ),
            )
        }
        return issues
    }

    private fun queueSubmission(
        session: WriteSession,
        brandToken: Token<BRAND>,
        dbInboundShipment: DbFulfillmentInboundShipment,
        vendorInventoryIdByProductOptionToken: Map<Token<PRODUCT_OPTION>, String>,
    ) {
        val inboundShipmentToken = dbInboundShipment.token
        FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(session, inboundShipmentToken)
            .forEach { dbItem ->
                val productOptionToken = checkNotNull(dbItem.productOptionToken) {
                    "Draft item ${dbItem.token} of inbound shipment $inboundShipmentToken has no product option"
                }
                dbItem.updateVendorInventoryId(vendorInventoryIdByProductOptionToken.getValue(productOptionToken))
                session.update(dbItem)
            }

        val now = clock.currentDateTime()
        dbFulfillmentInboundShipmentStatusChangeFactory.create(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            fromStatus = Status.DRAFT,
            toStatus = Status.SUBMITTED,
            recordedAt = Instant.ofEpochMilli(now.millis),
        )
        dbInboundShipment.markSubmitted(now)
        session.update(dbInboundShipment)
        jobPublisher.publish(InboundShipmentSubmitJob(inboundShipmentToken = inboundShipmentToken, brandToken = brandToken))
    }

    private fun findOwningBrands(
        requestedItems: List<FulfillmentInboundShipmentDraft.Item>,
    ): List<InternalGetOwningBrandsResponse> = requestedItems.asSequence()
        .distinctBy { it.productOptionToken to it.productToken }
        .chunked(OWNING_BRANDS_MAX_ITEMS)
        .map { chunk ->
            catalogsServiceClient.internalGetOwningBrands(
                request = InternalGetOwningBrandsRequest(
                    productTokens = chunk.map { it.productToken.id }.distinct(),
                    optionTokens = chunk.map { it.productOptionToken.id }.distinct(),
                ),
                timeout = OWNING_BRANDS_TIMEOUT,
            )
        }
        .toList()

    private fun fetchFulfillmentPreferencesByOptionToken(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<String, FulfillmentPreferences> = productOptionTokens.asSequence()
        .chunked(FULFILLMENT_PREFERENCES_MAX_TOKENS)
        .flatMap { chunk ->
            catalogsServiceClient.getProductOptionFulfillmentPreferences(
                GetProductFulfillmentPreferencesRequest(productOptionTokens = chunk.map { it.id }),
            ).fulfillmentPreferencesByOptionToken.entries
        }
        .associate { it.toPair() }

    private fun findShipbobVendorInventoryIds(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, String> = transactor.callPrimaryReadOnly { session ->
        FulfillmentProductVendorMatchesQueries.findVendorInventoryIdsByProductOptionTokensAndVendor(
            session = session,
            productOptionTokens = productOptionTokens,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
    }
}
