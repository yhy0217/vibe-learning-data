package com.faire.layout.replication

import com.faire.address.Country
import com.faire.address.GeoConstraints.EUROPE_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.address.LegacyStateOrProvince
import com.faire.address.RetailerRegions.EU_RETAILER_REGION
import com.faire.address.RetailerRegions.USA_RETAILER_REGION
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.AddressQueries
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrandTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.brand.tags.BrandTag
import com.faire.proto.data.Address
import com.faire.proto.data.Badge
import com.faire.proto.data.Brand
import com.faire.proto.data.Brand.PrimaryCategory.APPAREL
import com.faire.proto.data.Brand.PrimaryCategory.HOME_DECOR
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.DESKTOP
import com.faire.proto.data.Image.Type.MOBILE
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val SHIPS_FROM_POSTAL_CODE = "M5V 2T6"
private const val BRAND_URL = "https://example.com/brand"

private val SMALL_BATCH_TAG = BrandTag(
    token = "tag_small_batch",
    tagType = BrandTag.TagType.PRACTICES,
    tagDefinition = BrandTag.TagDefinition.SMALL_BATCH,
)
private val WOMEN_OWNED_TAG = BrandTag(
    token = "tag_women_owned",
    tagType = BrandTag.TagType.IDENTITY,
    tagDefinition = BrandTag.TagDefinition.WOMEN_OWNED,
)
private val BLACK_OWNED_TAG = BrandTag(
    token = "tag_black_owned",
    tagType = BrandTag.TagType.IDENTITY,
    tagDefinition = BrandTag.TagDefinition.BLACK_OWNED,
)
private val BRAND_TAGS = setOf(SMALL_BATCH_TAG, WOMEN_OWNED_TAG, BLACK_OWNED_TAG)

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `upserting brands works correctly`() {
        val originalEvent = testSetupHelper.createBrand(
            restrictedGeoConstraints = listOf(EUROPE_GEOCONSTRAINT, USA_GEOCONSTRAINT),
            forbiddenStates = listOf("FL"),
            existingUserToken = "u_testUserToken".toToken(),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, originalEvent.token)
            assertThat(dbBrand.name).startsWith("Brand ")
            assertThat(dbBrand.minimums).hasSize(1)
            assertThat(dbBrand.score).isEqualTo(100)
            assertThat(dbBrand.activeProductsCount).isEqualTo(1)
            assertThat(dbBrand.squaredImage).isNotNull()
            assertThat(dbBrand.primaryCategory).isEqualTo(HOME_DECOR)
            assertThat(dbBrand.isCurrentlyTopShop).isFalse()
            assertThat(dbBrand.isExclusivityEnabled).isFalse()
        }

        testSetupHelper.updateBrand(originalEvent.token) { event ->
            event.copy(
                name = "New Name Brand",
                forbiddenStates = listOf("CA", "OR", "WA"),
                activeProductsCount = 20L,
                primaryCategory = APPAREL,
                isCurrentlyTopShop = true,
                isExclusivityEnabled = true,
                vacationStartDate = clock.currentDateTime(),
                vacationEndDate = clock.currentDateTime().plusDays(1),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, originalEvent.token)
            assertThat(dbBrand.name).isEqualTo("New Name Brand")
            assertThat(dbBrand.minimums).hasSize(1)

            assertThat(dbBrand.score).isEqualTo(100)
            assertThat(dbBrand.activeProductsCount).isEqualTo(20)
            assertThat(dbBrand.squaredImage).isNotNull()
            assertThat(dbBrand.primaryCategory).isEqualTo(APPAREL)
            assertThat(dbBrand.isCurrentlyTopShop).isTrue()
            assertThat(dbBrand.isExclusivityEnabled).isTrue()
            assertThat(dbBrand.vacationStartDate).isEqualTo(clock.currentDateTime())
            assertThat(dbBrand.vacationEndDate).isEqualTo(clock.currentDateTime().plusDays(1))
            assertThat(dbBrand.ownerUserToken?.id).isEqualTo("u_testUserToken")
        }
    }

    @Test
    fun `consumer can handle events with no currency in the minimums`() {
        val originalEvent = testSetupHelper.createBrand(
            minimums = listOf(Brand.Minimum(retailerRegion = USA_RETAILER_REGION, country = USA.name)),
        )
        testSetupHelper.updateBrand(originalEvent.token) { event ->
            event.copy(name = "New Name Brand")
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, originalEvent.token)
            assertThat(dbBrand.name).isEqualTo("New Name Brand")
            assertThat(dbBrand.minimums).isEmpty()
        }
    }

    @Test
    fun `consumer can handle events with minimum missing an amountCents field`() {
        val noReorderMinimumBrandEvent = testSetupHelper.createBrand(
            minimums = listOf(
                Brand.Minimum(
                    retailerRegion = USA_RETAILER_REGION,
                    country = USA.name,
                    firstOrderMinimum = moneyOf(100_00, USD),
                ),
            ),
        )
        val noFirstOrderMinimumBrandEvent = testSetupHelper.createBrand(
            minimums = listOf(
                Brand.Minimum(
                    retailerRegion = USA_RETAILER_REGION,
                    country = USA.name,
                    reorderMinimum = moneyOf(50_00, USD),
                ),
            ),
        )
        val noCountryBrandEvent = testSetupHelper.createBrand(
            minimums = listOf(
                Brand.Minimum(
                    retailerRegion = EU_RETAILER_REGION,
                    reorderMinimum = moneyOf(50_00, USD),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            for (token in (listOf(noReorderMinimumBrandEvent.token, noFirstOrderMinimumBrandEvent.token))) {
                val dbBrand = findBrandByToken(session, token)
                assertThat(dbBrand.minimums).hasSize(1)
                assertThat(dbBrand.minimums).allMatch { it.cid.countryString == USA.name }
                assertThat(dbBrand.minimums.single().brand).isEqualTo(dbBrand)
            }

            // ServiceEventFixture.createBrand creates a brand minimum using the USA retailer region if it's not included
            val noCountryMinimums = findBrandByToken(session, noCountryBrandEvent.token).minimums
            assertThat(noCountryMinimums.map { it.cid.countryString }).containsExactlyInAnyOrder("", Country.USA.name)
        }
    }

    @Test
    fun `squared image can be updated and deleted`() {
        val brandEvent = testSetupHelper.createBrand()

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.squaredImage).isNotNull()
            assertThat(dbBrand.squaredImage!!.url).isEqualTo(brandEvent.squaredImage!!.url)
        }

        val newSquaredImageUrl = "https://cdn.faire.com/images/new"
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(
                squaredImage = brandEvent.squaredImage!!.copy(
                    url = newSquaredImageUrl,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.squaredImage).isNotNull()
            assertThat(dbBrand.squaredImage!!.url).isEqualTo(newSquaredImageUrl)
        }

        testSetupHelper.updateBrand(brandEvent.token) {
            it.copy(squaredImage = null)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.squaredImage).isNull()
        }
    }

    @Test
    fun `profile image can be updated and deleted`() {
        val brandEvent = testSetupHelper.createBrand()

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            val imageUrl = "https://cdn.faire.com/brands/profile-images/${brandEvent.token}"
            assertThat(dbBrand.profileImage).isNotNull()
            assertThat(dbBrand.profileImage!!.url).isEqualTo(imageUrl)
        }

        val newSquaredImageUrl = "https://cdn.faire.com/images/new"
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(
                profileImage = brandEvent.profileImage!!.copy(
                    url = newSquaredImageUrl,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.profileImage).isNotNull()
            assertThat(dbBrand.profileImage!!.url).isEqualTo(newSquaredImageUrl)
        }

        testSetupHelper.updateBrand(brandEvent.token) {
            it.copy(profileImage = null)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.profileImage).isNull()
        }
    }

    @Test
    fun `squared images can be shared between two brands`() {
        // Some tests in staging share brands' images between test brands because of hard-coded front end code.
        // (e.g. https://github.com/Faire/admin/blob/f7cb0657d9291f54f36645378cae44b20d7a3d53/src/views/brand/create-brand-v2/templates/base.ts#L21
        // and https://github.com/Faire/web-retailer/blob/2430e66c35bc1ff6a47ec7ea2d37ab891c9c57f0/src/views/brand/__stories__/brandResponseArray.ts#L744)
        // This shouldn't happen in prod, but backend owns the data so we just sync what we get
        val sharedImageToken = Token.generate<IMAGE>().id

        val brandEvent = testSetupHelper.createBrand(
            squaredImage = Image(
                token = sharedImageToken,
                url = "https://cdn.faire.com/brands/squared-images/image.bmp",
            ),
        )

        val brandEvent2 = testSetupHelper.createBrand(
            squaredImage = brandEvent.squaredImage,
        )

        assertThat(brandEvent2.squaredImage).isEqualTo(brandEvent.squaredImage)
        transactor.callPrimaryReadOnly { session ->
            val squaredImage1 = findBrandByToken(session, brandEvent.token).squaredImage!!
            val squaredImage2 = findBrandByToken(session, brandEvent2.token).squaredImage!!
            assertThat(squaredImage1.token.id)
                .isEqualTo(squaredImage2.token.id)
                .isEqualTo(sharedImageToken)
            assertThat(squaredImage1.url)
                .isEqualTo(squaredImage2.url)
                .isEqualTo("https://cdn.faire.com/brands/squared-images/image.bmp")
        }

        assertThat(testSetupHelper.createBrand(squaredImage = null).squaredImage).isNull()
    }

    @Test
    fun `squared image and profile image can be shared and updating one does not delete the other`() {
        val sharedImageToken = Token.generate<IMAGE>()
        val sharedImageUrl = "https://cdn.faire.com/brands/squared-images/image.bmp"

        val brandEvent = testSetupHelper.createBrand(
            squaredImage = Image(
                token = sharedImageToken.id,
                url = sharedImageUrl,
            ),
            profileImage = Image(
                token = sharedImageToken.id,
                url = sharedImageUrl,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.squaredImage!!.token)
                .isEqualTo(dbBrand.profileImage!!.token)
                .isEqualTo(sharedImageToken)
            assertThat(dbBrand.squaredImage!!.url)
                .isEqualTo(dbBrand.profileImage!!.url)
                .isEqualTo(sharedImageUrl)
        }

        // Make sure updating `profileImage` to a new image doesn't break

        val newProfileImageToken = Token.generate<IMAGE>()
        val newProfileImageUrl = "https://cdn.faire.com/brands/profile-images/image.bmp"

        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(profileImage = Image(token = newProfileImageToken.id, url = newProfileImageUrl))
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.squaredImage!!.token).isEqualTo(sharedImageToken)
            assertThat(dbBrand.profileImage!!.token).isEqualTo(newProfileImageToken)

            assertThat(dbBrand.squaredImage!!.url).isEqualTo(sharedImageUrl)
            assertThat(dbBrand.profileImage!!.url).isEqualTo(newProfileImageUrl)
        }

        // Reset the two images to be the same again
        // Then make sure updating `squaredImage` to a new image doesn't break

        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(squaredImage = event.profileImage)
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.squaredImage!!.token)
                .isEqualTo(dbBrand.profileImage!!.token)
                .isEqualTo(newProfileImageToken)
            assertThat(dbBrand.squaredImage!!.url)
                .isEqualTo(dbBrand.profileImage!!.url)
                .isEqualTo(newProfileImageUrl)
        }

        val newSquaredImageToken = Token.generate<IMAGE>()
        val newSquaredImageUrl = "https://cdn.faire.com/brands/squared-images/image.bmp"

        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(
                squaredImage = Image(token = newSquaredImageToken.id, url = newSquaredImageUrl),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.squaredImage!!.token).isEqualTo(newSquaredImageToken)
            assertThat(dbBrand.profileImage!!.token).isEqualTo(newProfileImageToken)

            assertThat(dbBrand.squaredImage!!.url).isEqualTo(newSquaredImageUrl)
            assertThat(dbBrand.profileImage!!.url).isEqualTo(newProfileImageUrl)
        }
    }

    @Test
    fun `images can be updated and deleted`() {
        val image0 = testSetupHelper.createImage(
            tags = listOf("Hello World", "Good Night Moon", "Mobile"),
            width = 100L,
            height = 200L,
            type = MOBILE,
        )
        val image2 = testSetupHelper.createImage(
            tags = listOf("Pikachu", "Mobile"),
            width = 300L,
            height = 400L,
            type = MOBILE,
        )

        val initialImages = setOf(
            image0,
            testSetupHelper.createImage(
                width = 300L,
                height = 400L,
                type = MOBILE,
            ),
            image2,
        )

        val image3 = testSetupHelper.createImage()

        val updatedImages = setOf(
            image2.copy(
                tags = listOf("Hello Kitty", "Desktop"),
                width = 500L,
                height = 600L,
                type = DESKTOP,
            ),
            image0,
            image3,
        )

        val brandEvent = testSetupHelper.createBrand(images = initialImages)

        testSetupHelper.updateBrand(brandEvent.token) {
            it.copy(images = updatedImages)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.images).hasSize(3)

            with(dbBrand.images.single { it.url == image0.url }) {
                assertThat(token.id).startsWith(TokenType.IMAGE.prefix)
                assertThat(width).isEqualTo(100L)
                assertThat(height).isEqualTo(200L)
                assertThat(tags).containsExactlyInAnyOrder("Hello World", "Good Night Moon", "Mobile")
                assertThat(type).isEqualTo(Image.Type.MOBILE)
            }

            with(dbBrand.images.single { it.url == image2.url }) {
                assertThat(token.id).startsWith(TokenType.IMAGE.prefix)
                assertThat(width).isEqualTo(500L)
                assertThat(height).isEqualTo(600L)
                assertThat(tags).containsExactlyInAnyOrder("Hello Kitty", "Desktop")
                assertThat(type).isEqualTo(Image.Type.DESKTOP)
            }

            with(dbBrand.images.single { it.url == image3.url }) {
                assertThat(token.id).startsWith(TokenType.IMAGE.prefix)
                assertThat(width).isNull()
                assertThat(height).isNull()
                assertThat(tags).isEmpty()
                assertThat(type).isNull()
            }
        }
    }

    @Test
    fun `brand event with geo restrictions is consumed correctly`() {
        // Create initial brand with EU and USA restrictions
        val brandEvent = testSetupHelper.createBrand(
            restrictedGeoConstraints = listOf(EUROPE_GEOCONSTRAINT, USA_GEOCONSTRAINT),
            forbiddenStates = listOf(LegacyStateOrProvince.ND.name, LegacyStateOrProvince.NY.name),
        )

        // Verify initial restrictions
        transactor.callPrimaryReadOnly { session ->
            val restrictions = BrandQueries.findByToken(session, brandEvent.token).restrictedGeos

            // Should have 4 restrictions: EU, USA, ND, NY
            assertThat(restrictions).hasSize(4)

            // Verify geo constraints
            assertThat(restrictions.mapNotNull { it.geoConstraint }).containsExactlyInAnyOrder(
                EUROPE_GEOCONSTRAINT,
                USA_GEOCONSTRAINT,
            )
            assertThat(restrictions.mapNotNull { it.state }).containsExactlyInAnyOrder(
                LegacyStateOrProvince.ND,
                LegacyStateOrProvince.NY,
            )
        }

        // Update brand to have different restrictions
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(
                restrictedGeoConstraints = listOf(USA_GEOCONSTRAINT), // Remove EU restriction
                forbiddenStates = listOf(LegacyStateOrProvince.FL.name, LegacyStateOrProvince.TX.name), // Change state restrictions
            )
        }

        // Verify updated restrictions
        transactor.callPrimaryReadOnly { session ->
            val restrictions = BrandQueries.findByToken(session, brandEvent.token).restrictedGeos

            // Should have 3 restrictions: USA, FL, TX
            assertThat(restrictions).hasSize(3)

            // Verify geo constraints
            assertThat(restrictions.mapNotNull { it.geoConstraint }).containsExactlyInAnyOrder(
                USA_GEOCONSTRAINT,
            )
            assertThat(restrictions.mapNotNull { it.state }).containsExactlyInAnyOrder(
                LegacyStateOrProvince.FL,
                LegacyStateOrProvince.TX,
            )
        }

        // Update brand to remove all restrictions
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(
                restrictedGeoConstraints = listOf(),
                forbiddenStates = listOf(),
            )
        }

        // Verify all restrictions are removed
        transactor.callPrimaryReadOnly { session ->
            val restrictions = BrandQueries.findByToken(session, brandEvent.token).restrictedGeos

            assertThat(restrictions).isEmpty()
        }
    }

    @Test
    fun `based in city can be updated`() {
        val brandEvent = testSetupHelper.createBrand(
            basedInCity = "San Francisco",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.basedInCity).isEqualTo("San Francisco")
        }
    }

    @Test
    fun `logo image can be updated and deleted`() {
        val logoImage = Image(
            token = Token.generate<IMAGE>().id,
            url = "https://cdn.faire.com/brands/logo-images/logo.png",
        )
        val brandEvent = testSetupHelper.createBrand(
            logoImage = logoImage,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.logoImage).isNotNull()
            assertThat(dbBrand.logoImage!!.url).isEqualTo(logoImage.url)
        }

        val newLogoImageUrl = "https://cdn.faire.com/brands/logo-images/new-logo.png"
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(
                logoImage = logoImage.copy(url = newLogoImageUrl),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.logoImage).isNotNull()
            assertThat(dbBrand.logoImage!!.url).isEqualTo(newLogoImageUrl)
        }

        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(
                logoImage = null,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.logoImage).isNull()
        }
    }

    @Test
    fun `fulfilled by faire status is correctly replicated`() {
        val brandToken = Token.generate<BRAND>()
        val brandEvent = testSetupHelper.createBrand(
            token = brandToken,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        clock.advance(3, TimeUnit.HOURS)

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.fulfilledByFaireStatus)
                .isEqualTo(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        }
    }

    @Test
    fun `fulfilled by faire status defaults to NOT_ENROLLED when not specified`() {
        val brandEvent = testSetupHelper.createBrand()
        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.fulfilledByFaireStatus)
                .isEqualTo(FulfilledByFaireStatusType.NOT_ENROLLED)
        }
    }

    @Test
    fun `forbidsBusinessUseBuyers is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand(forbidsBusinessUseBuyers = true)

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.forbidsBusinessUseBuyers).isTrue()
        }
    }

    @Test
    fun `forbidsBusinessUseBuyers defaults to false when absent from BrandEvent`() {
        val brandEvent = testSetupHelper.createBrand(forbidsBusinessUseBuyers = null)

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.forbidsBusinessUseBuyers).isFalse()
        }
    }

    @Test
    fun `forceEnableFaireDirect is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(forceEnableFaireDirect = true)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.forceEnableFaireDirect).isTrue()
        }
    }

    @Test
    fun `forceEnableFaireDirect is null when absent from BrandEvent`() {
        val brandEvent = testSetupHelper.createBrand()

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.forceEnableFaireDirect).isNull()
        }
    }

    @Test
    fun `tokenAlias is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand(tokenAlias = "cool-brand")

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.tokenAlias).isEqualTo("cool-brand")
        }
    }

    @Test
    fun `tokenAlias is null when absent from BrandEvent`() {
        val brandEvent = testSetupHelper.createBrand()

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.tokenAlias).isNull()
        }
    }

    @Test
    fun `state defaults to NEW for inactive brand`() {
        val brandEvent = testSetupHelper.createBrand(active = false)

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.state).isEqualTo(Brand.State.NEW)
        }
    }

    @Test
    fun `state is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand(active = false)

        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(state = Brand.State.PROFILE_ACTIVATED)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.state).isEqualTo(Brand.State.PROFILE_ACTIVATED)
        }
    }

    @Test
    fun `description is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(description = "Handcrafted ceramics from Vermont")
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.description).isEqualTo("Handcrafted ceramics from Vermont")
        }
    }

    @Test
    fun `description is null when absent from BrandEvent`() {
        val brandEvent = testSetupHelper.createBrand()

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.description).isNull()
        }
    }

    @Test
    fun `ships-from address is replicated and linked to the brand`() {
        val shipsFromAddress = Address(
            token = Token.generate<ADDRESS>().id,
            country = Country.CAN.name,
            postalCode = SHIPS_FROM_POSTAL_CODE,
            city = "Toronto",
        )
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event -> event.copy(shipsFromAddress = shipsFromAddress) }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.shipsFromAddressToken?.id).isEqualTo(shipsFromAddress.token)
            with(AddressQueries.findAddressProtoOrNull(session, dbBrand.shipsFromAddressToken)!!) {
                assertThat(country).isEqualTo(Country.CAN.name)
                assertThat(postalCode).isEqualTo(SHIPS_FROM_POSTAL_CODE)
                assertThat(city).isEqualTo("Toronto")
            }
        }
    }

    @Test
    fun `ships-from address link is cleared when the brand event no longer carries one`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(
                shipsFromAddress = Address(
                    token = Token.generate<ADDRESS>().id,
                    country = Country.CAN.name,
                    postalCode = SHIPS_FROM_POSTAL_CODE,
                ),
            )
        }
        testSetupHelper.updateBrand(brandEvent.token) { event -> event.copy(shipsFromAddress = null) }

        transactor.callPrimaryReadOnly { session ->
            assertThat(findBrandByToken(session, brandEvent.token).shipsFromAddressToken).isNull()
        }
    }

    @Test
    fun `hideChat is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event -> event.copy(hideChat = true) }

        transactor.callPrimaryReadOnly { session ->
            assertThat(findBrandByToken(session, brandEvent.token).hideChat).isTrue()
        }
    }

    @Test
    fun `vacationBannerText is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(vacationBannerText = "On vacation until next week")
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.vacationBannerText).isEqualTo("On vacation until next week")
        }
    }

    @Test
    fun `vacation bannerText takes precedence over flat vacationBannerText`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(
                vacationBannerText = "Flat banner text",
                vacation = event.vacation?.copy(bannerText = "Nested banner text"),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.vacationBannerText).isEqualTo("Nested banner text")
        }
    }

    @Test
    fun `instagramHandle is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(instagramHandle = "handcrafted_ceramics")
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.instagramHandle).isEqualTo("handcrafted_ceramics")
        }
    }

    @Test
    fun `videoUrl is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(videoUrl = "https://example.com/brand-video.mp4")
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.videoUrl).isEqualTo("https://example.com/brand-video.mp4")
        }
    }

    @Test
    fun `creationYear is synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(creationYear = 1998)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.creationYear).isEqualTo(1998)
        }
    }

    @Test
    fun `badges are synced from BrandEvent to DbBrand in order`() {
        val brandEvent = testSetupHelper.createBrand()
        val firstBadge = Badge(type = Badge.Type.ALLURE)
        val secondBadge = Badge(type = Badge.Type.BON_APPETIT)
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(badges = listOf(firstBadge, secondBadge))
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.badges).containsExactly(firstBadge, secondBadge)
        }
    }

    @Test
    fun `badges are exposed on toWire as LayoutBrand badges in order`() {
        val brandEvent = testSetupHelper.createBrand()
        val firstBadge = Badge(type = Badge.Type.ALLURE)
        val secondBadge = Badge(type = Badge.Type.BON_APPETIT)
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(badges = listOf(firstBadge, secondBadge))
        }

        transactor.callPrimaryReadOnly { session ->
            val layoutBrand = findBrandByToken(session, brandEvent.token).toWire(wireAdapter)
            assertThat(layoutBrand.badges).containsExactly(firstBadge, secondBadge)
        }
    }

    @Test
    @Suppress("DoNotUseNativeQueries")
    fun `a brand whose badges column holds no list loads and serves empty badges`() {
        val brandEvent = testSetupHelper.createBrand()
        // The column is NOT NULL DEFAULT '[]', so a SQL NULL cannot be stored. A JSON null is deserialized to a null
        // backing field exactly as JsonMessageType does for a SQL NULL, which is what a row without the column's
        // value used to look like.
        transactor.callPrimary { session ->
            session.hibernateSession()
                .createNativeQuery("UPDATE brands SET badges = 'null' WHERE token = :token")
                .setParameter("token", brandEvent.token.id)
                .executeUpdate()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.badges).isEmpty()
            assertThat(dbBrand.toWire(wireAdapter).badges).isEmpty()
        }
    }

    @Test
    fun `url, acceptsReturns and brandTags are synced from BrandEvent to DbBrand`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(url = BRAND_URL, acceptsReturns = true, brandTags = BRAND_TAGS)
        }

        transactor.callPrimaryReadOnly { session ->
            with(findBrandByToken(session, brandEvent.token)) {
                assertThat(url).isEqualTo(BRAND_URL)
                assertThat(acceptsReturns).isTrue()
                assertThat(brandTags).containsExactly(SMALL_BATCH_TAG, WOMEN_OWNED_TAG, BLACK_OWNED_TAG)
            }
        }
    }

    @Test
    fun `a BrandEvent without acceptsReturns clears the stored acceptsReturns`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event -> event.copy(acceptsReturns = true) }
        testSetupHelper.updateBrand(brandEvent.token) { event -> event.copy(acceptsReturns = null) }

        transactor.callPrimaryReadOnly { session ->
            assertThat(findBrandByToken(session, brandEvent.token).acceptsReturns).isNull()
        }
    }

    @Test
    fun `url, acceptsReturns and brandTags are exposed on toWire as LayoutBrand fields`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(url = BRAND_URL, acceptsReturns = false, brandTags = BRAND_TAGS)
        }

        transactor.callPrimaryReadOnly { session ->
            with(findBrandByToken(session, brandEvent.token).toWire(wireAdapter)) {
                assertThat(url).isEqualTo(BRAND_URL)
                assertThat(acceptsReturns).isFalse()
                assertThat(brandTags).containsExactly(SMALL_BATCH_TAG, WOMEN_OWNED_TAG, BLACK_OWNED_TAG)
            }
        }
    }

    @Test
    fun `url, acceptsReturns and brandTags are empty on toWire when absent from BrandEvent`() {
        val brandEvent = testSetupHelper.createBrand()

        transactor.callPrimaryReadOnly { session ->
            with(findBrandByToken(session, brandEvent.token).toWire(wireAdapter)) {
                assertThat(url).isNull()
                assertThat(acceptsReturns).isNull()
                assertThat(brandTags).isEmpty()
            }
        }
    }

    @Test
    fun `storyImages are synced from BrandEvent to DbBrand in order`() {
        val brandEvent = testSetupHelper.createBrand()
        val firstStoryImage = testSetupHelper.createImage()
        val secondStoryImage = testSetupHelper.createImage()
        val thirdStoryImage = testSetupHelper.createImage()

        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(storyImages = listOf(firstStoryImage, secondStoryImage, thirdStoryImage))
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.storyImages.map { it.token.id }).containsExactly(
                firstStoryImage.token,
                secondStoryImage.token,
                thirdStoryImage.token,
            )
        }

        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(storyImages = listOf(firstStoryImage, thirdStoryImage))
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.storyImages.map { it.token.id }).containsExactly(
                firstStoryImage.token,
                thirdStoryImage.token,
            )
        }
    }

    @Test
    fun `storyImages are reordered without changing which images are present`() {
        val brandEvent = testSetupHelper.createBrand()
        val first = testSetupHelper.createImage()
        val second = testSetupHelper.createImage()
        val third = testSetupHelper.createImage()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(storyImages = listOf(first, second, third))
        }

        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(storyImages = listOf(third, first, second))
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.storyImages.map { it.token.id }).containsExactly(third.token, first.token, second.token)
        }
    }

    @Test
    fun `a story image repeated in the event is kept at both positions`() {
        val brandEvent = testSetupHelper.createBrand()
        val first = testSetupHelper.createImage()
        val second = testSetupHelper.createImage()

        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(storyImages = listOf(first, second, first))
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = findBrandByToken(session, brandEvent.token)
            assertThat(dbBrand.storyImages.map { it.token.id }).containsExactly(first.token, second.token, first.token)
        }
    }

    @Test
    fun `storyImages are exposed on toWire as LayoutBrand storyImages in order`() {
        val brandEvent = testSetupHelper.createBrand()
        val first = testSetupHelper.createImage()
        val second = testSetupHelper.createImage()
        testSetupHelper.updateBrand(brandEvent.token) { event ->
            event.copy(storyImages = listOf(second, first))
        }

        transactor.callPrimaryReadOnly { session ->
            val layoutBrand = findBrandByToken(session, brandEvent.token).toWire(wireAdapter)
            assertThat(layoutBrand.storyImages.map { it.token }).containsExactly(second.token, first.token)
        }
    }

    private fun findBrandByToken(session: ReadSession, brandToken: Token<BRAND>): DbBrand {
        return session.createYawnCriteria(DbBrandTable) { brands ->
            addEq(brands.token, brandToken)
        }.uniqueResult()!!
    }
}
