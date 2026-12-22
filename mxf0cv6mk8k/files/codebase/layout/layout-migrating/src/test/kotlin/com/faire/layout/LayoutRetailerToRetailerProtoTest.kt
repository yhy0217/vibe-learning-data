package com.faire.layout

import com.faire.address.AddressUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.proto.data.Address
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.insider.getLatestMembership
import com.faire.retailers.insider.leanInsiderMemberships
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RETAILER_TOKEN = "r_1"
private const val OWNER_USER_TOKEN = "u_1"
private const val CART_TOKEN = "c_1"
private const val CREATED_AT = 1_600_000_000_000L
private const val LAST_ORDERED_AT = 1_700_000_000_000L
private const val FIRST_ORDER_AT = 1_650_000_000_000L
private const val MEMBERSHIP_CREATED_AT = 1_650_000_000_000L
private const val MEMBERSHIP_TOKEN = "m_1"
private const val MEMBERSHIP_PERIOD_START_AT = 1_655_000_000_000L
private const val MEMBERSHIP_PERIOD_END_AT = 1_660_000_000_000L
private const val LATITUDE = 37.7749
private const val LONGITUDE = -122.4194
private const val H3_INDEX_CELL = "025264403330177777"

private fun fullyPopulatedLayoutRetailer(): LayoutRetailer {
    return LayoutRetailer(
        token = RETAILER_TOKEN,
        name = "Test Retailer",
        countryCode = "USA",
        currencyCode = "USD",
        stateForInsider = "CA",
        latestMembershipVersion = 3L,
        latestMembershipState = Membership.State.ACTIVE,
        latestMembershipCreatedAtMillis = MEMBERSHIP_CREATED_AT,
        latestMembershipToken = MEMBERSHIP_TOKEN,
        latestMembershipCurrentPeriodStartAtMillis = MEMBERSHIP_PERIOD_START_AT,
        latestMembershipCurrentPeriodEndAtMillis = MEMBERSHIP_PERIOD_END_AT,
        latestMembershipFreeShippingAll = true,
        isLatestMembershipActive = true,
        bestAddressCountryCode = "USA",
        bestAddressStateCode = "CA",
        bestAddressPostalCode = "94103",
        bestAddressLatitude = LATITUDE,
        bestAddressLongitude = LONGITUDE,
        bestAddressH3Index = H3_INDEX_CELL,
        identityConfirmed = true,
        createdAtMillis = CREATED_AT,
        lastOrderedAtMillis = LAST_ORDERED_AT,
        firstOrderAtMillis = FIRST_ORDER_AT,
        firstOrderFreeShippingEnabled = true,
        emailAddress = "retailer@example.com",
        blacklisted = false,
        bankrupted = false,
        blockedFromExclusivity = false,
        businessType = "Brick and mortar retail store",
        isOnlineOnly = true,
        isSocialSeller = true,
        isReseller = true,
        ownerUserToken = OWNER_USER_TOKEN,
        activeCartToken = CART_TOKEN,
    )
}

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutRetailerToRetailerProtoTest {
    @Test
    fun `maps identity and account fields`() {
        with(fullyPopulatedLayoutRetailer().toRetailerProto()) {
            assertThat(token).isEqualTo(RETAILER_TOKEN)
            assertThat(name).isEqualTo("Test Retailer")
            assertThat(country).isEqualTo("USA")
            assertThat(currency).isEqualTo("USD")
            assertThat(emailAddress).isEqualTo("retailer@example.com")
            assertThat(ownerUserToken).isEqualTo(OWNER_USER_TOKEN)
            assertThat(activeCartToken).isEqualTo(CART_TOKEN)
        }
    }

    @Test
    fun `maps status and classification fields`() {
        with(fullyPopulatedLayoutRetailer().toRetailerProto()) {
            assertThat(identityConfirmed).isTrue()
            assertThat(blacklisted).isFalse()
            assertThat(socialSeller).isTrue()
            assertThat(isReseller).isTrue()
            assertThat(insiderExperimentState).isEqualTo("CA")
            assertThat(bankrupted).isFalse()
            assertThat(blockedFromExclusivity).isFalse()
            assertThat(businessCategory).isEqualTo(Retailer.BusinessCategory.BRICK_AND_MORTAR)
        }
    }

    @Test
    fun `carries the h3 index the exclusivity eligibility gate reads`() {
        val retailer = fullyPopulatedLayoutRetailer().toRetailerProto()

        assertThat(AddressUtils.bestExclusivityLocation(retailer)?.h3IndexCell).isEqualTo(H3_INDEX_CELL)
    }

    @Test
    fun `derives isFaireEmployeeRetailer from the email address`() {
        val retailer = fullyPopulatedLayoutRetailer()

        assertThat(retailer.toRetailerProto().isFaireEmployeeRetailer).isFalse()
        assertThat(
            retailer.copy(emailAddress = "retailer+employee@faire.com").toRetailerProto().isFaireEmployeeRetailer,
        ).isTrue()
    }

    @Test
    fun `maps timestamps`() {
        with(fullyPopulatedLayoutRetailer().toRetailerProto()) {
            assertThat(createdAt).isEqualTo(CREATED_AT)
            assertThat(lastOrderAt).isEqualTo(LAST_ORDERED_AT)
            assertThat(firstOrderAt).isEqualTo(FIRST_ORDER_AT)
        }
    }

    @Test
    fun `maps the fields FirstOrderFreeShippingRule reads`() {
        with(fullyPopulatedLayoutRetailer().toRetailerProto()) {
            assertThat(firstOrderFreeShippingEnabled).isTrue()
            assertThat(firstOrderAt).isEqualTo(FIRST_ORDER_AT)
        }
    }

    @Test
    fun `preserves a null firstOrderAt so a retailer without orders stays eligible`() {
        val layoutRetailer = fullyPopulatedLayoutRetailer().copy(firstOrderAtMillis = null)

        with(layoutRetailer.toRetailerProto()) {
            assertThat(firstOrderAt).isNull()
            assertThat(firstOrderFreeShippingEnabled).isTrue()
        }
    }

    @Test
    fun `reconstructs the best address into both address slots`() {
        val expected = Address(
            country = "USA",
            state = "CA",
            postalCode = "94103",
            latitude = LATITUDE,
            longitude = LONGITUDE,
            h3IndexCell = H3_INDEX_CELL,
        )

        with(fullyPopulatedLayoutRetailer().toRetailerProto()) {
            assertThat(address).isEqualTo(expected)
            assertThat(defaultShippingAddress).isEqualTo(expected)
        }
    }

    @Test
    fun `reconstructed address is what AddressUtils resolves as the best location`() {
        val retailer = fullyPopulatedLayoutRetailer().toRetailerProto()

        assertThat(AddressUtils.bestGeoLocation(retailer)?.postalCode).isEqualTo("94103")
        assertThat(AddressUtils.bestLocationState(retailer)?.name).isEqualTo("CA")
    }

    @Test
    fun `best location still resolves when no postal code was replicated`() {
        val layoutRetailer = fullyPopulatedLayoutRetailer().copy(bestAddressPostalCode = null)

        val bestLocation = AddressUtils.bestGeoLocation(layoutRetailer.toRetailerProto())

        assertThat(bestLocation?.country).isEqualTo("USA")
        assertThat(bestLocation?.postalCode).isNull()
    }

    @Test
    fun `leaves both address slots null when no address fields were replicated`() {
        val layoutRetailer = fullyPopulatedLayoutRetailer().copy(
            bestAddressCountryCode = null,
            bestAddressStateCode = null,
            bestAddressPostalCode = null,
            bestAddressLatitude = null,
            bestAddressLongitude = null,
            bestAddressH3Index = null,
        )

        with(layoutRetailer.toRetailerProto()) {
            assertThat(address).isNull()
            assertThat(defaultShippingAddress).isNull()
        }
    }

    @Test
    fun `reconstructs the latest membership with the free shipping benefit`() {
        val memberships = fullyPopulatedLayoutRetailer().toRetailerProto().memberships

        assertThat(memberships).hasSize(1)
        with(memberships.single()) {
            assertThat(type).isEqualTo(Membership.Type.SELECT)
            assertThat(state).isEqualTo(Membership.State.ACTIVE)
            assertThat(active).isTrue()
            assertThat(membershipVersion).isEqualTo(3L)
            assertThat(retailerToken).isEqualTo(RETAILER_TOKEN)
            assertThat(createdAt).isEqualTo(MEMBERSHIP_CREATED_AT)
            assertThat(token).isEqualTo(MEMBERSHIP_TOKEN)
            assertThat(currentPeriodStartAt).isEqualTo(MEMBERSHIP_PERIOD_START_AT)
            assertThat(currentPeriodEndAt).isEqualTo(MEMBERSHIP_PERIOD_END_AT)
            assertThat(membershipBenefit).isEqualTo(
                MembershipBenefit(
                    localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL,
                    xbFreeShippingType = MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL,
                ),
            )
        }
    }

    @Test
    fun `omits the membership benefit when free shipping on everything is not replicated`() {
        val layoutRetailer = fullyPopulatedLayoutRetailer().copy(latestMembershipFreeShippingAll = null)

        assertThat(layoutRetailer.toRetailerProto().memberships.single().membershipBenefit).isNull()
    }

    @Test
    fun `reconstructed membership satisfies the monolith active insider check`() {
        val retailer = fullyPopulatedLayoutRetailer().toRetailerProto()

        assertThat(retailer.hasActiveInsiderMembership()).isTrue()
    }

    @Test
    fun `marks the membership inactive for a non active insider state`() {
        val layoutRetailer = fullyPopulatedLayoutRetailer().copy(latestMembershipState = Membership.State.CANCELED)

        val retailer = layoutRetailer.toRetailerProto()

        assertThat(retailer.memberships.single().active).isFalse()
        assertThat(retailer.hasActiveInsiderMembership()).isFalse()
    }

    @Test
    fun `produces a membership with a null version when the latest membership version is missing`() {
        val layoutRetailer = fullyPopulatedLayoutRetailer().copy(latestMembershipVersion = null)

        val membership = layoutRetailer.toRetailerProto().memberships.single()
        assertThat(membership.membershipVersion).isNull()
        assertThat(membership.state).isEqualTo(Membership.State.ACTIVE)
        assertThat(membership.active).isTrue()
    }

    @Test
    fun `produces no memberships when the latest membership state is missing`() {
        val layoutRetailer = fullyPopulatedLayoutRetailer().copy(latestMembershipState = null)

        assertThat(layoutRetailer.toRetailerProto().memberships).isEmpty()
    }

    @Test
    fun `reconstructed membership converts to a lean membership without throwing`() {
        val retailer = fullyPopulatedLayoutRetailer().toRetailerProto()

        val leanMemberships = retailer.leanInsiderMemberships()

        assertThat(leanMemberships).hasSize(1)
        with(leanMemberships.single()) {
            assertThat(token.id).isEqualTo(MEMBERSHIP_TOKEN)
            assertThat(currentPeriodStartAt).isEqualTo(MEMBERSHIP_PERIOD_START_AT)
            assertThat(currentPeriodEndAt).isEqualTo(MEMBERSHIP_PERIOD_END_AT)
            assertThat(createdAt).isEqualTo(MEMBERSHIP_CREATED_AT)
        }
    }

    @Test
    fun `lean membership carries the period end the trial day count is computed from`() {
        val retailer = fullyPopulatedLayoutRetailer()
            .copy(latestMembershipState = Membership.State.TRIALING)
            .toRetailerProto()

        val latest = retailer.leanInsiderMemberships().getLatestMembership()

        assertThat(latest?.currentPeriodEndAt).isEqualTo(MEMBERSHIP_PERIOD_END_AT)
    }

    @Test
    fun `leaves fields with no Layout source null`() {
        assertThat(fullyPopulatedLayoutRetailer().toRetailerProto().postalCode).isNull()
    }

    @Test
    fun `converts an empty LayoutRetailer without throwing`() {
        with(LayoutRetailer().toRetailerProto()) {
            assertThat(token).isNull()
            assertThat(country).isNull()
            assertThat(address).isNull()
            assertThat(memberships).isEmpty()
        }
    }
}
