package com.faire.shipments.insurance.easypost

import com.faire.api.ApiException
import com.faire.common.Money
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.bpsToRate
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.retrofit.safeExecute
import com.faire.money.MoneyChanger
import com.faire.money.MoneyUtils
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus
import com.faire.proto.easypost.EasyPostBuyShipmentInsuranceRequest
import com.faire.proto.easypost.EasyPostBuyShipmentInsuranceResponse
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.ShipmentInsurance
import com.faire.proto.shipping.ShipmentInsuranceInfo
import com.faire.proto.shipping.ShipmentInsurancePurchaseAttempt
import com.faire.proto.shipping.api.ShipmentInsuranceRate
import com.faire.shipments.DbShipmentInsurancePurchaseAttempt
import com.faire.shipments.insurance.ShipmentInsuranceApiClient
import com.faire.shipments.insurance.ShipmentInsuranceConstants.EASYPOST_INSURANCE_FEE_BPS
import com.faire.shipments.insurance.ShipmentInsuranceConstants.EASYPOST_INSURANCE_FEE_MINIMUM_AMOUNT_MINOR
import com.faire.shipments.insurance.ShipmentInsuranceConstants.FAIRE_INSURANCE_FEE_BPS
import com.faire.shipments.insurance.ShipmentInsuranceConstants.FAIRE_INSURANCE_FEE_MINIMUM_AMOUNT_MINOR
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource.INSURE_SHIPMENT
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.vendor.easypost.api.EasyPostResponseProcessor
import com.faire.vendor.easypost.service.EasyPostServiceApiSelector
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Class that handles the insurance of shipments through EasyPost
 * (i.e. retrieving the insurance rate and buying the insurance)
 */
