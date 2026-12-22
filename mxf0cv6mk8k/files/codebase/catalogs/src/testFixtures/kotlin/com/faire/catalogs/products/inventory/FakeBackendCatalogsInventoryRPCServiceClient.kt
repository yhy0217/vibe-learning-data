package com.faire.catalogs.products.inventory

import com.faire.catalogs.proto.inventory.AdjustInventoryResponse
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationRequest
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationResponse
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsResponse
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsRequest
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsResponse
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsResponse
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsResponse
import com.faire.catalogs.proto.inventory.ResetInventoryResponse
import com.faire.catalogs.proto.inventory.ResetInventoryUnitsRequest
import com.faire.common.grpc.TestGrpcCall
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Lightweight fake for backend-facing inventory reset flows used by integration tests.
 *
 * This client intentionally only implements stateful behavior for
 * [CatalogsInventoryRPCServiceClient.InternalResetAvailableInventoryLevels],
 * [CatalogsInventoryRPCServiceClient.InternalResetOnHandInventoryLevels] and
 * [CatalogsInventoryRPCServiceClient.InternalGetCommittedInventoryLevels].
 *
 * This is a fast fake intended for unit and integration tests that do not need fixture-backed
 * data lookups. It validates request shape and applies in-memory updates, but intentionally does
 * not enforce brand existence or product-option ownership checks. Use
 * `FakeCatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer` when tests
 * need those domain-level validations.
 * Canonical test fake for backend-facing [CatalogsInventoryRPCServiceClient] calls.
 *
 * Consumer services should reuse this fake (directly or via a thin wrapper module) instead of
 * creating service-local inventory RPC fakes. Keeping behavior in one place reduces drift from
 * catalogs-owned semantics as the RPC contract evolves.
 *
 * The two brand-scoped reset RPCs and the committed-units read keep stateful behavior; the rest throw by
 * design so missing parity is explicit.
 *
 * Because this fake uses a shared request validator plus an in-memory store, it is appropriate for
 * fast unit and integration tests that need high-fidelity request validation without full backend
 * service wiring.
 */
