package com.faire.product

import com.faire.category.CategoryTestUtils
import com.faire.category.CategoryTreeTestHelper
import com.faire.localization.LocaleKey
import com.faire.proto.data.Brand
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.UserRole
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.settings.ReturnOrderSetting
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.createTaxonomyAttribute
import com.faire.taxonomy.createTaxonomyAttributeValues
import com.faire.taxonomy.createTaxonomyType
import com.faire.test.BrandBuilder
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class ProductInformationTestScenario(
    val taxonomyAdmin: AdminUserTester,
    val brand: Brand,
    val brandUser: BrandUserTester,
    val shirtTaxonomyType: TaxonomyType,
    val hatTaxonomyType: TaxonomyType,
    val shoesTaxonomyType: TaxonomyType,
    val socksTaxonomyType: TaxonomyType,
    val seasonAttribute: TaxonomyAttribute,
    val seasonValues: List<TaxonomyAttributeValue>,
    val careAttribute: TaxonomyAttribute,
    val careValues: List<TaxonomyAttributeValue>,
    val fabricAttribute: TaxonomyAttribute,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val settingsMutator: SettingsMutator,
        private val categoryTestUtils: CategoryTestUtils,
        private val categoryTreeTestHelper: CategoryTreeTestHelper,
    ) : TestScenarioFactory<ProductInformationTestScenario>() {
        override fun create(): ProductInformationTestScenario {
            categoryTestUtils.createCategoriesForTest()
            settingsMutator.writeSingleValue(
                ReturnOrderSetting.BETTER_PRODUCT_INFORMATION_APPAREL_PATH_IDENTIFIERS,
                listOf("men|apparel"),
            )

            val taxonomyAdmin = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
            val brand = brandBuilderProvider.get()
                .setZipCodeProtectionEnabled(false)
                .build()
            val brandUser = brandUserTesterFactory.signUp(brand.token!!)

            val shirtTaxonomyType = taxonomyAdmin.createTaxonomyType("Men's Shirts").type
            val hatTaxonomyType = taxonomyAdmin.createTaxonomyType("Men's Hats").type
            val shoesTaxonomyType = taxonomyAdmin.createTaxonomyType("Men's Shoes").type
            val socksTaxonomyType = taxonomyAdmin.createTaxonomyType("Men's Socks").type

            categoryTreeTestHelper.createAndActivateCategories(
                CategoryTreeTestHelper.NewCategoryInfo(
                    displayName = "Shirts",
                    parentPathIdentifier = "men|apparel",
                ),
                CategoryTreeTestHelper.NewCategoryInfo(
                    displayName = "Accessories",
                    parentPathIdentifier = "men",
                ),
                CategoryTreeTestHelper.NewCategoryInfo(
                    displayName = "Hats",
                    parentPathIdentifier = "men|accessories",
                ),
                CategoryTreeTestHelper.NewCategoryInfo(
                    displayName = "Footwear",
                    parentPathIdentifier = "men",
                ),
                CategoryTreeTestHelper.NewCategoryInfo(
                    displayName = "Shoes",
                    parentPathIdentifier = "men|footwear",
                ),
                CategoryTreeTestHelper.NewCategoryInfo(
                    displayName = "Socks",
                    parentPathIdentifier = "men|footwear",
                ),
                CategoryTreeTestHelper.NewCategoryInfo(
                    displayName = "Socks",
                    parentPathIdentifier = "men|apparel",
                ),
            )

            categoryTreeTestHelper.updateCategoryTreeNode(
                categoryPathIdentifier = "men|apparel|shirts",
                active = true,
                displayNameByLocaleId = mapOf(LocaleKey.ENGLISH to "Shirts"),
                taxonomyTypeTokens = listOf(shirtTaxonomyType!!.token!!),
            )
            categoryTreeTestHelper.updateCategoryTreeNode(
                categoryPathIdentifier = "men|accessories|hats",
                active = true,
                displayNameByLocaleId = mapOf(LocaleKey.ENGLISH to "Hats"),
                taxonomyTypeTokens = listOf(hatTaxonomyType!!.token!!),
            )
            categoryTreeTestHelper.updateCategoryTreeNode(
                categoryPathIdentifier = "men|footwear|shoes",
                active = true,
                displayNameByLocaleId = mapOf(LocaleKey.ENGLISH to "Shoes"),
                taxonomyTypeTokens = listOf(shoesTaxonomyType!!.token!!),
            )
            categoryTreeTestHelper.updateCategoryTreeNode(
                categoryPathIdentifier = "men|footwear|socks",
                active = true,
                displayNameByLocaleId = mapOf(LocaleKey.ENGLISH to "Socks"),
                taxonomyTypeTokens = listOf(socksTaxonomyType!!.token!!),
            )
            categoryTreeTestHelper.updateCategoryTreeNode(
                categoryPathIdentifier = "men|apparel|socks",
                active = true,
                displayNameByLocaleId = mapOf(LocaleKey.ENGLISH to "Socks"),
                taxonomyTypeTokens = listOf(socksTaxonomyType.token!!),
            )

            val (seasonAttribute, seasonValues) = taxonomyAdmin.createTaxonomyAttributeValues(
                ApparelAttributes.SEASON,
                ApparelAttributes.SEASON_ENTRIES,
                attributeType = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
                displayOnProductPage = true,
                displayAsPill = false,
                maxNumberOfValues = 1L,
            )

            val (careAttribute, careValues) = taxonomyAdmin.createTaxonomyAttributeValues(
                ApparelAttributes.CARE_INSTRUCTIONS,
                ApparelAttributes.CARE_INSTRUCTIONS_ENTRIES,
                attributeType = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
                displayOnProductPage = true,
                displayAsPill = false,
                isFilterable = false,
                maxNumberOfValues = 1L,
            )

            val fabricAttribute = taxonomyAdmin.createTaxonomyAttribute(
                name = "Fabric",
                type = TaxonomyAttributeType.TEXT,
                displayOnProductPage = true,
                isFilterable = false,
                valueUpperLimit = 200L,
            ).attribute!!

            return ProductInformationTestScenario(
                taxonomyAdmin = taxonomyAdmin,
                brand = brand,
                brandUser = brandUser,
                shirtTaxonomyType = shirtTaxonomyType,
                hatTaxonomyType = hatTaxonomyType,
                shoesTaxonomyType = shoesTaxonomyType,
                socksTaxonomyType = socksTaxonomyType,
                seasonAttribute = seasonAttribute,
                seasonValues = seasonValues,
                careAttribute = careAttribute,
                careValues = careValues,
                fabricAttribute = fabricAttribute,
            )
        }
    }
}
