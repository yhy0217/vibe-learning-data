package com.faire.product

import com.faire.TestHomeResourceModule
import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.brand.addAndSetDefaultShippingAddress
import com.faire.brand.editBrand
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.CountryGroup
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.idv.BusinessIdentifier
import com.faire.proto.idv.BusinessIdentifier.IdentifierType.VAT
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.SettingConfiguration
import com.faire.proto.settings.SettingSegment
import com.faire.settings.SettingsMutator
import com.faire.settings.TaxSetting.ENABLE_REDUCED_RATES_FOR_PRODUCTS_220315
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.faire.users.maker_editor.MakerEditorUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.TAXES)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules", modules = [TestHomeResourceModule::class])
internal class BrandProductsApiTaxRatesTest {

    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandUser: BrandUserTester

    @Before
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
    }

    @Test
    fun `reduced tax rates section is shown or hidden for products according to brand's taxable country`() {
        settingsMutator.writeConfiguration(
            ENABLE_REDUCED_RATES_FOR_PRODUCTS_220315,
            SettingConfiguration(
                values = listOf(
                    SettingSegment(
                        name = "europe",
                        audienceCriteria = AudienceCriteria(
                            geoConstraints = listOf(GeoConstraint(countryGroup = CountryGroup.EUROPE)),
                        ),
                        directValue = "true",
                    ),
                    SettingSegment(
                        name = "default",
                        directValue = "false",
                    ),
                ),
            ),
        )

        val brand = brandBuilderProvider.get().setBasedIn(Country.FRA).build()
        val brandUser = brandUserTesterFactory.signUp(brand.token!!)
        brandUser.editBrand(
            Brand(
                businessIdentifiers = listOf(BusinessIdentifier(identifierType = VAT, identifierValue = "12345")),
            ),
        )
        val franceBasedInResponse = brandUser.getAvailableReducedTaxRates()
        assertThat(franceBasedInResponse.showReducedRateSection).isTrue()

        brandUser.addAndSetDefaultShippingAddress(AddressFixtures.USA_ADDRESS_NEW_YORK)
        val usaShippingResponse = brandUser.getAvailableReducedTaxRates()
        assertThat(usaShippingResponse.showReducedRateSection).isFalse()

        brandUser.addAndSetDefaultShippingAddress(AddressFixtures.FRANCE_ADDRESS)
        val franceShippingResponse = brandUser.getAvailableReducedTaxRates()
        assertThat(franceShippingResponse.showReducedRateSection).isTrue()

        brandUser.editBrand(Brand(shipsFrom = "USA"))
        val usaShipsFromResponse = brandUser.getAvailableReducedTaxRates()
        assertThat(usaShipsFromResponse.showReducedRateSection).isFalse()
    }

    @Test
    fun `throw error if brand does not have an applicable tax country when getting available reduced tax rates`() {
        assertThatThrownBy {
            brandUser.getAvailableReducedTaxRates()
        }.isBadRequest("Could not obtain brand country")
    }

    @Test
    fun `available reduced tax rates hides reduced rate section if no brand token is available`() {
        val makerEditorUser = makerEditorUserTesterFactory.create()
        assertThat(makerEditorUser.getAvailableReducedTaxRates().showReducedRateSection).isFalse()
    }
}
