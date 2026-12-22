package com.faire.shipping.trackers.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.settings.Settings
import com.faire.shipments.DbShipmentTrackingValidity
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentTrackerDetectionSkipPolicy
import com.faire.shipments.ShipmentTrackingValidityQueries
import com.faire.shipments.factory.ShipmentTrackingVendorResolver
import com.faire.shipments.toShipmentTrackingCarrier
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.proto.CreateOrUpdateShipmentTrackingValidityRpcRequest
import com.faire.shipping.proto.CreateOrUpdateShipmentTrackingValidityRpcRequest.ShipmentTrackingValidityInput
import com.faire.shipping.proto.CreateOrUpdateShipmentTrackingValidityRpcResponse
import com.faire.shipping.proto.CreateOrUpdateShipmentTrackingValidityRpcResponse.ShipmentTrackingValidityResult
import com.faire.shipping.proto.ShippingRPCServiceApisCreateOrUpdateShipmentTrackingValidityBlockingServer
import com.faire.vendor.easypost.api.EasyPostShipmentTrackingApi
import com.faire.vendor.easypost.api.TrackerCreationResult
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShipmentTrackingApi.Companion.UNKNOWN_ERROR_CODE
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import org.jetbrains.annotations.VisibleForTesting

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CreateOrUpdateShipmentTrackingValidityRPCAction @Inject constructor(
    private val easyPostShipmentTrackingApi: EasyPostShipmentTrackingApi,
    private val dbShipmentTrackingValidityFactory: DbShipmentTrackingValidity.Factory,
    private val stagingTrackingCodeOverrideResolver: StagingTrackingCodeOverrideResolver,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val env: Env,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
    private val settings: Settings,
) : WebAction, ShippingRPCServiceApisCreateOrUpdateShipmentTrackingValidityBlockingServer {

    @BackendAccess
    @LogResponse
    @LogRequest
    @EndpointPriority(Priority.CRITICAL)
    override fun CreateOrUpdateShipmentTrackingValidity(
        request: CreateOrUpdateShipmentTrackingValidityRpcRequest,
    ): CreateOrUpdateShipmentTrackingValidityRpcResponse {
        val inputs = request.shipments
        if (inputs.isEmpty()) {
            return CreateOrUpdateShipmentTrackingValidityRpcResponse()
        }

        validateInputs(inputs)

        val validatedInputs = inputs.map { input ->
            val carrier = input.brandProvidedCarrier?.let { ShipmentCarrier.fromClientString(it) }
            ValidatedInput(
                shipmentToken = input.shipmentToken!!.toToken(),
                trackingCode = input.trackingCode!!,
                brandProvidedCarrier = input.brandProvidedCarrier,
                carrier = carrier,
                vendor = ShipmentTrackingVendorResolver.resolveVendor(carrier),
            )
        }

        val easyPostInputs = validatedInputs
            .filter { it.vendor == ShipmentTrackingVendor.EASY_POST }
            .mapIndexed { index, input -> IndexedValue(index, input) }
        val reusedResults = findReusableResults(easyPostInputs)
        val newResults = easyPostInputs
            .asSequence()
            .filter { it.index !in reusedResults }
            .chunked(VALIDATIONS_PER_CHUNK)
            .flatMap { chunk -> validateAndSave(chunk) }
            .toMap()

        return CreateOrUpdateShipmentTrackingValidityRpcResponse(
            results = easyPostInputs.map { (index, _) ->
                val result = reusedResults[index] ?: newResults.getValue(index)
                ShipmentTrackingValidityResult(
                    shipmentToken = result.shipmentToken.toString(),
                    validationResult = result.validationResult,
                )
            },
        )
    }

    private fun findReusableResults(inputs: List<IndexedValue<ValidatedInput>>): Map<Int, TrackerResultWithInput> {
        if (inputs.isEmpty()) return mapOf()

        return shipmentOwnerRouter.mapEachShipmentOwnerBucket(inputs, { it.value.shipmentToken }) { bucket ->
            transactor.callPrimaryReadOnly { session ->
                val savedByShipmentToken = ShipmentTrackingValidityQueries
                    .findByShipmentTokens(session, bucket.map { it.value.shipmentToken })
                    .associateBy { it.shipmentToken }
                bucket.mapNotNull { (index, input) ->
                    val saved = savedByShipmentToken[input.shipmentToken] ?: return@mapNotNull null
                    val canReuse = ShipmentTrackingValidityReusePolicy.canReuse(
                        savedTrackingCode = saved.trackingCode,
                        savedCarrier = saved.carrier,
                        savedResult = saved.validationResult,
                        trackingCode = input.trackingCode,
                        carrier = input.carrier,
                    )
                    if (!canReuse) return@mapNotNull null
                    index to TrackerResultWithInput(
                        shipmentToken = input.shipmentToken,
                        trackingCode = saved.trackingCode,
                        carrier = saved.carrier,
                        validationResult = saved.validationResult,
                        vendorErrorCode = saved.vendorErrorCode,
                    )
                }
            }
        }.flatten().toMap()
    }

    private fun validateAndSave(inputs: List<IndexedValue<ValidatedInput>>): List<Pair<Int, TrackerResultWithInput>> {
        val results = mutableListOf<Pair<Int, TrackerResultWithInput>>()
        val failure = runCatching {
            for ((index, input) in inputs) {
                results.add(index to validate(input))
            }
        }.exceptionOrNull()

        val saveFailure = runCatching { save(results.map { it.second }) }.exceptionOrNull()
        if (failure != null) {
            if (saveFailure != null) failure.addSuppressed(saveFailure)
            throw failure
        }
        if (saveFailure != null) throw saveFailure
        return results
    }

    private fun save(results: List<TrackerResultWithInput>) {
        if (results.isEmpty()) return

        shipmentOwnerRouter.forEachShipmentOwnerBucket(results, { it.shipmentToken }) { bucket ->
            transactor.callPrimary { session ->
                for (result in bucket) {
                    dbShipmentTrackingValidityFactory.createOrUpdate(
                        session = session,
                        shipmentToken = result.shipmentToken,
                        trackingCode = result.trackingCode,
                        carrier = result.carrier,
                        validationResult = result.validationResult,
                        vendorErrorCode = result.vendorErrorCode,
                    )
                }
            }
        }
    }

    private fun validate(input: ValidatedInput): TrackerResultWithInput {
        if (env.isStagingOrPrerelease) {
            val stagingOverrideResult = stagingTrackingCodeOverrideResolver.resolve(
                trackingCode = input.trackingCode,
                allowTrackerStateKeywords = !ShipmentTrackerDetectionSkipPolicy.shouldSkipTrackerDetection(
                    settings = settings,
                    brandProvidedCarrier = input.brandProvidedCarrier,
                    provider = null,
                ),
            )
            if (stagingOverrideResult != null) {
                return TrackerResultWithInput(
                    shipmentToken = input.shipmentToken,
                    trackingCode = input.trackingCode,
                    carrier = input.carrier?.toShipmentTrackingCarrier()
                        ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN,
                    validationResult = stagingOverrideResult.validationResult,
                    vendorErrorCode = stagingOverrideResult.vendorErrorCode,
                )
            }
        }

        val trackerResult = easyPostShipmentTrackingApi.createTrackerForValidation(
            trackingCode = input.trackingCode,
            carrier = input.carrier,
            brandProvidedCarrier = input.brandProvidedCarrier,
        )
        val (validationResult, vendorErrorCode, trackingCarrier) = mapResult(trackerResult, input.carrier)
        return TrackerResultWithInput(
            shipmentToken = input.shipmentToken,
            trackingCode = input.trackingCode,
            carrier = trackingCarrier,
            validationResult = validationResult,
            vendorErrorCode = vendorErrorCode,
        )
    }

    private fun validateInputs(inputs: List<ShipmentTrackingValidityInput>) {
        val missingShipmentTokens = inputs.filter { it.shipmentToken.isNullOrBlank() }
        if (missingShipmentTokens.isNotEmpty()) {
            throw badRequest("Missing shipmentToken for ${missingShipmentTokens.size} input(s)")
        }

        val missingTrackingCodes = inputs.filter { it.trackingCode.isNullOrBlank() }
        if (missingTrackingCodes.isNotEmpty()) {
            val shipmentTokens = missingTrackingCodes.map { it.shipmentToken }
            throw badRequest("Missing trackingCode for shipments: $shipmentTokens")
        }
    }

    private data class ValidatedInput(
        val shipmentToken: Token<SHIPMENT>,
        val trackingCode: String,
        val brandProvidedCarrier: String?,
        val carrier: ShipmentCarrier?,
        val vendor: ShipmentTrackingVendor,
    )

    private data class TrackerResultWithInput(
        val shipmentToken: Token<SHIPMENT>,
        val trackingCode: String,
        val carrier: ShipmentTrackingCarrier,
        val validationResult: ShipmentTrackingValidity,
        val vendorErrorCode: String?,
    )

    companion object {
        private const val VALIDATIONS_PER_CHUNK = 8
        private const val UNSUPPORTED_CARRIER_CODE = "TRACKER.UNSUPPORTED_CARRIER"
        private const val CARRIER_CODE_MISMATCH = "TRACKER.CARRIER_CODE_MISMATCH"

        @VisibleForTesting
        internal fun mapResult(
            result: TrackerCreationResult,
            carrier: ShipmentCarrier?,
        ): Triple<ShipmentTrackingValidity, String?, ShipmentTrackingCarrier> {
            return when (result) {
                is TrackerCreationResult.Success -> Triple(
                    ShipmentTrackingValidity.VALID,
                    null,
                    result.tracker.carrier ?: carrier?.toShipmentTrackingCarrier()
                        ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN,
                )
                is TrackerCreationResult.Failure -> {
                    val validationResult = when (result.errorCode) {
                        UNSUPPORTED_CARRIER_CODE -> ShipmentTrackingValidity.UNRECOGNIZED_CARRIER
                        CARRIER_CODE_MISMATCH -> ShipmentTrackingValidity.INVALID_TRACKING_CODE
                        UNKNOWN_ERROR_CODE -> ShipmentTrackingValidity.TRANSIENT_ERROR
                        else -> ShipmentTrackingValidity.OTHER_ERROR
                    }
                    Triple(
                        validationResult,
                        result.errorCode,
                        carrier?.toShipmentTrackingCarrier()
                            ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN,
                    )
                }
            }
        }
    }
}
