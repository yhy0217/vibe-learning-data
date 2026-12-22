package com.faire.catalogs.products

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.brands.BrandEvent
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.taxonomy.updateAttributeAndValuesToTaxonomyTypeMappings
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.product.ApparelAttributes
import com.faire.product.buildEuropePrice
import com.faire.product.buildUsaPrice
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.MerchandisingType
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductInformation.FieldName.BEAUTY_AND_WELLNESS_INGREDIENTS
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.TranslationOverride
import com.faire.proto.data.UserRole
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.taxonomy.toProductTaxonomyAttributeValues
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit.USD

internal data class CatalogsProductPatchLogicTestScenario(
    val brand: BrandEvent,
    val brandUser: BrandUserTester,
    val createdProduct: Product,
    val createdProductUpdate: BrandProductUpdate,
    val productAllFieldsModified: BrandProductUpdate,
    val changedTaxonomyTypeToken: Token<TAXONOMY_TYPE>,
    val displayedAttributeAndValuesPair: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>,
    val hiddenAttributeAndValuesPair: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>,
) : TestScenario {
    companion object {
        const val CHANGED_TAXONOMY_TYPE_NAME = "Apron"
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val clock: TestClock,
        private val serviceEventFixture: ServiceEventFixture,
    ) : TestScenarioFactory<CatalogsProductPatchLogicTestScenario>() {
        @RunJobs
        override fun create(): CatalogsProductPatchLogicTestScenario {
            val brand = brandBuilderProvider.get().build()
            val brandUser = brandUserTesterFactory.signUp(brand)

            serviceEventFixture.upsertBrandCatalogLocaleKey(
                brandToken = brand.token,
                localeKey = LocaleKey.ENGLISH,
                active = true,
            )

            serviceEventFixture.upsertBrandCatalogLocaleKey(
                brandToken = brand.token,
                localeKey = LocaleKey.FRENCH,
                active = true,
            )

            val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))

            // needed for attributes
            val createdTaxonomyTypeName = "Bath Caddy"
            val createdTaxonomyType =
                serviceEventFixture.createTaxonomyTypeAndFrenchLocalization(createdTaxonomyTypeName)

            val changedTaxonomyType =
                serviceEventFixture.createTaxonomyTypeAndFrenchLocalization(CHANGED_TAXONOMY_TYPE_NAME)

            val displayedAttributeAndValuesPair = adminUser.createTaxonomyAttributeValues(
                attributeName = ApparelAttributes.SEASON,
                attributeValues = ApparelAttributes.SEASON_ENTRIES,
                attributeType = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
                displayOnProductPage = true,
                displayAsPill = false,
                maxNumberOfValues = 1,
            )

            val displayedAttribute = displayedAttributeAndValuesPair.first
            val displayedAttributeValues = displayedAttributeAndValuesPair.second

            val hiddenAttributeAndValuesPair = adminUser.createTaxonomyAttributeValues(
                attributeName = ApparelAttributes.CARE_INSTRUCTIONS,
                attributeValues = ApparelAttributes.CARE_INSTRUCTIONS_ENTRIES,
                attributeType = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
                displayOnProductPage = false,
                displayAsPill = false,
                maxNumberOfValues = 1,
            )

            val hiddenAttribute = hiddenAttributeAndValuesPair.first
            val hiddenAttributeValues = hiddenAttributeAndValuesPair.second

            // needed to be allowed to link this taxonomy type to the attributes.
            val taxonomyTypeTokens = listOf(createdTaxonomyType, changedTaxonomyType).map { it.token }

            for (attributeAndValues in listOf(hiddenAttributeAndValuesPair, displayedAttributeAndValuesPair)) {
                serviceEventFixture.updateAttributeAndValuesToTaxonomyTypeMappings(
                    taxonomyTypeTokens = taxonomyTypeTokens,
                    attributeToken = attributeAndValues.first.token!!.toToken(),
                    attributeValueTokens = attributeAndValues.second.map { it.token!!.toToken() },
                )
            }

            val initialOptions = listOf(
                BrandProductOptionUpdate(
                    token = null,
                    brandCode = "initial sku",
                    gtin = "00614141453245",
                    lifecycleState = LifecycleState.PUBLISHED,
                    backorderedUntilDate = null,
                    hasTesters = false,
                    measurements = Measurements(
                        massUnit = MassUnit.POUNDS,
                        weight = 5.0,
                        distanceUnit = DistanceUnit.INCHES,
                        length = 8.0,
                        width = 15.0,
                        height = 10.0,
                    ),
                    caseMeasurements = Measurements(weight = 3.0, massUnit = MassUnit.POUNDS),
                    tariffCode = "130523",
                    expectedShipDate = null,
                    expectedShipWindowDays = null,
                    orderabilityType = OrderabilityType.IMMEDIATE,
                    stopSellingAt = null,
                    variations = listOf(
                        ProductVariation(
                            name = "size",
                            value_ = "S",
                            type = ProductVariationType.SIZE,
                        ),
                    ),
                    images = listOf(Image(url = "$FAIRE_IMAGE_CDN_URL/optionimageone.jpg", type = Image.Type.HERO)),
                    prices = listOf(
                        buildUsaPrice(wholesalePriceMinor = 3_00L, retailPriceMinor = 6_00L),
                        buildEuropePrice(wholesalePriceMinor = 5_00L, retailPriceMinor = 7_00L),
                    ),
                ),
            )

            val initialProduct = BrandProductUpdate(
                token = null,
                brandToken = brand.token.id,
                name = "initial product name",
                shortDescription = "initial product short description",
                description = "initial product long description",
                testerPrices = listOf(
                    ProductTesterPrice(
                        geoConstraint = USA_GEOCONSTRAINT,
                        testerPrice = moneyOf(1_00L, USD),
                    ),
                ),
                minOrderQuantity = 8, // Use a number that has some multiples
                unitMultiplier = 1L,
                images = listOf(Image(url = "$FAIRE_IMAGE_CDN_URL/foo.jpg", type = Image.Type.HERO)),
                makerRelativePosition = 0,
                backorderedUntilDate = null,
                merchandisingType = MerchandisingType.REGULAR,
                madeInCountry = "USA",
                perStyleMinOrderQuantity = null,
                customizations = listOf(),
                preorderable = false,
                expectedShipDate = null,
                expectedShipWindowDays = null,
                orderByDate = null,
                keepActivePastOrderByDate = true,
                productInformation = listOf(
                    ProductInformation(
                        fieldName = BEAUTY_AND_WELLNESS_INGREDIENTS,
                        fieldContent = "Mandarin Rind, Rosemary Leaf, Cedar Atlas",
                    ),
                ),
                attributeValues = listOf(
                    (displayedAttribute to displayedAttributeValues.single { it.value_ == ApparelAttributes.SPRING_SUMMER })
                        .toProductTaxonomyAttributeValues(),
                ),
                taxonomyType = TaxonomyType(token = createdTaxonomyType.token.id),
                translationOverrides = listOf(),
                makerBestSeller = true,
                options = initialOptions,
                variationMap = ProductVariationMap(
                    listOf(
                        ProductVariationMap.Entry(
                            name = "size",
                            values = listOf("S", "M", "L"),
                            entryValues = listOf("S", "M", "L")
                                .map { ProductVariationMap.Entry.Value(value_ = it, image = null) },
                            type = ProductVariationType.SIZE,
                        ),
                    ),
                ),
            )

            val createdProduct = brandUser.createProduct(initialProduct).product

            val changedOptions = listOf(
                BrandProductOptionUpdate(
                    token = createdProduct!!.options.single().token,
                    brandCode = "updated sku",
                    gtin = "12345670",
                    lifecycleState = LifecycleState.DRAFT,
                    backorderedUntilDate = clock.currentDateTime().plusDays(10).millis,
                    hasTesters = true,
                    measurements = Measurements(
                        massUnit = MassUnit.POUNDS,
                        weight = 9.0,
                        distanceUnit = DistanceUnit.INCHES,
                        length = 9.0,
                        width = 9.0,
                        height = 9.0,
                    ),
                    caseMeasurements = Measurements(weight = 5.0, massUnit = MassUnit.POUNDS),
                    tariffCode = "000001",
                    expectedShipDate = clock.currentDateTime().plusDays(5).millis,
                    expectedShipWindowDays = 5,
                    orderabilityType = OrderabilityType.PREORDER,
                    stopSellingAt = clock.currentDateTime().plusDays(15).millis,
                    variations = listOf(
                        ProductVariation(
                            name = "color",
                            value_ = "red",
                            type = ProductVariationType.COLOR,
                        ),
                    ),
                    images = listOf(Image(url = "$FAIRE_IMAGE_CDN_URL/optionimagetwo.jpg", type = Image.Type.HERO)),
                    prices = listOf(
                        buildUsaPrice(wholesalePriceMinor = 6_00L, retailPriceMinor = 9_00L),
                        buildEuropePrice(wholesalePriceMinor = 7_00L, retailPriceMinor = 11_00L),
                    ),
                ),
            )

            val changedProduct = BrandProductUpdate(
                token = createdProduct.token,
                brandToken = brand.token.id,
                name = "modified product name",
                shortDescription = "modified product short description",
                description = "modified product long description",
                testerPrices = listOf(
                    ProductTesterPrice(
                        geoConstraint = USA_GEOCONSTRAINT,
                        testerPrice = moneyOf(2_00L, USD),
                    ),
                ),
                minOrderQuantity = 16, // 2 * 8
                unitMultiplier = 2L,
                images = listOf(Image(url = "$FAIRE_IMAGE_CDN_URL/updatedimage.jpg", type = Image.Type.HERO)),
                makerRelativePosition = 3,
                backorderedUntilDate = clock.currentDateTime().plusDays(10).millis,
                merchandisingType = MerchandisingType.DISPLAY,
                madeInCountry = "USA",
                perStyleMinOrderQuantity = null,
                // previously there was no customization. Now there is one.
                customizations = listOf(
                    ProductCustomization(
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = USA_GEOCONSTRAINT,
                                additionalCharge = moneyOf(5_00L, USD),
                            ),
                        ),
                        fieldName = "Name",
                        instructions = "Name here",
                        retailerInputMaxChars = 50L,
                        type = CustomizationType.TEXT,
                        active = true,
                    ),
                ),
                preorderable = true,
                expectedShipDate = clock.currentDateTime().plusDays(5).millis,
                expectedShipWindowDays = 5,
                orderByDate = clock.currentDateTime().plusDays(4).millis,
                keepActivePastOrderByDate = true,
                productInformation = listOf(
                    ProductInformation(
                        fieldName = APPAREL_FABRIC_CONTENT,
                        fieldContent = "100% silk",
                    ),
                ),
                attributeValues = listOf(
                    (hiddenAttribute to hiddenAttributeValues.single { it.value_ == ApparelAttributes.MACHINE_WASH })
                        .toProductTaxonomyAttributeValues(),
                ),
                taxonomyType = TaxonomyType(name = CHANGED_TAXONOMY_TYPE_NAME),
                translationOverrides = listOf(
                    TranslationOverride(
                        fieldName = Product.TranslatableField.NAME.name,
                        fieldValue = "french name",
                        locale = LocaleKey.FRENCH.toProto(),
                    ),
                ),
                makerBestSeller = false,
                options = changedOptions,
                variationMap = ProductVariationMap(
                    listOf(
                        ProductVariationMap.Entry(
                            name = "color",
                            values = listOf("red", "green"),
                            entryValues = listOf("red", "green")
                                .map { ProductVariationMap.Entry.Value(value_ = it, image = null) },
                            type = ProductVariationType.COLOR,
                        ),
                    ),
                ),
            )

            return CatalogsProductPatchLogicTestScenario(
                brand = brand,
                brandUser = brandUser,
                createdProduct = createdProduct,
                createdProductUpdate = initialProduct,
                productAllFieldsModified = changedProduct,
                changedTaxonomyTypeToken = changedTaxonomyType.token,
                displayedAttributeAndValuesPair = displayedAttributeAndValuesPair,
                hiddenAttributeAndValuesPair = hiddenAttributeAndValuesPair,
            )
        }
    }
}

private fun ServiceEventFixture.createTaxonomyTypeAndFrenchLocalization(name: String): TaxonomyTypeEvent {
    val taxonomyType = createTaxonomyType(name = name)

    createTaxonomyTypeLocalizedData(
        taxonomyTypeToken = taxonomyType.token,
        localeKey = LocaleKey.ENGLISH,
        nameTranslation = Translation(taxonomyType.name, Translation.State.TRANSLATED),
        groupNameTranslation = Translation(taxonomyType.groupName, Translation.State.TRANSLATED),
    )

    createTaxonomyTypeLocalizedData(
        taxonomyTypeToken = taxonomyType.token,
        localeKey = LocaleKey.FRENCH,
        // We use the english translation values to make testing easier.
        nameTranslation = Translation(taxonomyType.name, Translation.State.TRANSLATED),
        groupNameTranslation = Translation(taxonomyType.groupName, Translation.State.TRANSLATED),
    )

    return taxonomyType
}
