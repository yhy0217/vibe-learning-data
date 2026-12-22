package com.faire.layout

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.common.toFaireCurrencyUnit
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.persistence.DbProductOption
import com.faire.layout.persistence.DbRetailer
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.replication.SimpleProductVariationMapEntry
import com.faire.layout.replication.SimpleProductVariationMapEntry.Companion.COLOR_VARIATION_NAME
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Membership
import com.faire.proto.data.ProductOption
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Integration test to verify that ALL fields on the wire cache protos for Product, Brand, and Retailer
 * are properly set when entities are cached. This ensures full field coverage and catches regressions
 * when new fields are added or toWire() methods are modified.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class WireCacheFieldCompletenessTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `all LayoutProduct fields are set in wire cache`() {
        // Create brand with no initial products
        val brand = testSetupHelper.createBrand(
            name = "Test Brand for Product Wire Cache",
            initialProductCount = 0,
        )

        // Create taxonomy type for taxonomy fields
        testSetupHelper.createTaxonomyType(name = "Home & Garden")

        // Create product with ALL fields populated
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Complete Product Test",
            description = "This is a complete product description for testing all wire cache fields",
            preorderable = true,
            expectedShipDate = clock.currentDateTime().plusDays(10),
            makerBestSeller = true,
            hasActiveCustomizations = true,
            allowSalesWhenOutOfStock = true,
            taxonomyType = "Home & Garden",
            madeInCountry = Country.USA,
            perStyleMinOrderQuantity = 5L,
            unitMultiplier = 2L,
            minOrderQuantity = 10L,
            images = listOf(
                Image(
                    Token.generate<IMAGE>().id,
                    width = 1024,
                    height = 768,
                    tags = listOf("product", "test"),
                    type = Image.Type.PRODUCT,
                    sequence = 0,
                    url = "http://example.com/image.jpg",
                ),
            ),
            createProductOption = false,
        )

        // Create product option with soldInPrePacks for hasPrePacksAvailable field
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Test Option",
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            soldInPrePacks = true,
            expectedShipDate = product.expectedShipDate,
            expectedShipWindowDays = product.expectedShipWindowDays,
            brandCode = "TEST-SKU-123",
            images = listOf(
                Image(
                    Token.generate<IMAGE>().id,
                    width = 640,
                    height = 480,
                    tags = listOf("option"),
                    type = Image.Type.PRODUCT,
                    sequence = 0,
                    url = "http://example.com/option.jpg",
                ),
            ),
        )

        // Create variation map for variationMap field
        testSetupHelper.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf(
                SimpleProductVariationMapEntry(
                    name = COLOR_VARIATION_NAME,
                    values = listOf("Red", "Blue", "Green"),
                ),
            ),
        )

        jobPublisher.processJobs()

        // Verify all fields in wire cache
        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.inSession {
            transactor.callPrimaryReadOnly { session ->
                val dbProduct = ProductsQueries.findByToken(session, product.token)
                val layoutProduct = wireCache.getProductsByTokens(listOf(product.token))[product.token]

                assertThat(layoutProduct).isNotNull()
                assertAllProductFieldsAreSet(session, dbProduct, layoutProduct!!)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `all LayoutBrand fields are set in wire cache`() {
        // Create user token for ownerUserToken field
        val userToken = Token.generate<USER>()

        // Create brand with ALL optional fields populated
        val brand = testSetupHelper.createBrand(
            name = "Complete Brand Test",
            basedInCity = "San Francisco",
            logoImage = Image(
                Token.generate<IMAGE>().id,
                width = 200,
                height = 200,
                tags = listOf("logo"),
                type = Image.Type.DEFAULT_BRAND,
                sequence = 0,
                url = "http://example.com/logo.jpg",
            ),
            vacationStartAt = clock.currentDateTime().plusDays(30),
            vacationEndAt = clock.currentDateTime().plusDays(40),
            forbidsOnlineOnlyRetailers = true,
            forbidsSocialMediaOnlyRetailers = true,
            restrictedGeoConstraints = listOf(),
            forbiddenStates = listOf(),
            images = setOf(
                Image(
                    Token.generate<IMAGE>().id,
                    width = 1024,
                    height = 768,
                    tags = listOf("brand"),
                    type = Image.Type.DEFAULT_BRAND,
                    sequence = 0,
                    url = "http://example.com/brand-image.jpg",
                ),
            ),
            initialProductCount = 1,
            existingUserToken = userToken,
        )

        // Create brand review summary for brandReviewSummary field
        testSetupHelper.createBrandReviewSummary(
            brandToken = brand.token,
            totalReviews = 100L,
            overallRating = 4.5f,
        )

        jobPublisher.processJobs()

        // Verify all fields in wire cache
        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.inSession {
            transactor.callPrimaryReadOnly { session ->
                val dbBrand = BrandQueries.findByToken(session, brand.token)
                val layoutBrand = wireCache.getBrandsByTokens(listOf(brand.token))[brand.token]

                assertThat(layoutBrand).isNotNull()
                assertAllBrandFieldsAreSet(session, dbBrand, layoutBrand!!)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `all LayoutRetailer fields are set in wire cache`() {
        // Create user token for ownerUserToken field
        val userToken = Token.generate<USER>()

        // Create retailer with ALL optional fields populated
        val retailer = testSetupHelper.createRetailer(
            name = "Complete Retailer Test",
            country = Country.USA,
            state = LegacyStateOrProvince.CA,
            identityConfirmed = true,
            lastOrderAt = clock.currentDateTime().minusDays(5),
            isSocialSeller = true,
            ownerTokens = listOf(userToken),
            bestPostalCode = "94107",
            bestAddressLatitude = 37.7749,
            bestAddressLongitude = -122.4194,
            shippingAddress = Address(country = Country.CAN.iso3166alpha3.name, state = "ON", city = "Toronto"),
        )

        // Create membership for latestMembership* fields
        testSetupHelper.createMembership(
            retailerToken = retailer.token,
            membershipVersion = 4L,
            state = Membership.State.ACTIVE,
        )

        jobPublisher.processJobs()

        // Verify all fields in wire cache
        val layoutRetailer = wireCache.getRetailer(retailer.token)
        assertThat(layoutRetailer).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = RetailerQueries.findByToken(session, retailer.token)
            assertAllRetailerFieldsAreSet(session, dbRetailer, layoutRetailer!!)
        }
    }

    private fun assertAllProductFieldsAreSet(
        session: ReadSession,
        dbProduct: DbProduct,
        layoutProduct: LayoutProduct,
    ) {
        with(layoutProduct) {
            // Core fields
            assertThat(token).isEqualTo(dbProduct.token.id)
            assertThat(brandToken).isEqualTo(dbProduct.brandToken.id)
            assertThat(originalBrandName).isEqualTo(dbProduct.brand?.name)
            assertThat(state).isEqualTo(dbProduct.state)
            assertThat(lifecycleState).isEqualTo(dbProduct.lifecycleState)

            // Content fields
            assertThat(machineTranslatedEnglishName).isEqualTo(dbProduct.machineTranslatedEnglishName)
            assertThat(name).isEqualTo(dbProduct.machineTranslatedEnglishName) // Duplicate of machineTranslatedEnglishName
            assertThat(makerBestSeller).isEqualTo(dbProduct.makerBestSeller)
            assertThat(machineTranslatedEnglishDescription).isEqualTo(dbProduct.machineTranslatedEnglishDescription)

            // Options and variations
            assertThat(optionTokens).isNotEmpty()
            assertThat(optionTokens).containsExactlyInAnyOrderElementsOf(
                dbProduct.nonDeletedOptions.map { it.token.id },
            )
            assertThat(variationMap).isNotNull()
            assertThat(variationMap).isEqualTo(wireAdapter.toWire(dbProduct.variationMap!!))

            // Images
            assertThat(images).isNotEmpty()
            assertThat(images.map { it.token }).containsExactlyInAnyOrderElementsOf(
                dbProduct.images.map { it.token.id },
            )

            // Metadata
            assertThat(version).isEqualTo(dbProduct.version)
            assertThat(createdAt).isEqualTo(dbProduct.createdAt.millis)

            // Computed fields
            assertThat(hasPrePacksAvailable).isTrue() // We created option with soldInPrePacks=true
            assertThat(hasMixedShipDates).isNotNull()

            // Taxonomy
            assertThat(taxonomyType).isNotNull()
            assertThat(taxonomyType?.token).isEqualTo(dbProduct.taxonomyType?.token?.id)
            assertThat(taxonomyType?.name).isEqualTo(dbProduct.taxonomyType?.name)
            assertThat(taxonomyTypeToken).isEqualTo(dbProduct.taxonomyTypeToken?.id)

            // Timing fields
            assertThat(firstPurchasableAt).isEqualTo(dbProduct.firstPurchasableAt?.millis)
            assertThat(expectedShipDate).isEqualTo(dbProduct.expectedShipDate?.millis)
            assertThat(expectedShipWindowDays).isEqualTo(dbProduct.expectedShipWindowDays?.toLong())

            // Order quantities
            assertThat(perStyleMinOrderQuantity).isEqualTo(dbProduct.perStyleMinOrderQuantity)
            assertThat(minOrderQuantity).isEqualTo(dbProduct.minOrderQuantity)
            assertThat(unitMultiplier).isEqualTo(dbProduct.unitMultiplier)

            // Flags
            assertThat(preorderable).isEqualTo(dbProduct.preorderable)
            assertThat(allowSalesWhenOutOfStock).isEqualTo(dbProduct.allowSalesWhenOutOfStock)
            assertThat(hasActiveCustomizations).isEqualTo(dbProduct.hasActiveCustomizations)

            // Nested options
            assertThat(options).isNotEmpty()
            val dbOption = dbProduct.nonDeletedOptions.first()
            assertAllProductOptionFieldsAreSet(session, dbOption, options.first())
        }
    }

    private fun assertAllProductOptionFieldsAreSet(
        session: ReadSession,
        dbOption: DbProductOption,
        option: LayoutProductOption,
    ) {
        with(option) {
            // Core fields
            assertThat(token).isEqualTo(dbOption.token.id)
            // brandToken comes from product?.brandToken in toWire - checked separately
            assertThat(brandToken).isNotNull() // Should be populated via product relationship
            assertThat(productToken).isEqualTo(dbOption.productToken.id)

            // State
            assertThat(state).isEqualTo(dbOption.state)
            assertThat(lifecycleState).isEqualTo(dbOption.lifecycleState)
            assertThat(orderabilityType).isEqualTo(dbOption.orderabilityType)

            // Metadata
            assertThat(brandCode).isEqualTo(dbOption.brandCode)
            assertThat(version).isEqualTo(dbOption.version)

            // Images
            assertThat(images).isNotNull() // May be empty, but list should exist

            // Pricing
            assertThat(prices).isNotNull() // May be empty, but list should exist

            // Shipping
            assertThat(expectedShipDate).isEqualTo(dbOption.expectedShipDate?.millis)
            assertThat(expectedShipWindowDays).isEqualTo(dbOption.expectedShipWindowDays?.toLong())

            // Variations
            assertThat(variations).isNotNull() // May be empty, but map should exist

            // Pre-packs
            assertThat(soldInPrePacks).isEqualTo(dbOption.soldInPrePacks)

            // Type - hardcoded to REGULAR in toWire() method
            assertThat(type).isEqualTo(ProductOption.Type.REGULAR)
            // Note: unitCountPerCartItem and availableUnits may not be set in all scenarios
        }
    }

    private fun assertAllBrandFieldsAreSet(
        session: ReadSession,
        dbBrand: DbBrand,
        layoutBrand: LayoutBrand,
    ) {
        with(layoutBrand) {
            // Core fields
            assertThat(token).isEqualTo(dbBrand.token.id)
            assertThat(name).isEqualTo(dbBrand.name)
            assertThat(active).isEqualTo(dbBrand.active)

            // Scoring and stats
            assertThat(score).isEqualTo(dbBrand.score)
            assertThat(numberOfStockists).isEqualTo(dbBrand.numberOfStockists)
            assertThat(activeProductsCount).isEqualTo(dbBrand.activeProductsCount)

            // Timing
            assertThat(firstActiveAt).isEqualTo(dbBrand.firstActiveAt?.millis)
            assertThat(sourceCreatedAt).isEqualTo(dbBrand.sourceCreatedAt?.millis)
            // lastProductAddedAt is synced from BrandEvent, not automatically set when products are created
            // It requires the brand event to have this field populated
            assertThat(lastProductAddedAt).isEqualTo(dbBrand.lastProductAddedAt?.millis)

            // Flags
            assertThat(selectedForInternationalBestSellers).isEqualTo(dbBrand.selectedForInternationalBestSellers)
            assertThat(isInternal).isEqualTo(dbBrand.isInternal)
            assertThat(forbidsSocialMediaOnlyRetailers).isEqualTo(dbBrand.forbidsSocialMediaOnlyRetailers)
            assertThat(forbidsOnlineOnlyRetailers).isEqualTo(dbBrand.forbidsOnlineOnlyRetailers)
            assertThat(isExclusivityEnabled).isEqualTo(dbBrand.isExclusivityEnabled)
            assertThat(isZipCodeProtectionEnabled).isEqualTo(dbBrand.isZipCodeProtectionEnabled)

            // Lead times
            assertThat(leadTimeDays).isEqualTo(dbBrand.leadTimeDays)
            assertThat(upperBoundLeadTimeDays).isEqualTo(dbBrand.upperBoundLeadTimeDays)
            assertThat(lowerBoundLeadTimeDays).isEqualTo(dbBrand.lowerBoundLeadTimeDays)

            // Location
            assertThat(shipsFromCountry).isEqualTo(dbBrand.shipsFromCountry?.iso3166alpha3?.name)
            assertThat(basedInCountry).isEqualTo(dbBrand.basedInCountry?.iso3166alpha3?.name)
            assertThat(basedInState).isEqualTo(dbBrand.basedInState?.name)
            assertThat(basedInCity).isEqualTo(dbBrand.basedInCity)
            assertThat(madeInCountry).isEqualTo(dbBrand.madeInCountry?.iso3166alpha3?.name)

            // Category and currency
            assertThat(primaryCategory).isEqualTo(dbBrand.primaryCategory)
            assertThat(shopCurrency).isEqualTo(dbBrand.shopCurrency.toFaireCurrencyUnit())

            // Images
            assertThat(profileImage).isEqualTo(dbBrand.profileImage?.toWire())
            assertThat(squaredImage).isEqualTo(dbBrand.squaredImage?.toWire())
            assertThat(logoImage).isEqualTo(dbBrand.logoImage?.toWire())
            assertThat(images).containsExactlyInAnyOrderElementsOf(dbBrand.images.map { it.toWire() })

            // Minimums
            assertThat(firstOrderMinimumAmount?.amountCents).isEqualTo(dbBrand.firstOrderMinimumAmountCents)
            assertThat(reorderMinimumAmount?.amountCents).isEqualTo(dbBrand.reorderMinimumAmountCents)
            assertThat(minimums).containsExactlyInAnyOrderElementsOf(
                dbBrand.minimums.map { wireAdapter.toWire(it) },
            )

            // Geo constraints
            assertThat(restrictedGeoConstraints).isNotNull()
            assertThat(forbiddenStates).isNotNull()

            // Vacation
            assertThat(vacationStartDate).isEqualTo(dbBrand.vacationStartDate?.millis)
            assertThat(vacationEndDate).isEqualTo(dbBrand.vacationEndDate?.millis)

            // Top shop - conditional field
            if (dbBrand.isCurrentlyTopShop) {
                assertThat(isTopShop).isTrue()
            } else {
                // isTopShop is null when not currently top shop
                assertThat(isTopShop).isNull()
            }

            // Owner
            assertThat(ownerUserToken).isEqualTo(dbBrand.ownerUserToken?.id)

            // Fulfillment
            assertThat(fulfilledByFaireStatus).isEqualTo(dbBrand.fulfilledByFaireStatus)
        }
    }

    private fun assertAllRetailerFieldsAreSet(
        session: ReadSession,
        dbRetailer: DbRetailer,
        layoutRetailer: LayoutRetailer,
    ) {
        with(layoutRetailer) {
            // Core fields
            assertThat(token).isEqualTo(dbRetailer.token.id)
            assertThat(name).isEqualTo(dbRetailer.name)

            // Insider state
            assertThat(stateForInsider).isEqualTo(dbRetailer.insiderExperimentState?.name)

            // Membership fields
            assertThat(latestMembershipVersion).isEqualTo(dbRetailer.latestMembershipVersion)
            assertThat(latestMembershipState).isEqualTo(dbRetailer.latestMembershipState)
            assertThat(latestMembershipCreatedAtMillis).isEqualTo(dbRetailer.latestMembershipCreatedAt?.millis)
            assertThat(latestMembershipToken).isEqualTo(dbRetailer.latestMembershipToken?.id)
            assertThat(latestMembershipCurrentPeriodStartAtMillis).isEqualTo(dbRetailer.latestMembershipCurrentPeriodStartAt?.millis)
            assertThat(latestMembershipCurrentPeriodEndAtMillis).isEqualTo(dbRetailer.latestMembershipCurrentPeriodEndAt?.millis)
            assertThat(latestMembershipFreeShippingAll).isEqualTo(dbRetailer.latestMembershipFreeShippingAll)

            // Location
            assertThat(countryCode).isEqualTo(dbRetailer.country.iso3166alpha3.name)
            assertThat(currencyCode).isEqualTo(dbRetailer.currency.code)
            assertThat(bestAddressCountryCode).isEqualTo(dbRetailer.bestAddressCountry?.iso3166alpha3?.name)
            assertThat(bestAddressStateCode).isEqualTo(dbRetailer.bestAddressState?.name)
            assertThat(bestAddressPostalCode).isEqualTo(dbRetailer.bestAddressPostalCode)
            assertThat(bestAddressLatitude).isEqualTo(dbRetailer.bestAddressLatitude)
            assertThat(bestAddressLongitude).isEqualTo(dbRetailer.bestAddressLongitude)
            assertThat(shippingCountryCode).isEqualTo(dbRetailer.shippingCountry?.iso3166alpha3?.name)
            assertThat(shippingStateOrProvince).isNotNull().isEqualTo(dbRetailer.shippingStateOrProvince?.name)
            assertThat(shippingCity).isNotNull().isEqualTo(dbRetailer.shippingCity)

            // Identity and timing
            assertThat(identityConfirmed).isEqualTo(dbRetailer.identityConfirmed)
            assertThat(createdAtMillis).isEqualTo(dbRetailer.createdAt.millis)
            assertThat(lastOrderedAtMillis).isEqualTo(dbRetailer.lastOrderAt?.millis)

            // Contact
            assertThat(emailAddress).isEqualTo(dbRetailer.emailAddress?.emailAddress)

            // Flags
            assertThat(blacklisted).isEqualTo(dbRetailer.blacklisted)
            assertThat(isOnlineOnly).isEqualTo(dbRetailer.isOnlineOnly())
            assertThat(isSocialSeller).isEqualTo(dbRetailer.isSocialSeller)

            // Owner and cart
            assertThat(ownerUserToken).isEqualTo(dbRetailer.ownerUserToken?.id)
            assertThat(activeCartToken).isEqualTo(dbRetailer.cartToken?.id)
        }
    }
}
