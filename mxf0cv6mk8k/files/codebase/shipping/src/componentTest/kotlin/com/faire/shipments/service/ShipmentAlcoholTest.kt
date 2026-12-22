package com.faire.shipments.service

import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.NETHERLANDS_ADDRESS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.proto.iso3166.ISO3166Alpha3.FRA
import com.faire.proto.iso3166.ISO3166Alpha3.NLD
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.cost.ShippingCostExplainerModule
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.ship_with_faire.RealShipWithFaireService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.modules.FakeEasyPostModule
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShippingClient
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Component test for the EasyPost `createOrder` alcohol handling in [EasyPostShippingService].
 *
 * Service-side equivalent of the monolith GET-path alcohol test. The EasyPost `createOrder` request
 * carries `options.alcohol` and the forced `ADULT_SIGNATURE` delivery confirmation directly from
 * `EasyPostShippingService` whenever the shipment content contains alcohol, so the assertions hold
 * when driving [ShippingRateService.getShippingRates] with `containsAlcohol = true`.
 *
 * Origin addresses are non-US (France), so `getEasyPostEndShipperId` short-circuits before touching
 * the DB; `transactor`, `dbEasyPostEndShipperFactory`, and the `ShippingCostExplainer` action scope
 * are therefore bound-but-unused.
 */
@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class ShipmentAlcoholTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            install(FakeEasyPostModule)
            install(TestClockModule())
            install(NoopStringTranslatorModule)
            // Provides ActionScoped<ShippingCostExplainer>. Origins are non-US so the cost explainer
            // is never entered into an action scope and getIfInScope() returns null in the SUT.
            install(ShippingCostExplainerModule)
            bind<Transactor>().toInstance(FakeTransactor)
            bind<Transactor>().annotatedWith(CrdbDefaultCustom::class.java).to<Transactor>()
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<ShipWithFaireService>().to<RealShipWithFaireService>()
            bind<EasyPostShippingClient>().to<RealEasyPostShippingClient>()
            bind<UpsDapCarrierAccountService>().toInstance(mockk(relaxed = true))
            bind<DbEasyPostEndShipper.Factory>().toInstance(mockk(relaxed = true))
            bind<ShippingRateService>().to<EasyPostShippingService>()
            bind<TransliterationService>().to<RealTransliterationService>()
        }
    }

    @Inject
    private lateinit var shippingRateService: ShippingRateService

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES,
            value = listOf(FRA, NLD),
        )
    }

    @Test
    fun `shipments containing alcohol have the alcohol flag in EasyPostShipment Option set to true`() {
        getShippingRates(
            fromAddress = franceFromAddress,
            toAddress = netherlandsToAddress,
            containsAlcohol = true,
        )

        val easyPostCreateOrderRequest = easyPostServiceApi.lastCreateOrderRequest!!
        assertThat(easyPostCreateOrderRequest.order!!.shipments.single().options!!.alcohol).isTrue()
        assertThat(easyPostCreateOrderRequest.order!!.shipments.single().options!!.delivery_confirmation).isEqualTo(
            EasyPostShipment.Options.DeliveryConfirmation.ADULT_SIGNATURE,
        )
    }

    @Test
    fun `alcohol-free shipments do not force an adult-signature delivery confirmation`() {
        getShippingRates(
            fromAddress = franceFromAddress,
            toAddress = netherlandsToAddress,
            containsAlcohol = false,
        )

        val options = easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().options!!
        assertThat(options.alcohol).isNotEqualTo(true)
        assertThat(options.delivery_confirmation)
            .isNotEqualTo(EasyPostShipment.Options.DeliveryConfirmation.ADULT_SIGNATURE)
    }

    private fun getShippingRates(
        fromAddress: ExpandedAddress,
        toAddress: ExpandedAddress,
        containsAlcohol: Boolean,
    ): ShippingRateResultData =
        shippingRateService.getShippingRates(
            validatedAddresses = ValidatedAddresses(fromAddress = fromAddress, toAddress = toAddress),
            customsItemData = listOf(customsItem),
            parcels = listOf(regularParcel),
            brandCurrency = CurrencyUnit.EUR,
            invoiceNumber = null,
            isReturn = false,
            shippingPreferences = ShippingPreferences(),
            containsAlcohol = containsAlcohol,
            brandToken = brandToken,
            carriers = null,
            dtfsBillingAccount = null,
            orderContext = OrderShippingContext(
                externalReference = "test-ref",
                currency = CurrencyUnit.EUR,
                shipperInformation = ShipmentPurchaserInformation(userIdentifier = brandToken.id),
                receiverInformation = ShipmentReceiverInformation(userIdentifier = "test-receiver", emailAddress = null),
            ),
            userType = PARENT_USER,
        )

    private val franceFromAddress = ExpandedAddress(
        address = FRANCE_ADDRESS,
        company = "Test",
        email = null,
        phoneNumber = null,
    )

    private val netherlandsToAddress = ExpandedAddress(
        address = NETHERLANDS_ADDRESS,
        company = "Test",
        email = null,
        phoneNumber = null,
    )

    private val regularParcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 50.0, weightUnit = MassUnit.POUNDS),
    )

    private val customsItem = CustomsItemData(
        description = "Beer",
        quantity = 1L,
        value = FaireMoney(amountCents = 10_00L, currency = "EUR"),
        weight = Weight(weightValue = 2.0, weightUnit = MassUnit.POUNDS),
        hsTariffNumber = "123456",
        itemIdentifier = "1",
        originCountry = FRA,
    )
}
