package com.faire.catalogs.inventory.endpoint

import com.faire.api.ApiException.Companion.conflict
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.actions.definitions.inventory.UpdateOptionInventoriesMigratingAction
import com.faire.catalogs.inventory.api.InventoryProductOptionReferenceFetcher
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.inventory.jobs.BulkOnHandInventoryUpdateJob
import com.faire.catalogs.inventory.service.BulkOnHandUpdateChunker
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BULK_ON_HAND_INVENTORY_UPDATE_BACKGROUND_ROW_THRESHOLD
import com.faire.catalogs.proto.inventory.CatalogsMigratingInventoryApiRPCServiceUpdateOptionInventoriesBlockingServer
import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.ProductOwnershipChecker
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.UpdateOptionInventoriesRequest
import com.faire.proto.data.UpdateOptionInventoriesResponse
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.Deadline
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import java.util.concurrent.TimeUnit

private const val BULK_UPDATE_LOCK_DURATION_MILLIS = 4 * 60 * 1000L
private const val BULK_ON_HAND_UPDATE_JOB_CHUNK_SIZE = 500

@Singleton
@TagProductArea(ProductArea.INVENTORY)
@OpenForTesting
internal class UpdateOptionInventoriesAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val productInventoryManager: ProductInventoryManager,
    private val productCreationSourceTracker: ProductCreationSourceTracker,
    private val globalLock: GlobalLock,
    private val settings: Settings,
    private val transactor: Transactor,
    private val productOptionReferenceFetcher: InventoryProductOptionReferenceFetcher,
    private val jobPublisher: JobPublisher,
) : WebAction,
    UpdateOptionInventoriesMigratingAction,
    CatalogsMigratingInventoryApiRPCServiceUpdateOptionInventoriesBlockingServer {
    // TODO This should be @Patch
    @Post("/api/catalogs/product-inventory/update")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @Deadline(3, TimeUnit.MINUTES)
    @LogRequest
    override fun updateOptionInventories(
        @RequestBody request: UpdateOptionInventoriesRequest,
    ): UpdateOptionInventoriesResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.brandToken
            ?: sessionData.editingAsBrandToken
            ?: throw unauthorized()
        val availableUnitsByOptionTokens = request.updatesByToken.entries.associate { (key, value) ->
            key.toToken<PRODUCT_OPTION>() to InventoryQuantity.fromNullableLong(value.newQuantity)
        }
        val onHandUnitsByOptionTokens = request.onHandUpdatesByToken.entries.associate { (key, value) ->
            key.toToken<PRODUCT_OPTION>() to InventoryQuantity.fromNullableLong(value.newQuantity)
        }
        val changeSource = request.changedWith?.let { productCreationSourceTracker.getSourceForCurrentUserWith(it) }

        InventoryQuantityUpdateValidator.requireNotBothAvailableAndOnHandSet(
            availableUnitsByOptionTokens,
            onHandUnitsByOptionTokens,
        )

        if (onHandUnitsByOptionTokens.isNotEmpty()) {
            if (!productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, onHandUnitsByOptionTokens.keys)) {
                throw notFound()
            }

            val lockResult = globalLock.tryRunWithLock(
                lockName = bulkUpdateLockName(brandToken),
                lockDurationMillis = BULK_UPDATE_LOCK_DURATION_MILLIS,
            ) {
                if (shouldSaveInBackground(onHandUnitsByOptionTokens.size)) {
                    publishBulkOnHandUpdateJobs(brandToken, onHandUnitsByOptionTokens, changeSource)
                    return@tryRunWithLock UpdateOptionInventoriesResponse(savingInBackground = true)
                }
                productInventoryManager.updateOnHandInventories(onHandUnitsByOptionTokens, changeSource)
                UpdateOptionInventoriesResponse()
            }
            return when (lockResult) {
                is GlobalLock.RunResult.Executed -> lockResult.result
                is GlobalLock.RunResult.CouldNotLock ->
                    throw conflict("An inventory update is already in progress for this brand")
            }
        } else {
            if (!productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, availableUnitsByOptionTokens.keys)) {
                throw notFound()
            }

            productInventoryManager.updateAvailableInventories(availableUnitsByOptionTokens, changeSource)
        }

        return UpdateOptionInventoriesResponse()
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @Deadline(3, TimeUnit.MINUTES)
    @LogRequest
    override fun UpdateOptionInventories(request: UpdateOptionInventoriesRequest): UpdateOptionInventoriesResponse {
        return updateOptionInventories(request)
    }

    private fun shouldSaveInBackground(onHandRowCount: Int): Boolean {
        return onHandRowCount >= settings.get(BULK_ON_HAND_INVENTORY_UPDATE_BACKGROUND_ROW_THRESHOLD)
    }

    private fun publishBulkOnHandUpdateJobs(
        brandToken: Token<BRAND>,
        onHandUnitsByOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
    ) {
        val optionRefsByToken = transactor.callPrimaryReadOnly { session ->
            productOptionReferenceFetcher.findByTokensAndAssociate(session, onHandUnitsByOptionTokens.keys)
        }
        val chunks = BulkOnHandUpdateChunker.chunk(
            valuesByOptionToken = onHandUnitsByOptionTokens,
            productTokenByOptionToken = optionRefsByToken.mapValues { (_, optionRef) -> optionRef.productToken },
            chunkSize = BULK_ON_HAND_UPDATE_JOB_CHUNK_SIZE,
        )
        jobPublisher.publishInBatch(
            chunks.map { chunk ->
                BulkOnHandInventoryUpdateJob(
                    brandToken = brandToken,
                    onHandUpdates = chunk.map { (optionToken, onHandQuantity) ->
                        BulkOnHandInventoryUpdateJob.OptionOnHandUpdate(
                            optionToken = optionToken,
                            onHandQuantity = onHandQuantity,
                        )
                    },
                    changeSource = changeSource,
                )
            },
        )
    }

    private fun bulkUpdateLockName(brandToken: Token<BRAND>): String {
        return "catalogs-inventory-bulk-update:$brandToken"
    }
}
