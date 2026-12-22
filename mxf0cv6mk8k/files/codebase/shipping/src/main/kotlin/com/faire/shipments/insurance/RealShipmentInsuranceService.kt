package com.faire.shipments.insurance

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.mapToSet
import com.faire.common.toCurrencyUnit
import com.faire.core.cache.WireAdapter
import com.faire.core.money.currencyUnit
import com.faire.core.money.sumOrZeroOf
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_DISMISSED_GLOBAL_INSURANCE_OPT_IN_BANNER
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.ShipmentInsurance
import com.faire.proto.shipping.ShipmentInsuranceInfo
import com.faire.proto.shipping.api.ShipmentInsuranceRate
import com.faire.shipments.DbShipmentInsurance
import com.faire.shipments.ShipmentInsuranceQueries
import com.faire.shipments.brand_orders.ShipmentServiceException
import com.faire.shipments.brand_orders.ShipmentServiceException.Type.NON_UNIQUE_VENDOR_REFERENCE
import com.faire.shipments.insurance.easypost.EasyPostShipmentInsuranceApiClient
import com.faire.shipments.insurance.executors.ForShipmentInsurancePurchasing
import com.faire.shipments.shipping_profile.BrandShippingPreferenceReader
import com.faire.shipments.shipping_profile.ShippingBrandMilestoneService
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService

private const val GLOBAL_INSURANCE_OPT_IN_BANNER_VIEW_LIMIT = 3

/**
 * Service class that handles the insurance of shipments
 * (i.e. retrieving the insurance rate and buying the insurance)
 */
