package com.faire.shipments.producers

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_NEW_YORK
import com.faire.common.ResourceReader
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.fromJson
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.service.toEasyPostParcel
import com.faire.shipments.ups_dap.CoreShipmentSetting.ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class CarrierRatesGraphUpsDapTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var carrierRatesGraph: CarrierRatesGraph

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var upsDapCarrierAccountService: UpsDapCarrierAccountService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var gson: Gson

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

    private val upsDapRates = listOf(
        EasyPostRate(
            carrier = "UPSDAPPLATFORM",
            service = "Ground",
            rate = "12.0",
            list_rate = "12.0",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "ca_ups_dap",
            id = "UPS_RATE",
        ),
    )

    private val regularUpsRates = listOf(
        EasyPostRate(
            carrier = "UPS",
            service = "Ground",
            rate = "12.0",
            list_rate = "12.0",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "ca_ups_usa",
            id = "UPS_REGULAR_RATE",
        ),
    )

    private val uspsRates = listOf(
        EasyPostRate(
            carrier = "USPS",
            service = "Priority",
            rate = "8.0",
            list_rate = "8.0",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "ca_0241714440764054be8386767a06d01d",
            id = "USPS_RATE",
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
            toAddress = ExpandedAddress(USA_ADDRESS, company = "test", phoneNumber = null, email = null),
        )

        shippingBrandSeeder.create(token = brandToken)
        shippingAddressSeeder.create(addressToken)

        easyPostServiceApi.clearLastRequests()
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)
        settingsMutator.writeSingleValue(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512, false)
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            gson.fromJson(ResourceReader.read("swf/carrier_accounts.json")),
        )
    }

    @Test
    fun `should only run FedEx and UPS producers when enableUpsDap is false`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, false)

        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { fedExRates })
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        val output = carrierRatesGraph.produces(
            upsDapInput(
                dutiesTaxesAndFeesBilledToFaire = true,
                enableUpsDap = false,
            ),
        )

        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(2)
        assertThat(carrierAndServices(output)).containsExactlyInAnyOrder(
            "FEDEX:FEDEX_GROUND",
            "UPSDAPPLATFORM:Ground",
        )
    }

    @Test
    fun `should auto-create UPS DAP account when none exists and enableUpsDap is true`() {
        assertThat(upsDapCarrierAccountService.getCarrierAccount(brandToken, addressToken)).isNull()

        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { fedExRates + uspsRates },
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        val output = carrierRatesGraph.produces(upsDapInput())

        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(2)

        val upsDapAccount = upsDapCarrierAccountService.getCarrierAccount(brandToken, addressToken)!!
        assertThat(upsDapAccount.termsState).isEqualTo(UpsDapTermsState.PENDING)

        assertThat(easyPostServiceApi.pastCreateOrderRequests.map { it.userType }).containsExactlyInAnyOrder(
            EasyPostUserType.PARENT_USER,
            EasyPostUserType.CHILD_USER,
        )

        val childRequest = easyPostServiceApi.pastCreateOrderRequests.single {
            it.userType == EasyPostUserType.CHILD_USER
        }
        assertThat(childRequest.order?.carrierAccounts?.single()?.id).isEqualTo(upsDapAccount.carrierAccountId)

        assertThat(carrierAndServices(output)).containsExactlyInAnyOrder(
            "FEDEX:FEDEX_GROUND",
            "UPSDAPPLATFORM:Ground",
            "USPS:Priority",
        )
    }

    @Test
    fun `should use existing PENDING UPS DAP account ghost id in create-order request`() {
        val existingAccount = upsDapCarrierAccountService.createCarrierAccount(
            brandToken,
            addressToken,
            brandEmailAddress,
            userFullName,
        )
        val ghostCarrierAccountId = existingAccount.carrierAccountId

        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { fedExRates + uspsRates },
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        carrierRatesGraph.produces(upsDapInput())

        val currentAccount = upsDapCarrierAccountService.getCarrierAccount(brandToken, addressToken)!!
        assertThat(currentAccount.carrierAccountId).isEqualTo(ghostCarrierAccountId)
        assertThat(currentAccount.termsState).isEqualTo(UpsDapTermsState.PENDING)

        val upsDapRequest = easyPostServiceApi.pastCreateOrderRequests.single {
            it.userType == EasyPostUserType.CHILD_USER
        }
        assertThat(upsDapRequest.order?.carrierAccounts?.single()?.id).isEqualTo(ghostCarrierAccountId)
    }

    @Test
    fun `should use existing ACCEPTED UPS DAP account ghost id in create-order request`() {
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)
        val acceptedAccount = upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken,
            addressToken,
        )
        val ghostCarrierAccountId = acceptedAccount.carrierAccountId

        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { fedExRates + uspsRates },
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        carrierRatesGraph.produces(upsDapInput())

        val currentAccount = upsDapCarrierAccountService.getCarrierAccount(brandToken, addressToken)!!
        assertThat(currentAccount.carrierAccountId).isEqualTo(ghostCarrierAccountId)
        assertThat(currentAccount.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)

        val upsDapRequest = easyPostServiceApi.pastCreateOrderRequests.single {
            it.userType == EasyPostUserType.CHILD_USER
        }
        assertThat(upsDapRequest.order?.carrierAccounts?.single()?.id).isEqualTo(ghostCarrierAccountId)
    }

    @Test
    fun `should set vendorCarrierAccountId to null when UPS DAP account is DECLINED`() {
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)
        upsDapCarrierAccountService.declineTermsForBrandShippingAddressCarrierAccount(brandToken, addressToken)

        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { fedExRates + uspsRates },
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        val output = carrierRatesGraph.produces(upsDapInput())

        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(1)
        assertThat(
            easyPostServiceApi.pastCreateOrderRequests.firstOrNull {
                it.userType == EasyPostUserType.CHILD_USER
            },
        ).isNull()
        assertThat(carrierAndServices(output)).containsExactlyInAnyOrder(
            "FEDEX:FEDEX_GROUND",
            "USPS:Priority",
        )
    }

    @Test
    fun `should correctly filter carrier accounts across producers`() {
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)

        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { fedExRates + uspsRates },
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        carrierRatesGraph.produces(upsDapInput())

        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(2)

        val parentUserRequests = easyPostServiceApi.pastCreateOrderRequests.filter {
            it.userType == EasyPostUserType.PARENT_USER
        }
        val childUserRequests = easyPostServiceApi.pastCreateOrderRequests.filter {
            it.userType == EasyPostUserType.CHILD_USER
        }
        assertThat(parentUserRequests).hasSize(1)
        assertThat(childUserRequests).hasSize(1)

        for (request in parentUserRequests) {
            assertThat(request.order?.carrierAccounts ?: listOf()).isNotEmpty()
        }

        val upsDapCarriers = childUserRequests.first().order?.carrierAccounts ?: listOf()
        assertThat(upsDapCarriers).hasSize(1)
        assertThat(upsDapCarriers.first().id).isNotNull()
    }

    @Test
    fun `should correctly merge rates producers`() {
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)
        upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(brandToken, addressToken)

        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { fedExRates + uspsRates },
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        val output = carrierRatesGraph.produces(upsDapInput())

        assertThat(carrierAndServices(output)).containsExactlyInAnyOrder(
            "FEDEX:FEDEX_GROUND",
            "UPSDAPPLATFORM:Ground",
            "USPS:Priority",
        )
        assertThat(output.shippingRateResultData.shippingRatesData.flatMap { it.second }).hasSize(6)
        assertThat(output.shippingRateResultData.carrierMessages).isEmpty()
    }

    @Test
    fun `should filter out UPS and UPS SurePost for domestic US shipments`() {
        writeCarrierAccountsWithUpsSurePost()
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)

        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { fedExRates + uspsRates },
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        carrierRatesGraph.produces(upsDapInput())

        assertThat(easyPostServiceApi.pastCreateOrderRequests).hasSize(2)

        val generalCarrierIds = easyPostServiceApi.pastCreateOrderRequests
            .first { it.userType == EasyPostUserType.PARENT_USER }
            .order
            ?.carrierAccounts
            ?.map { it.id }
            ?: listOf()
        assertThat(generalCarrierIds).doesNotContain("ca_ups_usa")
        assertThat(generalCarrierIds).doesNotContain("ca_surepost_usa")
        assertThat(generalCarrierIds).containsExactlyInAnyOrder("ca_fedex_usa", "ca_usps_usa")

        val upsDapCarriers = easyPostServiceApi.pastCreateOrderRequests
            .first { it.userType == EasyPostUserType.CHILD_USER }
            .order
            ?.carrierAccounts
            ?: listOf()
        assertThat(upsDapCarriers).hasSize(1)
    }

    @Test
    fun `should fetch regular UPS but filter it from output when UPS DAP rates return`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512, true)
        writeCarrierAccountsWithUpsSurePost()
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)

        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { fedExRates + regularUpsRates + uspsRates },
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })

        val output = carrierRatesGraph.produces(upsDapInput())

        val generalCarrierIds = easyPostServiceApi.pastCreateOrderRequests
            .first { it.userType == EasyPostUserType.PARENT_USER }
            .order
            ?.carrierAccounts
            ?.map { it.id }
            ?: listOf()
        assertThat(generalCarrierIds).contains("ca_ups_usa", "ca_surepost_usa")

        val carrierNames = output.shippingRateResultData.shippingRatesData
            .flatMap { it.second }
            .mapToSet { it.carrierName }
        assertThat(carrierNames).contains("FEDEX", "USPS", "UPSDAPPLATFORM")
        assertThat(carrierNames).doesNotContain("UPS")
    }

    @Test
    fun `ghost carrier account is specific to brand and address combination`() {
        val addressToken2 = Token.generate<ADDRESS>()
        shippingAddressSeeder.create(addressToken2)

        val ghostCarrierAccountId1 = upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        ).carrierAccountId
        val ghostCarrierAccountId2 = upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken2,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        ).carrierAccountId

        assertThat(ghostCarrierAccountId1).isNotEqualTo(ghostCarrierAccountId2)

        callCarrierRatesGraph()
        assertChildCarrierAccountId(ghostCarrierAccountId1)

        easyPostServiceApi.clearLastRequests()
        callCarrierRatesGraph(
            upsDapInput(
                validatedAddresses = ValidatedAddresses(
                    fromAddress = ExpandedAddress(
                        USA_ADDRESS_NEW_YORK.copy(token = addressToken2.id),
                        company = "test",
                        phoneNumber = null,
                        email = null,
                    ),
                    toAddress = ExpandedAddress(USA_ADDRESS, company = "test", phoneNumber = null, email = null),
                ),
            ),
        )
        assertChildCarrierAccountId(ghostCarrierAccountId2)
    }

    @Test
    fun `terms state can be toggled and ghost carrier account ID updates accordingly`() {
        val ghostCarrierAccountId = upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        ).carrierAccountId

        callCarrierRatesGraph()
        assertChildCarrierAccountId(ghostCarrierAccountId)
        assertThat(upsDapCarrierAccountService.getCarrierAccount(brandToken, addressToken)!!.termsState)
            .isEqualTo(UpsDapTermsState.PENDING)

        upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(brandToken, addressToken)
        easyPostServiceApi.clearLastRequests()
        callCarrierRatesGraph()
        assertChildCarrierAccountId(ghostCarrierAccountId)
        assertThat(upsDapCarrierAccountService.getCarrierAccount(brandToken, addressToken)!!.termsState)
            .isEqualTo(UpsDapTermsState.ACCEPTED)

        upsDapCarrierAccountService.declineTermsForBrandShippingAddressCarrierAccount(brandToken, addressToken)
        easyPostServiceApi.clearLastRequests()
        callCarrierRatesGraph()
        assertThat(
            easyPostServiceApi.pastCreateOrderRequests.firstOrNull {
                it.userType == EasyPostUserType.CHILD_USER
            },
        ).isNull()

        upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(brandToken, addressToken)
        easyPostServiceApi.clearLastRequests()
        callCarrierRatesGraph()
        assertChildCarrierAccountId(ghostCarrierAccountId)
        assertThat(upsDapCarrierAccountService.getCarrierAccount(brandToken, addressToken)!!.termsState)
            .isEqualTo(UpsDapTermsState.ACCEPTED)
    }

    private fun callCarrierRatesGraph(input: CarrierRatesGraph.Input = upsDapInput()) {
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { fedExRates + uspsRates },
        )
        easyPostServiceApi.enqueueRateResponse(ratesByParcel = easyPostParcels.associateWith { upsDapRates })
        carrierRatesGraph.produces(input)
    }

    private fun assertChildCarrierAccountId(expectedId: String?) {
        val upsDapRequest = easyPostServiceApi.pastCreateOrderRequests.single {
            it.userType == EasyPostUserType.CHILD_USER
        }
        assertThat(upsDapRequest.order?.carrierAccounts?.single()?.id).isEqualTo(expectedId)
    }

    private fun carrierAndServices(output: CarrierRatesGraph.Output): List<String> {
        return output.shippingRateResultData.shippingRatesData
            .asSequence()
            .flatMap { it.second.asSequence() }
            .map { "${it.carrierName}:${it.serviceName}" }
            .distinct()
            .toList()
    }

    private fun upsDapInput(
        dutiesTaxesAndFeesBilledToFaire: Boolean = false,
        enableUpsDap: Boolean = true,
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

    private fun writeCarrierAccountsWithUpsSurePost() {
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            listOf(
                ShipWithFaireCarrierAccount(
                    vendorCarrierAccountId = "ca_fedex_usa",
                    vendor = ShippingApiVendor.EASYPOST,
                    carrier = "FEDEX",
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    allowedFromCountries = listOf(USA),
                    availableServices = listOf("FEDEX_GROUND"),
                    signatureVerificationCost = null,
                    presetParcels = listOf(),
                    description = "FedEx USA",
                ),
                ShipWithFaireCarrierAccount(
                    vendorCarrierAccountId = "ca_ups_usa",
                    vendor = ShippingApiVendor.EASYPOST,
                    carrier = "UPS",
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    allowedFromCountries = listOf(USA),
                    availableServices = listOf("Ground"),
                    signatureVerificationCost = null,
                    presetParcels = listOf(),
                    description = "UPS USA",
                ),
                ShipWithFaireCarrierAccount(
                    vendorCarrierAccountId = "ca_usps_usa",
                    vendor = ShippingApiVendor.EASYPOST,
                    carrier = "USPS",
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = false,
                    allowedFromCountries = listOf(USA),
                    availableServices = listOf("Priority"),
                    signatureVerificationCost = null,
                    presetParcels = listOf(),
                    description = "USPS USA",
                ),
                ShipWithFaireCarrierAccount(
                    vendorCarrierAccountId = "ca_surepost_usa",
                    vendor = ShippingApiVendor.EASYPOST,
                    carrier = "UPSSurePost",
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = false,
                    allowedFromCountries = listOf(USA),
                    availableServices = listOf("Ground"),
                    signatureVerificationCost = null,
                    presetParcels = listOf(),
                    description = "UPS SurePost USA",
                ),
            ),
        )
    }
}
