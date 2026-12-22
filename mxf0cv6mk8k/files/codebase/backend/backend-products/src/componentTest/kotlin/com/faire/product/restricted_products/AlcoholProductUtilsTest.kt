package com.faire.product.restricted_products

import com.amazonaws.services.s3.AmazonS3
import com.faire.address.Country
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.time.TestClockModule
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import com.faire.restricted_products.AlcoholProductUtils
import com.faire.restricted_products.AlcoholSetting
import com.faire.restricted_products.AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.ALCOHOL)
internal class AlcoholProductUtilsTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestSessionDataProviderModule(),
            FakeAudienceProfileLookupModule,
            DefaultSettingsModule(),
            object : KAbstractModule() {
                override fun configure() {
                    install(TestClockModule())
                    bind<Transactor>().toInstance(FakeTransactor)
                    bind<AmazonS3>().to<FakeAmazonS3>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var alcoholProductUtils: AlcoholProductUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val restrictedTaxonomyTypeToken = "tt_beer".toToken<TAXONOMY_TYPE>()
    private val unrestrictedTaxonomyTypeToken = "tt_coffee".toToken<TAXONOMY_TYPE>()
    private val restrictedTaxonomyType = TaxonomyType(token = restrictedTaxonomyTypeToken.id)
    private val unrestrictedTaxonomyType = TaxonomyType(token = unrestrictedTaxonomyTypeToken.id)
    private val restrictedProduct = AlcoholProductUtils.AlcoholProductUtilsProduct.of(
        Product(token = "p_beer", taxonomyType = restrictedTaxonomyType),
    )
    private val unrestrictedProduct = AlcoholProductUtils.AlcoholProductUtilsProduct.of(
        Product(token = "p_coffee", taxonomyType = unrestrictedTaxonomyType),
    )

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS,
            value = setOf(restrictedTaxonomyTypeToken),
        )
        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(Country.NLD),
        )
    }

    @Test
    fun `taxonomy types restrictions are do not apply without setting ALCOHOL_TAXONOMY_TYPE_TOKENS`() {
        settingsMutator.writeSingleValue(AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS, setOf())

        // all products are unrestricted without settings configured
        assertThat(
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.USA,
                shippingCountry = Country.USA,
                restrictedProduct,
                unrestrictedProduct,
            ),
        ).allSatisfy { _, isRestricted ->
            assertThat(isRestricted).isFalse()
        }
    }

    @Test
    fun `taxonomy types restrictions are respected for retailers`() {
        // Dutch retailer is allowed to purchase alcohol
        assertThat(
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.NLD,
                shippingCountry = Country.NLD,
                restrictedProduct,
                unrestrictedProduct,
            ),
        ).containsAllEntriesOf(
            mapOf(
                restrictedProduct.productToken to false,
                unrestrictedProduct.productToken to false,
            ),
        )
    }

    @Test
    fun `areProductsRestricted marks restrictedProducts as true (restricted)`() {
        assertThat(
            alcoholProductUtils.areProductsRestricted(
                restrictedProduct,
                unrestrictedProduct,
            ),
        ).containsAllEntriesOf(
            mapOf(
                restrictedProduct.productToken to true,
                unrestrictedProduct.productToken to false,
            ),
        )
    }

    @Test
    fun `taxonomy types restrictions are respected for retailers when the setting is updated`() {
        // Alcohol by default is disabled for USA
        assertThat(
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.USA,
                shippingCountry = Country.USA,
                restrictedProduct,
                unrestrictedProduct,
            ),
        ).containsAllEntriesOf(
            mapOf(
                restrictedProduct.productToken to true,
                unrestrictedProduct.productToken to false,
            ),
        )

        // Update the setting live
        settingsMutator.writeSingleValue(
            setting = ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(Country.USA),
        )

        // retailer is allowed to purchase alcohol
        assertThat(
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.USA,
                shippingCountry = Country.USA,
                restrictedProduct,
                unrestrictedProduct,
            ),
        ).containsAllEntriesOf(
            mapOf(
                restrictedProduct.productToken to false,
                unrestrictedProduct.productToken to false,
            ),
        )
    }

    @Test
    fun `taxonomy restrictions requirement of shipping address and retailer country being in alcohol enabled countries`() {
        // retailer is allowed to purchase alcohol
        assertThat(
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.NLD,
                shippingCountry = Country.NLD,
                restrictedProduct,
                unrestrictedProduct,
            ),
        ).containsAllEntriesOf(
            mapOf(
                restrictedProduct.productToken to false,
                unrestrictedProduct.productToken to false,
            ),
        )

        // retailer is not allowed to purchase alcohol due to shipping country
        assertThat(
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.NLD,
                shippingCountry = Country.CAN,
                restrictedProduct,
                unrestrictedProduct,
            ),
        ).containsAllEntriesOf(
            mapOf(
                restrictedProduct.productToken to true,
                unrestrictedProduct.productToken to false,
            ),
        )

        // retailer is not allowed to purchase alcohol due to retailer country
        assertThat(
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.CAN,
                shippingCountry = Country.NLD,
                restrictedProduct,
                unrestrictedProduct,
            ),
        ).containsAllEntriesOf(
            mapOf(
                restrictedProduct.productToken to true,
                unrestrictedProduct.productToken to false,
            ),
        )
    }
}