@Singleton
class RealShipmentInsuranceService @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val easyPostShipmentInsuranceApi: EasyPostShipmentInsuranceApiClient,
    private val dbShipmentInsuranceFactory: DbShipmentInsurance.Factory,
    private val shippingBrandMilestoneService: ShippingBrandMilestoneService,
    private val brandShippingPreferenceReader: BrandShippingPreferenceReader,
    @ForShipmentInsurancePurchasing private val executor: ExecutorService,
) : ShipmentInsuranceService {

    override fun getShipmentInsuranceRate(
        grossBrandTotal: FaireMoney,
        packageValueByVendorReference: Map<String, FaireMoney>,
    ): ShipmentInsuranceRate {
        val packageValues = if (packageValueByVendorReference.isEmpty()) {
            listOf(grossBrandTotal)
        } else {
            packageValueByVendorReference.values.toList()
        }

        return ShipmentInsuranceRate(
            insuranceCost = packageValues
                .map { packageValue ->
                    easyPostShipmentInsuranceApi.getShipmentInsuranceRate(packageValue).insuranceCost!!
                }
                .sumOrZeroOf(grossBrandTotal.currencyUnit()),
        )
    }

    override fun buyShipmentInsurance(
        shipmentTokens: List<Token<SHIPMENT>>,
        packageValueByVendorReference: Map<String, FaireMoney>,
        userType: EasyPostUserType,
    ): List<ShipmentInsurance> {
        val packageInsuranceResults: MutableList<ShipmentInsurance> = mutableListOf()

        // update shipment values and fetch data for insurance purchase
        val easyPostShipmentValues = transactor.callPrimary { session ->
            val dbShipments = ShippingShipmentQueries.findAllByTokens(session, shipmentTokens)

            validatePackageValueUpdatesForShipments(
                session = session,
                dbShipments = dbShipments,
                packageValueByVendorReference = packageValueByVendorReference,
            )

            val updatingShipmentInsuranceData: MutableList<ShipmentInsurancePurchaseData> = mutableListOf()
            for ((vendorReference, packageValue) in packageValueByVendorReference) {
                val dbShipment = dbShipments.singleOrNull { it.vendorReference == vendorReference }
                    ?: throw ShipmentServiceException(
                        type = NON_UNIQUE_VENDOR_REFERENCE,
                        debugMessage = "Active shipments have non-unique vendor identifiers. Please inspect order shipments.",
                    )

                val existingInsurance = ShipmentInsuranceQueries.singleOrNullByShipmentToken(session, dbShipment.token)
                if (existingInsurance != null) {
                    packageInsuranceResults.add(wireAdapter.toWire(existingInsurance))
                    continue
                }

                val shipmentInsuranceData = updateShipmentGoodsValueForInsurance(
                    session = session,
                    dbShipment = dbShipment,
                    valueOfGoods = packageValue,
                )
                updatingShipmentInsuranceData.add(shipmentInsuranceData)
            }

            updatingShipmentInsuranceData
        }

        // buy insurance from EasyPost
        val insuranceResults = easyPostShipmentValues.associateWith { shipmentInsuranceData ->
            executor.submit(
                Callable {
                    easyPostShipmentInsuranceApi.buyShipmentInsuranceSafe(
                        shipmentToken = shipmentInsuranceData.shipmentToken,
                        vendorShipmentId = shipmentInsuranceData.easyPostShipmentId,
                        insuranceAmount = shipmentInsuranceData.packageGoodsValue,
                        vendorReference = shipmentInsuranceData.shipmentVendorReference,
                        userType = userType,
                        brandToken = shipmentInsuranceData.brandToken,
                    )
                },
            )
        }.mapValues { (_, callable) -> callable.get() }

        // store new insurance results in DB
        val shipmentInsurance = transactor.callPrimary { session ->
            insuranceResults.map { (shipmentInsuranceData, buyShipmentInsuranceResponse) ->
                val shipmentInsuranceRate = easyPostShipmentInsuranceApi.getShipmentInsuranceRate(
                    insuredValue = shipmentInsuranceData.packageGoodsValue,
                )
                buyShipmentInsuranceResponse?.let { insuranceResponse ->
                    storeShipmentInsuranceResult(
                        session = session,
                        shipmentToken = shipmentInsuranceData.shipmentToken,
                        buyShipmentInsuranceInfo = insuranceResponse,
                        shipmentInsuranceCost = shipmentInsuranceRate.insuranceCost!!,
                    )
                } ?: ShipmentInsurance(
                    shipmentVendorReference = shipmentInsuranceData.shipmentVendorReference,
                    provider = ShipmentInsurance.Provider.EASY_POST,
                    status = ShipmentInsurance.Status.FAILED,
                )
            }
        }
        packageInsuranceResults.addAll(shipmentInsurance)

        return packageInsuranceResults
    }

    override fun shouldShowGlobalInsuranceOptInBanner(brandToken: Token<BRAND>): Boolean {
        val dismissedMilestoneCount = shippingBrandMilestoneService.getBrandMilestone(
            brandToken = brandToken,
            milestone = BRAND_DISMISSED_GLOBAL_INSURANCE_OPT_IN_BANNER,
        ) ?: 0

        val seenMilestoneCount = shippingBrandMilestoneService.getBrandMilestone(
            brandToken = brandToken,
            milestone = BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER,
        ) ?: 0

        val enabledShippingInsurance = isShippingInsuranceEnabledForBrand(brandToken)

        return (
            !enabledShippingInsurance && dismissedMilestoneCount == 0L
                && seenMilestoneCount < GLOBAL_INSURANCE_OPT_IN_BANNER_VIEW_LIMIT
            )
    }

    private fun storeShipmentInsuranceResult(
        session: WriteSession,
        shipmentToken: Token<SHIPMENT>,
        buyShipmentInsuranceInfo: ShipmentInsuranceInfo,
        shipmentInsuranceCost: FaireMoney,
    ): ShipmentInsurance {
        val dbShipmentInsurance = ShipmentInsuranceQueries.singleOrNullByShipmentToken(session, shipmentToken)
            ?: dbShipmentInsuranceFactory.create(
                session = session,
                status = ShipmentInsurance.Status.ACTIVE,
                provider = checkNotNull(buyShipmentInsuranceInfo.provider),
                costMinor = checkNotNull(shipmentInsuranceCost.amountCents),
                costCurrency = checkNotNull(checkNotNull(shipmentInsuranceCost.currency).toCurrencyUnit()),
                shipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
            )

        return wireAdapter.toWire(dbShipmentInsurance)
    }

    private fun validatePackageValueUpdatesForShipments(
        session: ReadSession,
        dbShipments: List<DbShippingShipment>,
        packageValueByVendorReference: Map<String, FaireMoney>,
    ) {
        val missingShippingReferences = packageValueByVendorReference.keys - dbShipments.mapToSet { it.vendorReference }
        requireRequest(missingShippingReferences.isEmpty()) {
            "Could not find shipment references: ${missingShippingReferences.joinToString()}"
        }

        val brandCurrency = dbShipments.first().brandCurrency
        requireRequest(packageValueByVendorReference.all { it.value.currencyUnit() == brandCurrency }) {
            "Package value currency must match brand's currency"
        }
        val allPackageValueAmounts = packageValueByVendorReference.values.map { value ->
            val amountCents = value.amountCents
            requireRequestNotNull(amountCents) { "Package value must have an amount" }
        }
        requireRequest(allPackageValueAmounts.all { it > 0L }) { "Package value must be greater than 0 for all packages" }
    }

    private fun updateShipmentGoodsValueForInsurance(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        valueOfGoods: FaireMoney,
    ): ShipmentInsurancePurchaseData {
        dbShipment.valueOfGoods = valueOfGoods
        session.update(dbShipment)

        val easyPostShipmentId = dbShipment.easyPostShipmentId
            ?: throw badRequest("No EasyPost shipment ID for shipment ${dbShipment.token}")
        return ShipmentInsurancePurchaseData(
            shipmentToken = dbShipment.token,
            easyPostShipmentId = easyPostShipmentId,
            packageGoodsValue = valueOfGoods,
            shipmentVendorReference = dbShipment.vendorReference,
            brandToken = dbShipment.brandOwnerToken(),
        )
    }

    private fun isShippingInsuranceEnabledForBrand(
        brandToken: Token<BRAND>,
    ): Boolean {
        return brandShippingPreferenceReader.isShippingInsuranceDisabledByDefault(brandToken)
    }

    private class ShipmentInsurancePurchaseData(
        val shipmentToken: Token<SHIPMENT>,
        val easyPostShipmentId: String,
        val packageGoodsValue: FaireMoney,
        val shipmentVendorReference: String?,
        val brandToken: Token<BRAND>?,
    )
}
