package com.faire.product

import com.faire.address.Country
import com.faire.category.FaireCategoryTreeTestScenario
import com.faire.common.toToken
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.UserRole
import com.faire.restricted_products.AlcoholSetting
import com.faire.scenario.NestingTestScenarioFactory
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.createTaxonomyType
import com.faire.test.BrandBuilder
import com.faire.users.AdminUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

// This scenario is useful for test feature sets related to alcohol products and taxonomy types.
// In this scenario:
//     - USA is an alcohol-disabled country, NLD is alcohol-enabled
//     - Beer is an alcoholic taxonomy type
//     - Coffee is a non-alcoholic taxonomy type
class RestrictedAlcoholTestScenario(
    val coffee: Product,
    val beer: Product,
    val cappuccino: Product,
    val restrictedTaxonomyType: TaxonomyType,
    val unrestrictedTaxonomyType: TaxonomyType,
    val brand: Brand,
    val adminUser: AdminUserTester,
    val alcoholEnabledRetailerUser: RetailerUserTester,
    val alcoholRestrictedRetailerUser: RetailerUserTester,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val settingsMutator: SettingsMutator,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
        testScenarioRunner: TestScenarioRunner,
        faireCategoryTreeTestScenarioFactory: FaireCategoryTreeTestScenario.Factory,
    ) : NestingTestScenarioFactory<RestrictedAlcoholTestScenario, FaireCategoryTreeTestScenario>(
        testScenarioRunner,
        faireCategoryTreeTestScenarioFactory,
    ) {
        override fun create(innerScenario: FaireCategoryTreeTestScenario): RestrictedAlcoholTestScenario {
            val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
            val unrestrictedTaxonomyType = adminUser.createTaxonomyType("Coffee").type!!
            val restrictedTaxonomyType = adminUser.createTaxonomyType("Beer").type!!
            val brand = brandBuilderProvider.get()
                .setFirstOrderCommissionBps(16_00L)
                .setProfileImage(Image(url = "$FAIRE_IMAGE_CDN_URL/clogs.jpg"))
                .setSquaredImage(Image(url = "$FAIRE_IMAGE_CDN_URL/lederhosen.jpg"))
                .setBasedInCity("Seisbierrum")
                .setBasedIn(Country.NLD)
                .build()

            val coffee = productBuilderProvider.get()
                .setName("Coffee")
                .setTaxonomyType(unrestrictedTaxonomyType.name!!)
                .setImages(listOf(Image(url = "$FAIRE_IMAGE_CDN_URL/coffee.jpg", type = Image.Type.HERO)))
                .build(brand)
            val beer = productBuilderProvider.get()
                .setName("Beer")
                .setTaxonomyType(restrictedTaxonomyType.name!!)
                .setImages(listOf(Image(url = "$FAIRE_IMAGE_CDN_URL/beer.jpg", type = Image.Type.HERO)))
                .build(brand)
            val cappuccino = productBuilderProvider.get()
                .setName("Cappuccino")
                .setTaxonomyType(unrestrictedTaxonomyType.name!!)
                .setImages(listOf(Image(url = "$FAIRE_IMAGE_CDN_URL/cappucino.jpg", type = Image.Type.HERO)))
                .build(brand)

            settingsMutator.writeSingleValue(
                setting = AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS,
                value = setOf(restrictedTaxonomyType.token!!.toToken()),
            )

            settingsMutator.writeSingleValue(
                setting = AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES,
                value = setOf(Country.NLD),
            )

            return RestrictedAlcoholTestScenario(
                coffee = coffee,
                beer = beer,
                cappuccino = cappuccino,
                restrictedTaxonomyType = restrictedTaxonomyType,
                unrestrictedTaxonomyType = unrestrictedTaxonomyType,
                brand = brand,
                adminUser = adminUser,
                alcoholEnabledRetailerUser = retailerUserTesterFactory.signUp(country = Country.NLD.iso3166alpha3.name),
                alcoholRestrictedRetailerUser = retailerUserTesterFactory.signUp(country = Country.USA.iso3166alpha3.name),
            )
        }
    }
}
