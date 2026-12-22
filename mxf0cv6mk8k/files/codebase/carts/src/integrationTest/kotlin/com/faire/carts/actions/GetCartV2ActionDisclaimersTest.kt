package com.faire.carts.actions

import com.faire.address.Country.DEU
import com.faire.address.Country.ESP
import com.faire.address.Country.FRA
import com.faire.address.Country.GBR
import com.faire.address.Country.NLD
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.proto.data.CountryGroup.EUROPE
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.ProductOption
import com.faire.proto.idv.BusinessIdentifier
import com.faire.proto.idv.BusinessIdentifier.IdentifierState.VALID
import com.faire.proto.idv.BusinessIdentifier.IdentifierType.VAT
import com.faire.proto.idv.BusinessIdentifier.ValidationStatusEnum.IdentifierValidationStatus
import com.faire.retailers.BusinessIdentifierEvent
import com.faire.settings.FoundationalVatSetting.ENABLE_FOUNDATIONAL_VAT
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.time.DateTime
import org.joda.time.DateTimeZone.UTC
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.DUTIES)
internal class GetCartV2ActionDisclaimersTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `intra community supply is not issued when brand is not VAT registered`() {
        settingsMutator.writeConfiguration(ENABLE_FOUNDATIONAL_VAT) {
            segments {
                country(DEU) { directValue = true }
                default { directValue = false }
            }
        }