@Singleton
class FakeBackendCatalogsInventoryRPCServiceClient @Inject internal constructor(
    private val store: FakeBackendCatalogsInventoryStore,
    private val requestValidator: InternalResetAvailableInventoryLevelsRequestValidator,
    private val onHandRequestValidator: InternalResetOnHandInventoryLevelsRequestValidator,
    private val getCommittedRequestValidator: InternalGetCommittedInventoryLevelsRequestValidator,
) : CatalogsInventoryRPCServiceClient {
    override fun AdjustInventoryUnits(): GrpcCall<AdjustInventoryUnitsRequest, AdjustInventoryResponse> {
        return TestGrpcCall.makeGrpcCall {
            unsupported("CatalogsInventoryRPCServiceClient.AdjustInventoryUnits")
        }
    }

    override fun InternalResetAvailableInventoryLevels(): GrpcCall<
        InternalResetAvailableInventoryLevelsRequest,
        InternalResetAvailableInventoryLevelsResponse,
        > {
        return TestGrpcCall.makeGrpcCall { request ->
            val validatedRequest = requestValidator.validateRequestMetadata(request)

            val inventoryUpdates = validatedRequest.inventoryUpdates.map { update ->
                FakeBackendCatalogsInventoryStore.InventoryUpdate(
                    productOptionToken = update.productOptionToken.id,
                    availableQuantity = update.availableQuantity.getQuantityOrNull(),
                )
            }

            store.getInventoryUpdateException()?.let { throw it }

            store.applyInventoryUpdates(
                updates = inventoryUpdates,
                changeSource = validatedRequest.changeSource,
            )
            InternalResetAvailableInventoryLevelsResponse()
        }
    }

    /**
     * Applies on-hand updates in memory after shape validation.
     *
     * Like [InternalResetAvailableInventoryLevels] above, this deliberately skips the ownership check the real
     * action performs — that is the whole point of this fake being the fast one. The fixture-backed
     * `FakeCatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer` is the one to use when
     * a test needs ownership enforced.
     */
    override fun InternalResetOnHandInventoryLevels(): GrpcCall<
        InternalResetOnHandInventoryLevelsRequest,
        InternalResetOnHandInventoryLevelsResponse,
        > {
        return TestGrpcCall.makeGrpcCall { request ->
            val validatedRequest = onHandRequestValidator.validateRequestMetadata(request)

            val onHandUpdates = validatedRequest.quantities.map { quantity ->
                FakeBackendCatalogsInventoryStore.OnHandInventoryUpdate(
                    productOptionToken = quantity.productOptionToken.id,
                    onHandQuantity = quantity.onHandQuantity?.getQuantityOrNull(),
                )
            }

            store.getInventoryUpdateException()?.let { throw it }

            store.applyOnHandInventoryUpdates(
                updates = onHandUpdates,
                changeSource = validatedRequest.changeSource,
            )
            InternalResetOnHandInventoryLevelsResponse()
        }
    }

    override fun InternalFindOrCreateFaireInventoryLocation(): GrpcCall<
        InternalFindOrCreateFaireInventoryLocationRequest,
        InternalFindOrCreateFaireInventoryLocationResponse,
        > {
        return TestGrpcCall.makeGrpcCall {
            unsupported("CatalogsInventoryRPCServiceClient.InternalFindOrCreateFaireInventoryLocation")
        }
    }

    /**
     * Answers from seeded state, omitting options no committed units were seeded for so that callers see the
     * same "absent means untracked" distinction the real action returns.
     */
    override fun InternalGetCommittedInventoryLevels(): GrpcCall<
        InternalGetCommittedInventoryLevelsRequest,
        InternalGetCommittedInventoryLevelsResponse,
        > {
        return TestGrpcCall.makeGrpcCall { request ->
            val productOptionTokens = getCommittedRequestValidator.validateRequestMetadata(request)

            InternalGetCommittedInventoryLevelsResponse(
                committedUnitsByProductOptionToken = store
                    .getCommittedQuantities(productOptionTokens.map { it.id })
                    .mapValues { (_, committedQuantity) ->
                        InventoryQuantity.Quantity.get(committedQuantity).toProto()
                    },
            )
        }
    }

    override fun InternalGetInventoryLocations(): GrpcCall<
        InternalGetInventoryLocationsRequest,
        InternalGetInventoryLocationsResponse,
        > {
        return TestGrpcCall.makeGrpcCall {
            unsupported("CatalogsInventoryRPCServiceClient.InternalGetInventoryLocations")
        }
    }

    override fun ResetInventoryUnits(): GrpcCall<ResetInventoryUnitsRequest, ResetInventoryResponse> {
        return TestGrpcCall.makeGrpcCall {
            unsupported("CatalogsInventoryRPCServiceClient.ResetInventoryUnits")
        }
    }

    /** Seeds a single product option's available quantity in fake state. */
    fun setAvailableQuantity(
        productOptionToken: String,
        availableQuantity: Long?,
    ) {
        store.setAvailableQuantity(
            productOptionToken = productOptionToken,
            availableQuantity = availableQuantity,
        )
    }

    /** Clears all stored available quantities. */
    fun clearAvailableQuantities() {
        store.clearAvailableQuantities()
    }

    /** Returns whether a quantity has been recorded for the product option token. */
    fun hasAvailableQuantity(productOptionToken: String?): Boolean {
        return store.hasAvailableQuantity(productOptionToken)
    }

    /** Returns the current stored available quantity for the product option token. */
    fun getAvailableQuantity(productOptionToken: String?): Long? {
        return store.getAvailableQuantity(productOptionToken)
    }

    /** Returns a snapshot of all stored available quantities. */
    fun getAllAvailableQuantities(): Map<String, Long?> {
        return store.getAllAvailableQuantities()
    }

    /** Seeds a single product option's on-hand quantity in fake state. */
    fun setOnHandQuantity(
        productOptionToken: String,
        onHandQuantity: Long?,
    ) {
        store.setOnHandQuantity(
            productOptionToken = productOptionToken,
            onHandQuantity = onHandQuantity,
        )
    }

    /** Clears all stored on-hand quantities. */
    fun clearOnHandQuantities() {
        store.clearOnHandQuantities()
    }

    /** Returns whether an on-hand quantity has been recorded for the product option token. */
    fun hasOnHandQuantity(productOptionToken: String?): Boolean {
        return store.hasOnHandQuantity(productOptionToken)
    }

    /** Returns the current stored on-hand quantity for the product option token. */
    fun getOnHandQuantity(productOptionToken: String?): Long? {
        return store.getOnHandQuantity(productOptionToken)
    }

    /** Seeds a single product option's committed quantity in fake state. */
    fun setCommittedQuantity(
        productOptionToken: String,
        committedQuantity: Long,
    ) {
        store.setCommittedQuantity(
            productOptionToken = productOptionToken,
            committedQuantity = committedQuantity,
        )
    }

    /** Clears all stored committed quantities. */
    fun clearCommittedQuantities() {
        store.clearCommittedQuantities()
    }

    /** Configures an exception thrown before processing update requests. */
    fun setInventoryAvailableUpdateException(exception: RuntimeException?) {
        store.setInventoryUpdateException(exception)
    }

    /** Resets the internal counter for update requests. */
    fun resetAvailableInventoryUpdateRequestCount() {
        store.resetUpdateRequestCount()
    }

    /** Returns the number of inventory update requests received. */
    fun getAvailableInventoryUpdateRequestCount(): Int {
        return store.getUpdateRequestCount()
    }

    /** Returns the latest change source seen in inventory update requests. */
    fun getLastInventoryUpdateChangeSource(): ProductCreationSource? {
        return store.getLastInventoryUpdateChangeSource()
    }

    private fun unsupported(methodName: String): Nothing {
        throw UnsupportedOperationException("$methodName is not supported by this fake")
    }

    companion object {
        /** Builds a standalone fake client instance for cross-module parity tests. */
        fun createForTests(
            store: FakeBackendCatalogsInventoryStore = FakeBackendCatalogsInventoryStore.createForTests(),
        ): FakeBackendCatalogsInventoryRPCServiceClient {
            return FakeBackendCatalogsInventoryRPCServiceClient(
                store = store,
                requestValidator = InternalResetAvailableInventoryLevelsRequestValidator(),
                onHandRequestValidator = InternalResetOnHandInventoryLevelsRequestValidator(),
                getCommittedRequestValidator = InternalGetCommittedInventoryLevelsRequestValidator(),
            )
        }
    }
}
