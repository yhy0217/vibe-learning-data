package com.faire.product_detail_page

import com.faire.brand.Badges
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_detail_page.LayoutBrandToBrandConverter.toBrandProto
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Address
import com.faire.proto.data.Badge
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandReviewsSummary
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.layout.LayoutBrand
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BRAND_TOKEN = "b_1"
private const val OWNER_USER_TOKEN = "u_1"
private const val OWNER_FIRST_NAME = "Ada"
private const val FIRST_ACTIVE_AT = 1_600_000_000_000L
private const val SOURCE_CREATED_AT = 1_500_000_000_000L
private const val LAST_PRODUCT_ADDED_AT = 1_700_000_000_000L
private const val VACATION_START = 1_710_000_000_000L
private const val VACATION_END = 1_720_000_000_000L

private val USA_MINIMUM = Brand.Minimum(
    firstOrderMinimum = FaireMoney(amountCents = 10_000L, currency = "USD"),
    reorderMinimum = FaireMoney(amountCents = 5_000L, currency = "USD"),
)

private val RESTRICTED_GEO = GeoConstraint(country = ISO3166Alpha3.CAN)

private val SHIPS_FROM_ADDRESS = Address(token = "a_1", country = "CAN", postalCode = "M5V 2T6")

private val BRAND_REVIEW_SUMMARY = BrandReviewsSummary(averageRating = 4.5f)

