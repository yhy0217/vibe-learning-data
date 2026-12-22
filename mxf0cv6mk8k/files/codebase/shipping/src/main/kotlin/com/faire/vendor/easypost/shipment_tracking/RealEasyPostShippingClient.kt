package com.faire.vendor.easypost.shipment_tracking

import com.faire.UpsDapGhostCarrierChildUser
import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecute
import com.faire.localization.StringTranslator
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCreateEndShipperRequest
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostEndShipper
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostUpdateEndShipperRequest
import com.faire.proto.easypost.EasyPostUserType
import com.faire.settings.EasyPostSetting
import com.faire.settings.Settings
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.UpsDapCarrierAccountBlacklistAddressQueries
import com.faire.shipments.backend_views.MigratingShippingBrandQueries
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource.BUY_ORDER
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource.CREATE_CARRIER_ACCOUNT
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource.CREATE_END_SHIPPER
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource.CREATE_ORDER
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource.REFUND_SHIPMENT
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource.UPDATE_END_SHIPPER
import com.faire.shipments.service.sanitizeSpecialCharacters
import com.faire.shipments.service.stripSupplementaryPlaneCharacters
import com.faire.shipments.ups_dap.UpsDapCarrierAccountRequests
import com.faire.vendor.easypost.api.EasyPostResponseProcessor
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.api.EasyPostShippingClient.Companion.CUSTOM_ITEM_DESCRIPTION_MAX_CHAR_LENGTH
import com.faire.vendor.easypost.api.EasyPostShippingClient.UpsDapCarrierAccountCreationResult
import com.faire.vendor.easypost.api.UpsDapGhostAccountEasyPostServiceApi
import com.faire.vendor.easypost.service.EasyPostServiceApiSelector
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException.Type.UPS_DAP_INVALID_ADDRESS_WITH_CANDIDATES
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException.Type.UPS_DAP_INVALID_OR_AMBIGUOUS_POSTAL_CODE
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_BILLING_ADDRESS
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_CONTACT_NAME
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_PHONE_NUMBER
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class RealEasyPostShippingClient @Inject constructor(
    private val easyPostServiceApiSelector: EasyPostServiceApiSelector,
    @UpsDapGhostCarrierChildUser private val upsDapGhostCarrierServiceApiForChildUser:
    UpsDapGhostAccountEasyPostServiceApi,
    private val easyPostResponseProcessor: EasyPostResponseProcessor,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbUpsDapCarrierAccountBlackListAddressFactory: DbUpsDapCarrierAccountBlackListAddress.Factory,
    private val stringTranslator: StringTranslator,
    private val wireAdapter: WireAdapter,
    private val settings: Settings,
) : EasyPostShippingClient {
    override fun getShipment(userType: EasyPostUserType, shipmentId: String): EasyPostShipment? {
        return easyPostServiceApiSelector
            .getForUserType(userType)
            .getShipment(shipmentId)
            .safeExecute(logErrors = false)
            .success
    }

    override fun createOrder(request: EasyPostCreateOrderRequest, brandToken: Token<BRAND>?): EasyPostOrder {
        // We need to restrict the accounts used to avoid generating rates with our international accounts (i.e FedEx UK)
        val sanitizedOrder = request.order!!
            .maybeFixCustomsInfo()
            .sanitize()
            .copy(reference = request.reference)
            .optimizeParcelDimensions()

        val orderHasCarriers = sanitizedOrder.carrierAccounts.isNotEmpty()
        val orderWithAccounts = if (orderHasCarriers) {
            sanitizedOrder
        } else {
            getOrderWithCarrierAccounts(sanitizedOrder)
        }

        val requestWithFixedCustomsAndAccounts = request.copy(order = orderWithAccounts)
        return createAndHandleEasyPostOrder(requestWithFixedCustomsAndAccounts)
    }

    override fun buyOrder(
        easyPostOrderId: String,
        service: String,
        carrier: String,
        userType: EasyPostUserType,
        brandToken: Token<BRAND>?,
    ): EasyPostOrder {
        val buyOrderResponse = easyPostServiceApiSelector
            .getForUserTypeWithHigherTimeout(userType)
            .buyOrder(easyPostOrderId, carrier, service)
            .safeExecute(logErrors = false)
        return easyPostResponseProcessor.handleEasyPostResponse(buyOrderResponse, BUY_ORDER)
    }

    override fun buyOrder(
        order: EasyPostOrder,
        service: String,
        carrier: ShipmentCarrier,
        brandToken: Token<BRAND>?,
    ): EasyPostOrder {
        val buyOrderResponse = getParentUserServiceApiWithHigherTimeout()
            .buyOrder(order.id!!, carrier.easyPostName, service)
            .safeExecute(logErrors = false)
        return easyPostResponseProcessor.handleEasyPostResponse(buyOrderResponse, BUY_ORDER)
    }

    override fun createEndShipper(request: EasyPostCreateEndShipperRequest, userToken: String): EasyPostEndShipper {
        val retrofitResult = getParentUserServiceApi().createEndShipper(request).safeExecute()
        val easyPostEndShipperResponse = easyPostResponseProcessor.handleEasyPostResponse(
            response = retrofitResult,
            apiSource = CREATE_END_SHIPPER,
        )
        return EasyPostEndShipper(
            endShipperId = easyPostEndShipperResponse.id,
            userToken = userToken,
        )
    }

    override fun updateEndShipper(
        request: EasyPostUpdateEndShipperRequest,
        userToken: String,
        endShipperId: String,
    ): EasyPostEndShipper {
        val retrofitResult = getParentUserServiceApi().updateEndShipper(endShipperId, request).safeExecute()
        val easyPostEndShipperResponse = easyPostResponseProcessor.handleEasyPostResponse(
            response = retrofitResult,
            apiSource = UPDATE_END_SHIPPER,
        )
        return EasyPostEndShipper(
            endShipperId = easyPostEndShipperResponse.id,
            userToken = userToken,
        )
    }

    override fun refundShipment(userType: EasyPostUserType, shipmentId: String): EasyPostShipment {
        val refundShipmentResponse = easyPostServiceApiSelector
            .getForUserType(userType)
            .refundShipment(shipmentId)
            .safeExecute(logErrors = false)
        return easyPostResponseProcessor.handleEasyPostResponse(refundShipmentResponse, REFUND_SHIPMENT)
    }

    override fun createUpsDapCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
        brandEmailAddress: String?,
        userFullName: String?,
    ): UpsDapCarrierAccountCreationResult {
        val isBlacklisted = transactor.callReplicaReadOnly { session ->
            UpsDapCarrierAccountBlacklistAddressQueries.existsByBrandTokenAndAddressToken(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
            )
        }

        if (isBlacklisted) {
            logger.info(
                message = "Attempted to create UPS DAP carrier account with blacklisted address",
                metadata = mapOf(
                    "metadata" to mapOf(
                        "brandToken" to brandToken.id,
                        "addressToken" to addressToken.id,
                    ),
                ),
            )

            return UpsDapCarrierAccountCreationResult(
                errorMessage = stringTranslator.get("EasyPostShipmentServiceException.UPS_DAP_INVALID_ADDRESS"),
            )
        }

        val (brand, address) = transactor.callReplicaReadOnly { session ->
            val dbBrand = MigratingShippingBrandQueries.findByToken(session, brandToken)
            val dbAddress = ShippingAddressQueries.findByToken(session, addressToken)
            Pair(dbBrand, wireAdapter.toWire(dbAddress))
        }

        val carrierAccountResponse = try {
            val request = UpsDapCarrierAccountRequests.build(
                address = address,
                companyName = brand.name,
                contactName = userFullName,
                email = brandEmailAddress,
            )
            logger.info(
                "Creating UPS DAP carrier account for $brandToken with address: $addressToken",
            )

            val createAccountResponse = upsDapGhostCarrierServiceApiForChildUser
                .createUpsDapCarrierAccount(request)
                .safeExecute(logErrors = false)

            if (createAccountResponse.isSuccess() && createAccountResponse.success == null) {
                logger.warn("EasyPost returned an empty UPS DAP carrier account response for $brandToken and $addressToken")
                return UpsDapCarrierAccountCreationResult()
            }

            easyPostResponseProcessor.handleEasyPostResponse(
                response = createAccountResponse,
                apiSource = CREATE_CARRIER_ACCOUNT,
            )
        } catch (e: EasyPostShipmentServiceException) {
            logger.warn(e, "Error creating UPS DAP carrier account for $brandToken and $addressToken")
            return maybeBlacklistAddressFromUpsDapCarrierAccountCreation(e, brandToken, addressToken)
        } catch (e: ApiException) {
            logger.warn(
                e,
                message = "Unexpected error occurred when creating UPS DAP carrier account for $brandToken and $addressToken",
            )
            return UpsDapCarrierAccountCreationResult()
        }

        val carrierAccountId = UpsDapCarrierAccountRequests.validCarrierAccountId(carrierAccountResponse)
        if (carrierAccountId == null) {
            logger.warn(
                "EasyPost returned no valid UPS DAP carrier account for $brandToken and $addressToken " +
                    "(type=${carrierAccountResponse.type})",
            )
            return UpsDapCarrierAccountCreationResult()
        }

        logger.info(
            message = "Created UPS DAP platform carrier account via EasyPost",
            metadata = mapOf(
                "brandToken" to brandToken.id,
                "addressToken" to addressToken.id,
                "carrierAccountId" to carrierAccountId,
            ),
        )

        return UpsDapCarrierAccountCreationResult(
            carrierAccountId = carrierAccountId,
            accountNumber = carrierAccountResponse.credentials?.account_number,
        )
    }

    override fun getUpsDapCarrierAccountNumber(carrierAccountId: String): String? {
        return upsDapGhostCarrierServiceApiForChildUser
            .getCarrierAccount(carrierAccountId)
            .safeExecute(logErrors = false)
            .success
            ?.credentials
            ?.account_number
    }

    private fun createAndHandleEasyPostOrder(
        request: EasyPostCreateOrderRequest,
    ): EasyPostOrder {
        val createOrderResponse = easyPostServiceApiSelector
            .getForUserType(request.userType)
            .createOrder(request)
            .safeExecute(logErrors = false)
        return easyPostResponseProcessor.handleEasyPostResponse(createOrderResponse, CREATE_ORDER)
    }

    private fun getOrderWithCarrierAccounts(
        order: EasyPostOrder,
    ): EasyPostOrder {
        val originAddress = if (order.isReturn == true) {
            order.toAddress
        } else {
            order.fromAddress
        }
        val originCountry = Country.fromIsoCode(originAddress!!.country) ?: Country.USA
        val defaultCarrierAccounts = settings.get(
            identifier = originCountry,
            setting = EasyPostSetting.EASYPOST_CARRIER_ACCOUNTS_V2,
        )

        return order.copy(carrierAccounts = defaultCarrierAccounts)
    }

    private fun getParentUserServiceApi(): EasyPostServiceApi {
        return easyPostServiceApiSelector.getForUserType(EasyPostUserType.PARENT_USER)
    }

    private fun getParentUserServiceApiWithHigherTimeout(): EasyPostServiceApi {
        return easyPostServiceApiSelector.getForUserTypeWithHigherTimeout(EasyPostUserType.PARENT_USER)
    }

    private fun maybeBlacklistAddressFromUpsDapCarrierAccountCreation(
        exception: EasyPostShipmentServiceException,
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): UpsDapCarrierAccountCreationResult {
        val blacklistExceptions = setOf(
            UPS_DAP_MISSING_OR_INVALID_BILLING_ADDRESS,
            UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS,
            UPS_DAP_MISSING_OR_INVALID_CONTACT_NAME,
            UPS_DAP_INVALID_OR_AMBIGUOUS_POSTAL_CODE,
            UPS_DAP_INVALID_ADDRESS_WITH_CANDIDATES,
            UPS_DAP_MISSING_PHONE_NUMBER,
        )
        if (exception.type in blacklistExceptions) {
            val lastFailureMessage = (exception.debugMessage ?: exception.type.name)
                .take(DbUpsDapCarrierAccountBlackListAddress.MAX_LAST_FAILURE_MESSAGE_LENGTH)
            transactor.callPrimary { session ->
                val isBlacklisted = UpsDapCarrierAccountBlacklistAddressQueries.existsByBrandTokenAndAddressToken(
                    session = session,
                    brandToken = brandToken,
                    addressToken = addressToken,
                )
                if (!isBlacklisted) {
                    logger.info(
                        message = "Blacklisting address for UPS DAP carrier account creation failure",
                        metadata = mapOf(
                            "metadata" to mapOf(
                                "brandToken" to brandToken.id,
                                "addressToken" to addressToken.id,
                                "failureReason" to exception.type.name,
                            ),
                        ),
                    )
                    dbUpsDapCarrierAccountBlackListAddressFactory.create(
                        session = session,
                        brandToken = brandToken,
                        addressToken = addressToken,
                        failureReason = exception.type,
                        lastFailureMessage = lastFailureMessage,
                    )
                }
            }

            return UpsDapCarrierAccountCreationResult(
                errorMessage = stringTranslator.get("EasyPostShipmentServiceException.UPS_DAP_INVALID_ADDRESS"),
            )
        }

        return UpsDapCarrierAccountCreationResult()
    }
}