@Singleton
class EasyPostShipmentInsuranceApiClient @Inject internal constructor(
    private val easyPostServiceApiSelector: EasyPostServiceApiSelector,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val dbShipmentInsurancePurchaseAttemptFactory: DbShipmentInsurancePurchaseAttempt.Factory,
    private val moneyChanger: MoneyChanger,
    private val easyPostResponseProcessor: EasyPostResponseProcessor,
) : ShipmentInsuranceApiClient {
    override fun getShipmentInsuranceRate(insuredValue: FaireMoney): ShipmentInsuranceRate {
        val insuranceFeeBps = EASYPOST_INSURANCE_FEE_BPS + FAIRE_INSURANCE_FEE_BPS
        val insuranceCostCents = Money.multiply(insuredValue.amountCents!!, insuranceFeeBps.bpsToRate())

        val minimumAmountMinor =
            EASYPOST_INSURANCE_FEE_MINIMUM_AMOUNT_MINOR +
                FAIRE_INSURANCE_FEE_MINIMUM_AMOUNT_MINOR
        if (insuranceCostCents < minimumAmountMinor) {
            return ShipmentInsuranceRate(
                FaireMoney(
                    amountCents = minimumAmountMinor.toLong(),
                    currency = insuredValue.currency,
                ),
            )
        }

        return ShipmentInsuranceRate(
            FaireMoney(
                amountCents = insuranceCostCents,
                currency = insuredValue.currency,
            ),
        )
    }

    override fun buyShipmentInsurance(
        shipmentToken: Token<SHIPMENT>,
        vendorShipmentId: String,
        insuranceAmount: FaireMoney,
        vendorReference: String?,
        userType: EasyPostUserType,
        brandToken: Token<BRAND>?,
    ): ShipmentInsuranceInfo {
        val easyPostBuyShipmentInsuranceResponse: EasyPostBuyShipmentInsuranceResponse?

        try {
            val insuranceAmountInUsdDollars = MoneyUtils.convertCentsToDollars(
                cents = moneyChanger.convert(insuranceAmount, CurrencyUnit.USD).amountCents ?: 0,
            )

            logger.info(
                "EasyPost buyShipmentInsurance request: shipmentId: $vendorShipmentId, amount: $insuranceAmountInUsdDollars",
            )

            easyPostBuyShipmentInsuranceResponse = easyPostServiceApiSelector
                .getForUserType(userType)
                .buyShipmentInsurance(
                    vendorShipmentId,
                    EasyPostBuyShipmentInsuranceRequest(insuranceAmountInUsdDollars),
                )
                .execute()
                .body()
        } catch (e: Exception) {
            logger.error("EasyPost buyShipmentInsurance error: shipmentId: $vendorShipmentId, error: $e")
            createFailedShipmentInsuranceRecord(shipmentToken)
            throw ApiException.serviceUnavailable("Unable to call EasyPost Insurance API")
        }

        if (easyPostBuyShipmentInsuranceResponse?.insurance == null) {
            createFailedShipmentInsuranceRecord(shipmentToken)
            throw ApiException.badRequest("Unable to buy insurance for shipment")
        }

        logger.info(
            "EasyPost buyShipmentInsurance response: shipmentId: $vendorShipmentId, " +
                "responseBody: $easyPostBuyShipmentInsuranceResponse",
        )
        createSuccessfulShipmentInsuranceRecord(shipmentToken)

        return easyPostBuyShipmentInsuranceResponse.toShipmentInsuranceInfo()
    }

    override fun buyShipmentInsuranceSafe(
        shipmentToken: Token<SHIPMENT>,
        vendorShipmentId: String,
        insuranceAmount: FaireMoney,
        vendorReference: String?,
        userType: EasyPostUserType,
        brandToken: Token<BRAND>?,
    ): ShipmentInsuranceInfo? {
        val insuranceAmountInUsdDollars = MoneyUtils.convertCentsToDollars(
            cents = moneyChanger.convert(insuranceAmount, CurrencyUnit.USD).amountCents ?: 0,
        )
        val easyPostBuyShipmentInsuranceResponse = easyPostServiceApiSelector
            .getForUserType(userType)
            .buyShipmentInsurance(
                vendorShipmentId,
                EasyPostBuyShipmentInsuranceRequest(insuranceAmountInUsdDollars),
            )
            .safeExecute()

        return try {
            val easyPostInsuranceResponse = easyPostResponseProcessor.handleEasyPostResponse(
                response = easyPostBuyShipmentInsuranceResponse,
                apiSource = INSURE_SHIPMENT,
            )
            createSuccessfulShipmentInsuranceRecord(shipmentToken)
            easyPostInsuranceResponse.toShipmentInsuranceInfo()
        } catch (e: EasyPostShipmentServiceException) {
            if (e.type != EasyPostShipmentServiceException.Type.SHIPMENT_INSURANCE_ALREADY_PURCHASED) {
                logger.error(e, "Error purchasing insurance for shipment")
                createFailedShipmentInsuranceRecord(shipmentToken)
                return null
            }

            logger.info("Ignoring insurance purchase for $shipmentToken. Insurance already purchased.")

            // assume the package value is still the submitted value, since easypost doesn't provide this with the error
            createSuccessfulShipmentInsuranceRecord(shipmentToken)
            ShipmentInsuranceInfo(
                provider = ShipmentInsurance.Provider.EASY_POST,
                insuredAmount = moneyOf(
                    MoneyUtils.convertDollarsToCents(insuranceAmountInUsdDollars),
                    CurrencyUnit.USD,
                ),
            )
        } catch (e: Exception) {
            logger.error(e, "Unexpected error when purchasing shipment insurance for $shipmentToken")
            createFailedShipmentInsuranceRecord(shipmentToken)
            null
        }
    }

    private fun createFailedShipmentInsuranceRecord(shipmentToken: Token<SHIPMENT>) {
        createDbShipmentInsurancePurchaseAttempt(
            shipmentToken = shipmentToken,
            status = ShipmentInsurancePurchaseAttemptStatus.FAILURE,
        )
    }

    private fun createSuccessfulShipmentInsuranceRecord(shipmentToken: Token<SHIPMENT>) {
        createDbShipmentInsurancePurchaseAttempt(
            shipmentToken = shipmentToken,
            status = ShipmentInsurancePurchaseAttemptStatus.SUCCESS,
        )
    }

    private fun createDbShipmentInsurancePurchaseAttempt(
        shipmentToken: Token<SHIPMENT>,
        status: ShipmentInsurancePurchaseAttemptStatus,
    ): ShipmentInsurancePurchaseAttempt {
        val shipmentInsurancePurchaseAttempt = transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val dbShipmentInsurancePurchaseAttempt = dbShipmentInsurancePurchaseAttemptFactory.create(
                session = session,
                status = status,
                shipment = dbShipment,
            )
            wireAdapter.toWire(dbShipmentInsurancePurchaseAttempt)
        }

        return shipmentInsurancePurchaseAttempt
    }
}

private fun EasyPostBuyShipmentInsuranceResponse.toShipmentInsuranceInfo(): ShipmentInsuranceInfo {
    return ShipmentInsuranceInfo(
        provider = ShipmentInsurance.Provider.EASY_POST,
        insuredAmount = moneyOf(
            MoneyUtils.convertDollarsToCents(insurance!!.toDouble()),
            CurrencyUnit.USD,
        ),
    )
}