private fun fullyPopulatedLayoutBrand(): LayoutBrand {
    return LayoutBrand(
        token = BRAND_TOKEN,
        name = "Test Brand",
        active = true,
        score = 42L,
        firstActiveAt = FIRST_ACTIVE_AT,
        numberOfStockists = 7,
        selectedForInternationalBestSellers = true,
        isInternal = false,
        leadTimeDays = 10L,
        lowerBoundLeadTimeDays = 5L,
        upperBoundLeadTimeDays = 15L,
        shipsFromCountry = "USA",
        shipsFrom = "MEX",
        basedInCountry = "CAN",
        basedInState = "ON",
        basedInCity = "Toronto",
        madeInCountry = "FRA",
        forbidsSocialMediaOnlyRetailers = true,
        forbidsOnlineOnlyRetailers = true,
        forbidsBusinessUseBuyers = true,
        isExclusivityEnabled = true,
        isZipCodeProtectionEnabled = true,
        primaryCategory = Brand.PrimaryCategory.APPAREL,
        shopCurrency = CurrencyUnit.USD,
        activeProductsCount = 99L,
        profileImage = Image(token = "img_profile"),
        squaredImage = Image(token = "img_squared"),
        logoImage = Image(token = "img_logo"),
        images = listOf(Image(token = "img_1"), Image(token = "img_2")),
        firstOrderMinimumAmount = FaireMoney(amountCents = 10_000L, currency = "USD"),
        reorderMinimumAmount = FaireMoney(amountCents = 5_000L, currency = "USD"),
        minimums = listOf(USA_MINIMUM),
        restrictedGeoConstraints = listOf(RESTRICTED_GEO),
        forbiddenStates = listOf("CA", "NY"),
        vacationStartDate = VACATION_START,
        vacationEndDate = VACATION_END,
        vacationBannerText = "Back next week",
        isTopShop = true,
        lastProductAddedAt = LAST_PRODUCT_ADDED_AT,
        sourceCreatedAt = SOURCE_CREATED_AT,
        ownerUserToken = OWNER_USER_TOKEN,
        brandReviewSummary = BRAND_REVIEW_SUMMARY,
        hideChat = true,
        fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        forceEnableFaireDirect = true,
        tokenAlias = "test-brand",
        state = Brand.State.PROFILE_ACTIVATED,
        description = "A test brand",
        instagramHandle = "test_brand",
        videoUrl = "https://example.com/video",
        creationYear = 1998L,
        badges = listOf(
            Badge(type = Badge.Type.ALLURE, image = Image(url = "https://stale.example.com/allure.jpg")),
            Badge(type = Badge.Type.BON_APPETIT),
        ),
        storyImages = listOf(Image(token = "img_story_2"), Image(token = "img_story_1")),
    )
}

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutBrandToBrandConverterTest {
    @Test
    fun `maps identity and descriptive fields`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(token).isEqualTo(BRAND_TOKEN)
            assertThat(name).isEqualTo("Test Brand")
            assertThat(tokenAlias).isEqualTo("test-brand")
            assertThat(description).isEqualTo("A test brand")
            assertThat(state).isEqualTo(Brand.State.PROFILE_ACTIVATED)
            assertThat(active).isTrue()
            assertThat(isInternal).isFalse()
            assertThat(ownerUserToken).isEqualTo(OWNER_USER_TOKEN)
        }
    }

    @Test
    fun `maps instagramHandle, videoUrl and creationYear (int64)`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(instagramHandle).isEqualTo("test_brand")
            assertThat(videoUrl).isEqualTo("https://example.com/video")
            assertThat(creationYear).isEqualTo(1998L)
        }
    }

    @Test
    fun `serves the canonical image for each badge type rather than the stored one`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(badges).containsExactly(
                Badge(type = Badge.Type.ALLURE, image = Badges.imageFor(Badge.Type.ALLURE)),
                Badge(type = Badge.Type.BON_APPETIT, image = Badges.imageFor(Badge.Type.BON_APPETIT)),
            )
            assertThat(badges.first().image?.url).doesNotContain("stale.example.com")
        }
    }

    @Test
    fun `maps storyImages in order`() {
        assertThat(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS).storyImages)
            .containsExactly(Image(token = "img_story_2"), Image(token = "img_story_1"))
    }

    @Test
    fun `maps geography fields onto the differently named monolith fields`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(shipsFromCountry).isEqualTo("USA")
            assertThat(shipsFrom).isEqualTo("MEX")
            assertThat(basedIn).isEqualTo("CAN")
            assertThat(basedInState).isEqualTo("ON")
            assertThat(basedInCity).isEqualTo("Toronto")
            assertThat(madeIn).isEqualTo("FRA")
        }
    }

    @Test
    fun `maps retailer restriction fields`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(forbidsSocialMediaOnlyRetailers).isTrue()
            assertThat(forbidsOnlineOnlyRetailers).isTrue()
            assertThat(forbidsBusinessUseBuyers).isTrue()
            assertThat(brandExclusivityEnabled).isTrue()
            assertThat(zipCodeProtectionEnabled).isTrue()
            assertThat(forbiddenStates).containsExactly("CA", "NY")
            assertThat(restrictedGeoConstraints).containsExactly(RESTRICTED_GEO)
        }
    }

    @Test
    fun `maps lead time and merchandising fields`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(leadTimeDays).isEqualTo(10L)
            assertThat(lowerBoundLeadTimeDays).isEqualTo(5L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(15L)
            assertThat(score).isEqualTo(42L)
            assertThat(numberOfStockists).isEqualTo(7)
            assertThat(activeProductsCount).isEqualTo(99L)
            assertThat(selectedForInternationalBestSellers).isTrue()
            assertThat(isTopShop).isTrue()
            assertThat(primaryCategory).isEqualTo(Brand.PrimaryCategory.APPAREL)
            assertThat(fulfilledByFaireStatus).isEqualTo(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
            assertThat(forceEnableFaireDirect).isTrue()
            assertThat(hideChat).isTrue()
        }
    }

    @Test
    fun `maps money and currency fields`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(shopCurrency).isEqualTo(CurrencyUnit.USD)
            assertThat(firstOrderMinimumAmount).isEqualTo(FaireMoney(amountCents = 10_000L, currency = "USD"))
            assertThat(reorderMinimumAmount).isEqualTo(FaireMoney(amountCents = 5_000L, currency = "USD"))
            assertThat(minimums).containsExactly(USA_MINIMUM)
        }
    }

    @Test
    fun `maps the USA minimums onto the cents fields read by brand minimums`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(firstOrderMinimumAmountCents).isEqualTo(10_000L)
            assertThat(reorderMinimumAmountCents).isEqualTo(5_000L)
        }
    }

    @Test
    fun `maps images`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(profileImage).isEqualTo(Image(token = "img_profile"))
            assertThat(squaredImage).isEqualTo(Image(token = "img_squared"))
            assertThat(logoImage).isEqualTo(Image(token = "img_logo"))
            assertThat(images).containsExactly(Image(token = "img_1"), Image(token = "img_2"))
        }
    }

    @Test
    fun `maps timestamps and maps sourceCreatedAt onto createdAt`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(createdAt).isEqualTo(SOURCE_CREATED_AT)
            assertThat(firstActiveAt).isEqualTo(FIRST_ACTIVE_AT)
            assertThat(lastProductAddedAt).isEqualTo(LAST_PRODUCT_ADDED_AT)
            assertThat(vacationStartDate).isEqualTo(VACATION_START)
            assertThat(vacationEndDate).isEqualTo(VACATION_END)
        }
    }

    @Test
    fun `maps vacationBannerText straight across`() {
        assertThat(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME).vacationBannerText)
            .isEqualTo("Back next week")
    }

    @Test
    fun `leaves wire response filter written fields null at parity with the monolith graph`() {
        with(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME)) {
            assertThat(minimumOrderAmount).isNull()
            assertThat(freeShippingReason).isNull()
            assertThat(isApparel).isNull()
            assertThat(brandReviewsSummary).isNull()
        }
    }

    @Test
    fun `maps the separately resolved owner first name`() {
        assertThat(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME).ownerFirstName)
            .isEqualTo(OWNER_FIRST_NAME)
    }

    @Test
    fun `maps the separately resolved ships-from address`() {
        assertThat(fullyPopulatedLayoutBrand().toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME).shipsFromAddress)
            .isEqualTo(SHIPS_FROM_ADDRESS)
    }

    @Test
    fun `leaves brandReviewsSummary null even when the replica carries a review summary`() {
        val layoutBrand = fullyPopulatedLayoutBrand()

        assertThat(layoutBrand.brandReviewSummary).isEqualTo(BRAND_REVIEW_SUMMARY)
        assertThat(layoutBrand.toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME).brandReviewsSummary).isNull()
    }

    @Test
    fun `converts an empty LayoutBrand without throwing`() {
        with(LayoutBrand().toBrandProto(shipsFromAddress = null, ownerFirstName = null)) {
            assertThat(token).isNull()
            assertThat(name).isNull()
            assertThat(images).isEmpty()
            assertThat(minimums).isEmpty()
            assertThat(forbiddenStates).isEmpty()
            assertThat(restrictedGeoConstraints).isEmpty()
        }
    }

    @Test
    fun `does not invent a top shop flag when the replica omits it`() {
        val layoutBrand = fullyPopulatedLayoutBrand().copy(isTopShop = null)

        assertThat(layoutBrand.toBrandProto(SHIPS_FROM_ADDRESS, OWNER_FIRST_NAME).isTopShop).isNull()
    }
}