        val retailerUser = retailerUserTesterFactory.create(country = NLD)
        val brand = testSetupHelper.createBrand(shipsFromCountry = DEU)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(
            product,
            productOption,
            1L,
        )
        assertThat(retailerUser.getCart().brandCarts.single().disclaimers).isEmpty()
    }

    @Test
    fun `reverse charge is not issued when brand is not VAT registered`() {
        settingsMutator.writeConfiguration(ENABLE_FOUNDATIONAL_VAT) {
            segments {
                country(DEU) { directValue = true }
                default { directValue = false }
            }
        }

        val retailerUser = retailerUserTesterFactory.create(country = NLD)
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { event ->
            event.copy(
                businessIdentifiers = listOf(
                    BusinessIdentifierEvent(type = VAT, value = "123456789", state = VALID, isForDefaultStore = true),
                ),
            )
        }
        val brand = testSetupHelper.createBrand(shipsFromCountry = NLD, basedInCountry = DEU)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(
            product,
            productOption,
            1L,
        )
        assertThat(retailerUser.getCart().brandCarts.single().disclaimers).isEmpty()
    }

    @Test
    fun `intra-community cart disclaimer included for eligible brands`() {
        enableFoundationalVat()

        val retailerUser = retailerUserTesterFactory.create(country = DEU)
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { event ->
            event.copy(
                businessIdentifiers = listOf(
                    BusinessIdentifierEvent(
                        type = VAT,
                        value = "123456789",
                        state = VALID,
                        isForDefaultStore = true,
                        viesValidationStatus = IdentifierValidationStatus.VALID,
                    ),
                ),
            )
        }

        val brand = testSetupHelper.createBrand(
            basedInCountry = FRA,
            businessIdentifiers = listOf(
                BusinessIdentifier(identifierType = VAT, identifierValue = "987654321", state = VALID),
            ),
        )

        val nonEligibleBrand = testSetupHelper.createBrand(basedInCountry = GBR)

        createProductOptionWithEuPricingAndAddToCart(retailerUser, brand.token)
        createProductOptionWithEuPricingAndAddToCart(retailerUser, nonEligibleBrand.token)

        val intraCommunityDisclaimer = Disclaimer(message = "Intra-community supply, no VAT collected at this time.")
        assertThat(retailerUser.getCart().brandCarts.single { it.brandToken == brand.token.id }.disclaimers)
            .contains(intraCommunityDisclaimer)
        assertThat(retailerUser.getCart().brandCarts.single { it.brandToken == nonEligibleBrand.token.id }.disclaimers)
            .doesNotContain(intraCommunityDisclaimer)
    }

    @Test
    fun `intra-community cart disclaimer not included when retailer VAT is not VIES-valid`() {
        enableFoundationalVat()

        val retailerUser = retailerUserTesterFactory.create(country = DEU)
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { event ->
            event.copy(
                businessIdentifiers = listOf(
                    BusinessIdentifierEvent(
                        type = VAT,
                        value = "123456789",
                        state = VALID,
                        isForDefaultStore = true,
                        viesValidationStatus = IdentifierValidationStatus.INVALID,
                    ),
                ),
            )
        }

        val brand = testSetupHelper.createBrand(
            basedInCountry = FRA,
            businessIdentifiers = listOf(
                BusinessIdentifier(identifierType = VAT, identifierValue = "987654321", state = VALID),
            ),
        )

        createProductOptionWithEuPricingAndAddToCart(retailerUser, brand.token)

        val intraCommunityDisclaimer = Disclaimer(message = "Intra-community supply, no VAT collected at this time.")
        assertThat(retailerUser.getCart().brandCarts.single().disclaimers)
            .doesNotContain(intraCommunityDisclaimer)
    }

    @Test
    fun `reverse charge cart disclaimer included for eligible brands`() {
        enableFoundationalVat()

        val retailerUser = retailerUserTesterFactory.create(country = NLD)
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { event ->
            event.copy(
                businessIdentifiers = listOf(
                    BusinessIdentifierEvent(type = VAT, value = "123456789", state = VALID, isForDefaultStore = true),
                ),
            )
        }

        val brand = testSetupHelper.createBrand(
            basedInCountry = FRA,
            defaultShippingCountry = NLD,
            businessIdentifiers = listOf(
                BusinessIdentifier(identifierType = VAT, identifierValue = "987654321", state = VALID),
            ),
        )

        val nonEligibleBrand = testSetupHelper.createBrand(basedInCountry = GBR)

        createProductOptionWithEuPricingAndAddToCart(retailerUser, brand.token)
        createProductOptionWithEuPricingAndAddToCart(retailerUser, nonEligibleBrand.token)

        val reverseChargeDisclaimer = Disclaimer(message = "Reverse charge, no VAT collected at this time.")
        assertThat(retailerUser.getCart().brandCarts.single { it.brandToken == brand.token.id }.disclaimers)
            .contains(reverseChargeDisclaimer)
        assertThat(retailerUser.getCart().brandCarts.single { it.brandToken == nonEligibleBrand.token.id }.disclaimers)
            .doesNotContain(reverseChargeDisclaimer)
    }

    @Test
    fun `recargo reverse charge cart disclaimer included for eligible brands`() {
        enableFoundationalVat()
        // Set to after RECARGO_LAUNCH_DATETIME
        clock.setNow(DateTime(2022, 5, 4, 20, 0, 1, UTC))

        val retailerUser = retailerUserTesterFactory.create(country = ESP)
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { event ->
            event.copy(
                // VAT number matches RECARGO_VAT_NUMBER_REGEX
                businessIdentifiers = listOf(
                    BusinessIdentifierEvent(type = VAT, value = "ES12345678R", state = VALID, isForDefaultStore = true),
                ),
            )
        }

        val brand = testSetupHelper.createBrand(
            basedInCountry = FRA,
            defaultShippingCountry = ESP,
            businessIdentifiers = listOf(
                BusinessIdentifier(identifierType = VAT, identifierValue = "987654321", state = VALID),
            ),
        )

        val nonEligibleBrand = testSetupHelper.createBrand(
            basedInCountry = ESP,
            defaultShippingCountry = ESP,
            businessIdentifiers = listOf(
                BusinessIdentifier(identifierType = VAT, identifierValue = "987654321", state = VALID),
            ),
        )

        createProductOptionWithEuPricingAndAddToCart(retailerUser, brand.token)
        createProductOptionWithEuPricingAndAddToCart(retailerUser, nonEligibleBrand.token)

        val recargoDisclaimer = Disclaimer(
            message = "Reverse charge, no VAT or Recargo de equivalencia collected at this time.",
        )
        assertThat(retailerUser.getCart().brandCarts.single { it.brandToken == brand.token.id }.disclaimers)
            .contains(recargoDisclaimer)
        assertThat(retailerUser.getCart().brandCarts.single { it.brandToken == nonEligibleBrand.token.id }.disclaimers)
            .doesNotContain(recargoDisclaimer)
    }

    private fun enableFoundationalVat() {
        settingsMutator.writeConfiguration(ENABLE_FOUNDATIONAL_VAT) {
            segments {
                countryGroup(EUROPE) { directValue = true }
                default { directValue = false }
            }
        }
    }

    private fun createProductOptionWithEuPricingAndAddToCart(
        retailerUser: RetailerUserTester,
        brandToken: Token<BRAND>,
    ) {
        val product = testSetupHelper.publishProduct(brandToken = brandToken)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = EU_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, EUR),
                    retailPrice = moneyOf(20_00L, EUR),
                ),
            ),
        )
        retailerUser.addToCart(product, productOption)
    }
}
