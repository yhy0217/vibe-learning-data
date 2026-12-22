package com.faire.shipments.producers

import com.faire.address.AddressFixtures.ITALY_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.api.isInstanceOf
import com.faire.common.ResourceReader
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostMessage
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.DtfBillingAccount
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting
import com.faire.settings.ShippingShipmentSetting
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.service.ShippingServiceException
import com.faire.shipments.service.toEasyPostParcel
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.vendor.easypost.FakeEasyPostFail
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.tuple
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class CarrierRatesGraphTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var carrierRatesGraph: CarrierRatesGraph

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var upsDapCarrierAccountService: UpsDapCarrierAccountService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    private lateinit var brandToken: Token<BRAND>
    private lateinit var addressToken: Token<ADDRESS>
    private lateinit var validatedAddresses: ValidatedAddresses

    private val brandEmailAddress = "brand@example.com"
    private val userFullName = "Test Brand"

    private val parcels = listOf(
        Parcel(
            dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
            weight = Weight(weightValue = 5.0, weightUnit = MassUnit.OUNCES),
        ),
        Parcel(
            dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
            weight = Weight(weightValue = 10.0, weightUnit = MassUnit.OUNCES),
        ),
    )
    private val easyPostParcels = parcels.map { it.toEasyPostParcel() }

    private val fedExRates = listOf(
        EasyPostRate(
            carrier = "FedEx",
            service = "FEDEX_GROUND",
            rate = "1.0",
            list_rate = "1.0",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "ca_ccaa15255ed84551a67a790f6e6b7e27",
            id = "FEDEX",
        ),
    )

    private val upsRates = listOf(
        EasyPostRate(
            carrier = "UPS",
            service = "Ground",
            rate = "1.0",
            list_rate = "1.0",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "ca_c23efa0f72164bc98dd36da71598e114",
            id = "UPS",
        ),
    )

    private val dhlExpressRates = listOf(
        EasyPostRate(
            carrier = "DHLExpress",
            service = "ExpressWorldwideNonDoc",
            rate = "1.0",
            list_rate = "1.0",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "ca_dhl_usa",
            id = "DHL_EXPRESS",
        ),
    )

    private val upsDapRates = listOf(
        EasyPostRate(
            carrier = "UPSDAPPLATFORM",
            service = "Ground",
            rate = "1.0",
            list_rate = "1.0",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "ups_dap_account_id",
            id = "UPS_DAP",
        ),
    )

    private val orderContext = OrderShippingContext(
        externalReference = "test-ref",
        currency = CurrencyUnit.USD,
        shipperInformation = ShipmentPurchaserInformation(userIdentifier = "test-shipper"),
        receiverInformation = ShipmentReceiverInformation(
            userIdentifier = "test-receiver",
            emailAddress = null,
        ),
    )

    @BeforeEach
    fun setup() {
        brandToken = Token.generate()
        addressToken = Token.generate()
        val fromAddress = USA_ADDRESS.copy(token = addressToken.id)
        validatedAddresses = ValidatedAddresses(
            fromAddress = ExpandedAddress(fromAddress, company = "test", phoneNumber = null, email = null),
            toAddress = ExpandedAddress(ITALY_ADDRESS, company = "test", phoneNumber = null, email = null),
        )

        shippingBrandSeeder.create(token = brandToken)
        shippingAddressSeeder.create(addressToken)

        easyPostServiceApi.clearLastRequests()
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            gson.fromJson(ResourceReader.read("swf/carrier_accounts.json")),
        )
    }

    @Test
    fun `batched DTFS producers request each carrier with its duty payment`() {
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { fedExRates })
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsRates })

        val output = carrierRatesGraph.produces(graphInput())

        assertThat(carrierAndServices(output)).containsExactlyInAnyOrder("FedEx:FEDEX_GROUND", "UPS:Ground")
        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(2)
        assertThat(easyPostServiceApi.pastCreateOrderRequests.map { it.userType })
            .containsOnly(EasyPostUserType.PARENT_USER)
        assertThat(
            easyPostServiceApi.pastCreateOrderRequests.map { request ->
                request.order?.carrierAccounts?.map { account -> account.id } to
                    request.order?.shipments?.firstOrNull()?.options?.duty_payment?.account
            },
        ).containsExactlyInAnyOrder(
            listOf("ca_ccaa15255ed84551a67a790f6e6b7e27") to DtfBillingAccount.FEDEX_US.accountNumber,
            listOf("ca_c23efa0f72164bc98dd36da71598e114") to DtfBillingAccount.UPS_US.accountNumber,
        )
    }

    @Test
    fun `batched DTFS producers skip carriers without a DTFS billing account`() {
        settingsMutator.writeSingleValue(
            ShippingShipmentSetting.DTF_BILLING_ACCOUNTS_BY_DESTINATION,
            DtfBillingAccount.defaultForEveryDestination - DtfBillingAccount.UPS_US.id,
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { fedExRates })

        val output = carrierRatesGraph.produces(graphInput())

        assertThat(carrierAndServices(output)).containsExactly("FedEx:FEDEX_GROUND")
        assertThat(easyPostServiceApi.pastCreateOrderRequests.single().order?.carrierAccounts?.map { it.id })
            .containsExactly("ca_ccaa15255ed84551a67a790f6e6b7e27")
    }

    @Test
    fun `batched DTFS producers skip carriers without a corridor account`() {
        val ukUpsRates = listOf(upsRates.single().copy(carrier_account_id = "ca_fd557e1bcafb4dcaafc7bc6e6f3ad33c"))
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { ukUpsRates })

        val output = carrierRatesGraph.produces(
            graphInput(
                validatedAddresses = ValidatedAddresses(
                    fromAddress = ExpandedAddress(UK_ADDRESS, company = "test", phoneNumber = null, email = null),
                    toAddress = ExpandedAddress(USA_ADDRESS, company = "test", phoneNumber = null, email = null),
                ),
            ),
        )

        assertThat(carrierAndServices(output)).containsExactly("UPS:Ground")
        assertThat(easyPostServiceApi.pastCreateOrderRequests.single().order?.carrierAccounts?.map { it.id })
            .containsExactly("ca_fd557e1bcafb4dcaafc7bc6e6f3ad33c")
    }

    @Test
    fun `batched DTFS producers request DHL Express billed by duty payment account`() {
        writeCarrierAccountsWithDhlExpressUsa()
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { fedExRates })
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsRates })
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { dhlExpressRates })

        val output = carrierRatesGraph.produces(graphInput())

        assertThat(carrierAndServices(output)).containsExactlyInAnyOrder(
            "FedEx:FEDEX_GROUND",
            "UPS:Ground",
            "DHLExpress:ExpressWorldwideNonDoc",
        )
        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(3)
        val dhlExpressOptions = easyPostServiceApi.pastCreateOrderRequests
            .single { request -> request.order?.carrierAccounts?.map { it.id } == listOf("ca_dhl_usa") }
            .order?.shipments?.map { it.options }
        assertThat(dhlExpressOptions?.map { it?.duty_payment_account })
            .containsOnly(DtfBillingAccount.DHL_UK.accountNumber)
        assertThat(dhlExpressOptions?.map { it?.duty_payment }).containsOnlyNulls()
    }

    @Test
    fun `graph prioritizes DTFS over UPS DAP when both are enabled`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609, true)
        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        )
        upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(brandToken, addressToken)

        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { fedExRates + upsRates })
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        val upsDapOutput = carrierRatesGraph.produces(
            graphInput(
                dutiesTaxesAndFeesBilledToFaire = false,
                enableUpsDap = true,
            ),
        )
        assertThat(carrierAndServices(upsDapOutput)).contains("UPSDAPPLATFORM:Ground")
        assertThat(easyPostServiceApi.pastCreateOrderRequests.map { it.userType })
            .contains(EasyPostUserType.CHILD_USER)

        easyPostServiceApi.clearLastRequests()
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { fedExRates })
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsRates })
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        val dtfsOutput = carrierRatesGraph.produces(
            graphInput(
                dutiesTaxesAndFeesBilledToFaire = true,
                enableUpsDap = true,
            ),
        )

        assertThat(carrierAndServices(dtfsOutput)).containsExactlyInAnyOrder(
            "FedEx:FEDEX_GROUND",
            "UPS:Ground",
        )
        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(2)
        assertThat(easyPostServiceApi.pastCreateOrderRequests.map { it.userType })
            .containsOnly(EasyPostUserType.PARENT_USER)
    }

    @Test
    fun `graph merges carrier rates and messages when one producer returns errors`() {
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { fedExRates })
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { listOf() },
            messages = listOf(
                EasyPostMessage(
                    carrier = "UPS",
                    message = "test_message",
                    type = "test_type",
                ),
            ),
        )

        val output = carrierRatesGraph.produces(graphInput())

        with(output.shippingRateResultData.carrierMessages.single()) {
            assertThat(carrierName).isEqualTo("UPS")
            assertThat(message).isEqualTo("test_message")
            assertThat(type).isEqualTo("test_type")
        }

        val carrierAndParcelWeight = output.shippingRateResultData.shippingRatesData
            .mapNotNull { data ->
                val rate = data.second.firstOrNull() ?: return@mapNotNull null
                Pair("${rate.carrierName}:${rate.serviceName}", data.first.weight?.weightValue)
            }
        assertThat(carrierAndParcelWeight).containsExactlyInAnyOrder(
            Pair("FedEx:FEDEX_GROUND", 5.0),
            Pair("FedEx:FEDEX_GROUND", 10.0),
        )
        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(2)
    }

    @Test
    fun `graph throws when any producer receives a vendor error`() {
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { fedExRates })
        easyPostServiceApi.enqueueResponse(
            endpoint = FakeEasyPostServiceApi.Companion.EasyPostEndpoints.CREATE_ORDER,
            response = FakeEasyPostFail(
                status = 400,
                body = """{"error":{"code":"BAD_REQUEST","message":"malformed","errors":[{"field":"test_field","message":"Invalid request"}]}}""",
            ),
        )

        assertThatThrownBy {
            carrierRatesGraph.produces(graphInput())
        }.isInstanceOf<ShippingServiceException>()
            .satisfies { throwable ->
                val exception = throwable as ShippingServiceException
                assertThat(exception.type).isEqualTo(ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE)
            }
    }

    @Test
    fun `graph is injectable and produces domestic rates with DTFS billed to Faire`() {
        val domesticParcels = listOf(
            Parcel(
                dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
                weight = Weight(weightValue = 5.0, weightUnit = MassUnit.OUNCES),
            ),
        )
        val domesticEasyPostParcels = domesticParcels.map { it.toEasyPostParcel() }
        val domesticFedExRates = listOf(
            EasyPostRate(
                carrier = "FEDEX",
                service = "FEDEX_GROUND",
                rate = "10.0",
                list_rate = "10.0",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "ca_ccaa15255ed84551a67a790f6e6b7e27",
                id = "FEDEX_RATE",
            ),
        )
        val domesticUpsRates = listOf(
            EasyPostRate(
                carrier = "UPS",
                service = "Ground",
                rate = "12.0",
                list_rate = "12.0",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "ca_c23efa0f72164bc98dd36da71598e114",
                id = "UPS_RATE",
            ),
        )

        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = domesticEasyPostParcels.associateWith { domesticFedExRates },
        )
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = domesticEasyPostParcels.associateWith { domesticUpsRates },
        )

        val fromAddress = ExpandedAddress(
            address = USA_ADDRESS.copy(token = addressToken.id),
            company = "Test",
            email = null,
            phoneNumber = null,
        )
        val toAddress = ExpandedAddress(
            address = USA_ADDRESS,
            company = "Test",
            email = null,
            phoneNumber = null,
        )
        val output = carrierRatesGraph.produces(
            CarrierRatesGraph.Input(
                validatedAddresses = ValidatedAddresses(fromAddress = fromAddress, toAddress = toAddress),
                customsItemData = listOf(),
                parcels = domesticParcels,
                brandCurrency = CurrencyUnit.USD,
                invoiceNumber = null,
                shippingPreferences = ShippingPreferences(),
                containsAlcohol = false,
                brandToken = brandToken,
                brandContactEmail = brandEmailAddress,
                brandContactName = userFullName,
                orderContext = orderContext,
                dutiesTaxesAndFeesBilledToFaire = true,
                enableUpsDap = false,
            ),
        )
        val shippingRates = output.shippingRateResultData.shippingRatesData.flatMap { it.second }

        assertThat(output.shippingRateResultData.shippingRatesData).hasSize(2)
        assertThat(shippingRates).hasSize(2)
        assertThat(shippingRates)
            .extracting(
                ShippingRateResultData.ShippingRateData::carrierName,
                ShippingRateResultData.ShippingRateData::serviceName,
                ShippingRateResultData.ShippingRateData::carrierAccountId,
            )
            .containsExactlyInAnyOrder(
                tuple("FEDEX", "FEDEX_GROUND", "ca_ccaa15255ed84551a67a790f6e6b7e27"),
                tuple("UPS", "Ground", "ca_c23efa0f72164bc98dd36da71598e114"),
            )
        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(2)
    }

    private fun carrierAndServices(output: CarrierRatesGraph.Output): List<String> {
        return output.shippingRateResultData.shippingRatesData
            .asSequence()
            .flatMap { it.second.asSequence() }
            .map { "${it.carrierName}:${it.serviceName}" }
            .distinct()
            .toList()
    }

    private fun writeCarrierAccountsWithDhlExpressUsa() {
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            gson.fromJson<List<ShipWithFaireCarrierAccount>>(ResourceReader.read("swf/carrier_accounts.json")) +
                ShipWithFaireCarrierAccount(
                    vendorCarrierAccountId = "ca_dhl_usa",
                    vendor = ShippingApiVendor.EASYPOST,
                    carrier = "DHLExpress",
                    supportsDomesticShipments = false,
                    supportsCrossBorderShipments = true,
                    allowedFromCountries = listOf(ISO3166Alpha3.USA),
                    availableServices = listOf("ExpressWorldwideNonDoc"),
                    signatureVerificationCost = null,
                    presetParcels = listOf(),
                    description = "DHL USA",
                ),
        )
    }

    private fun graphInput(
        dutiesTaxesAndFeesBilledToFaire: Boolean = true,
        enableUpsDap: Boolean = false,
        validatedAddresses: ValidatedAddresses = this.validatedAddresses,
    ): CarrierRatesGraph.Input {
        return CarrierRatesGraph.Input(
            validatedAddresses = validatedAddresses,
            customsItemData = listOf(),
            parcels = parcels,
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = null,
            shippingPreferences = ShippingPreferences(),
            containsAlcohol = false,
            brandToken = brandToken,
            brandContactEmail = brandEmailAddress,
            brandContactName = userFullName,
            orderContext = orderContext,
            dutiesTaxesAndFeesBilledToFaire = dutiesTaxesAndFeesBilledToFaire,
            enableUpsDap = enableUpsDap,
        )
    }
}