private fun EasyPostOrder.optimizeParcelDimensions(): EasyPostOrder {
    return copy(
        shipments = shipments.map { shipment ->
            val parcel = shipment.parcel ?: return@map shipment
            shipment.copy(parcel = parcel.withLongestDimensionAsLength())
        },
    )
}

private fun EasyPostParcel.withLongestDimensionAsLength(): EasyPostParcel {
    val parcelLength = length ?: return this
    val parcelWidth = width ?: return this
    val parcelHeight = height ?: return this

    if (parcelLength >= parcelWidth && parcelLength >= parcelHeight) {
        return this
    }

    val sortedDimensions = listOf(parcelLength, parcelWidth, parcelHeight).sortedDescending()
    return copy(
        length = sortedDimensions[0],
        width = sortedDimensions[1],
        height = sortedDimensions[2],
    )
}

private fun EasyPostOrder.maybeFixCustomsInfo(): EasyPostOrder {
    if (
        fromAddress!!.country == toAddress!!.country
        || shipments.size == 1
        || shipments.all { it.customs_info == null }
    ) {
        return this
    }

    // EasyPost doesn't seem to handle customs_items correctly when using multiple shipments: sharing one
    // CustomsInfo object across Shipments leads to duplicated customs items on the commercial invoice.  As a
    // kludge-y work around, all Shipments after the first in an Order get no customs_items.
    val customsInfo = shipments.first { it.customs_info != null }.customs_info!!
    val itemlessCustomsInfo = customsInfo.copy(customs_items = listOf())

    return copy(
        shipments = shipments.mapIndexed { i, shipment ->
            shipment.copy(customs_info = if (i == 0) customsInfo else itemlessCustomsInfo)
        },
    )
}

private fun EasyPostOrder.sanitize(): EasyPostOrder {
    return this.copy(
        shipments = this.shipments.map { shipment -> shipment.sanitize() },
        fromAddress = this.fromAddress!!.sanitize(),
        toAddress = this.toAddress!!.sanitize(),
    )
}

private fun EasyPostAddress.sanitize(): EasyPostAddress {
    // sanitize the address to strip out problematic characters such as emojis
    return this.copy(
        name = this.name?.let { stripSupplementaryPlaneCharacters(it) },
        company = this.company?.let { stripSupplementaryPlaneCharacters(it) },
    )
}

private fun EasyPostShipment.sanitize(): EasyPostShipment {
    return if (this.customs_info == null) {
        this
    } else {
        this.copy(customs_info = this.customs_info!!.sanitize())
    }
}

private fun EasyPostCustomsInfo.sanitize(): EasyPostCustomsInfo {
    return this.copy(
        customs_items = this.customs_items.map { customs_item ->
            customs_item.copy(
                description = customs_item.description!!
                    .sanitizeSpecialCharacters()
                    .take(CUSTOM_ITEM_DESCRIPTION_MAX_CHAR_LENGTH), // EasyPost allows a max length of 250 characters
            )
        },
    )
}
