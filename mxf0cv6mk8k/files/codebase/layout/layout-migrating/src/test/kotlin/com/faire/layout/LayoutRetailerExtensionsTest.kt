package com.faire.layout

import com.faire.address.AddressUtils
import com.faire.address.Country
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.proto.data.StateOrProvince
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.fromRetailer
import com.faire.retailers.insider.leanInsiderMemberships
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.full.declaredMemberProperties

private const val STORE_COUNTRY = "USA"
private const val SHIPPING_COUNTRY = "CAN"

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class LayoutRetailerExtensionsTest {

    /**
     * Guards against the failure mode in EVA-631: `LayoutRetailer` is built at three independent production
     * sites, every field is optional, so a field added to some sites and not others is a silent parity break
     * rather than a compile error.
     *
     * `LayoutRetailerProducerTest` already pins `DbRetailer.toWire()` against `fromSessionInfo` by full-proto
     * equality, and those two agree. `fromRetailer` is the site nothing covered, which is how `isReseller` and
     * `isLatestMembershipActive` came to be missing without any test going red (EVA-944).
     *
     * If this fails after you added a proto field, map it in `fromRetailer`. Only introduce an exemption if the
     * monolith `Retailer` genuinely cannot supply it, and then only with a ticket.
     */
    @Test
    fun `fromRetailer populates every LayoutRetailer field`() {
        val result = LayoutRetailer.fromRetailer(fullyPopulatedRetailer())

        val unpopulated = LayoutRetailer::class.declaredMemberProperties
            .filter { it.get(result) == null }
            .mapToSet { it.name }

        assertThat(unpopulated).isEmpty()
    }

    // Every field fromRetailer reads, set to a non-null value, so anything left unset in the result is a
    // genuine mapping gap rather than an artifact of a thin fixture.
    private fun fullyPopulatedRetailer(): Retailer = Retailer(
        token = "r_1",
        name = "Test Retailer",
        country = "USA",
        currency = "USD",
        emailAddress = "retailer@example.com",
        insiderExperimentState = "ENROLLED",
        identityConfirmed = true,
        blacklisted = false,
        bankrupted = true,
        blockedFromExclusivity = true,
        socialSeller = true,
        isReseller = true,
        isFaireEmployeeRetailer = true,
        businessType = "ONLINE_ONLY",
        ownerUserToken = "u_1",
        activeCartToken = "c_1",
        createdAt = 1_640_000_000_000L,
        firstOrderAt = 1_650_000_000_000L,
        lastOrderAt = 1_700_000_000_000L,
        firstOrderFreeShippingEnabled = true,
        address = Address(
            address1 = "100 Legends Way",
            city = "Boston",
            stateOrProvince = StateOrProvince.USA_MA,
            postalCode = "02114",
            country = "USA",
            latitude = 42.366303,
            longitude = -71.062228,
            h3IndexCell = "025264403330177777",
        ),
        defaultShippingAddress = Address(
            city = "Toronto",
            stateOrProvince = StateOrProvince.CAN_ON,
            postalCode = "M5V 2T6",
            country = "CAN",
        ),
        memberships = listOf(
            Membership(
                token = "m_1",
                type = Membership.Type.SELECT,
                state = Membership.State.ACTIVE,
                active = true,
                membershipVersion = 3L,
                createdAt = 1_650_000_000_000L,
                currentPeriodStartAt = 1_655_000_000_000L,
                currentPeriodEndAt = 1_660_000_000_000L,
            ),
        ),
    )

    @Test
    fun `fromRetailer sets bestAddressCountryCode from store address`() {
        val retailer = Retailer(
            address = Address(
                address1 = "100 Legends Way",
                city = "Boston",
                state = "Massachusetts",
                postalCode = "02114",
                country = "USA",
            ),
        )

        val result = LayoutRetailer.fromRetailer(retailer)

        assertThat(result.bestAddressCountryCode).isEqualTo(Country.USA.iso3166alpha3.toString())
    }

    @Test
    fun `fromRetailer returns bestAddressCountryCode when retailer has no default address but has a shipping address`() {
        // Ensures address is still returned even if we fallback to shipping address.
        val retailer = Retailer(
            address = null,
            defaultShippingAddress = Address(
                address1 = "10 Downing St",
                address2 = "Westminster",
                city = "London",
                stateOrProvince = StateOrProvince.GBR_L,
                postalCode = "N1C 4DH",
                country = "GBR",
            ),
        )

        val result = LayoutRetailer.fromRetailer(retailer)

        assertThat(result.bestAddressCountryCode).isEqualTo(Country.GBR.iso3166alpha3.toString())
    }

    @Test
    fun `fromRetailer carries the fields FirstOrderFreeShippingRule reads`() {
        val retailer = Retailer(
            firstOrderAt = 1701388800000L,
            firstOrderFreeShippingEnabled = true,
        )

        val result = LayoutRetailer.fromRetailer(retailer)

        with(result) {
            assertThat(firstOrderAtMillis).isEqualTo(1701388800000L)
            assertThat(firstOrderFreeShippingEnabled).isTrue()
        }
    }

    @Test
    fun `fromRetailer preserves a null firstOrderAt`() {
        val retailer = Retailer(
            firstOrderAt = null,
            firstOrderFreeShippingEnabled = true,
        )

        val result = LayoutRetailer.fromRetailer(retailer)

        with(result) {
            assertThat(firstOrderAtMillis).isNull()
            assertThat(firstOrderFreeShippingEnabled).isTrue()
        }
    }

    @Test
    fun `fromRetailer maps a non-reseller so business-use buyer restrictions can fire`() {
        val result = LayoutRetailer.fromRetailer(Retailer(isReseller = false))

        assertThat(result.isReseller).isFalse()
    }

    @Test
    fun `fromRetailer leaves isReseller unset when the source is unknown so restrictions fail open`() {
        assertThat(LayoutRetailer.fromRetailer(Retailer()).isReseller).isNull()
    }

    @Test
    fun `fromRetailer maps an active latest membership for membership eligibility`() {
        val result = LayoutRetailer.fromRetailer(retailerWithLatestMembership(active = true))

        assertThat(result.isLatestMembershipActive).isTrue()
    }

    @Test
    fun `fromRetailer maps an inactive latest membership as not eligible`() {
        val result = LayoutRetailer.fromRetailer(retailerWithLatestMembership(active = false))

        assertThat(result.isLatestMembershipActive).isFalse()
    }

    @Test
    fun `fromRetailer maps a missing membership as not eligible`() {
        val result = LayoutRetailer.fromRetailer(Retailer())

        assertThat(result.isLatestMembershipActive).isFalse()
    }

    @Test
    fun `fromRetailer carries every membership field toLeanMembership asserts`() {
        val retailer = Retailer(
            token = "r_1",
            memberships = listOf(
                Membership(
                    token = "m_1",
                    type = Membership.Type.SELECT,
                    state = Membership.State.ACTIVE,
                    active = true,
                    membershipVersion = 3L,
                    createdAt = 1_650_000_000_000L,
                    currentPeriodStartAt = 1_655_000_000_000L,
                    currentPeriodEndAt = 1_660_000_000_000L,
                ),
            ),
        )

        val result = LayoutRetailer.fromRetailer(retailer)

        with(result) {
            assertThat(latestMembershipToken).isEqualTo("m_1")
            assertThat(latestMembershipVersion).isEqualTo(3L)
            assertThat(latestMembershipState).isEqualTo(Membership.State.ACTIVE)
            assertThat(latestMembershipCreatedAtMillis).isEqualTo(1_650_000_000_000L)
            assertThat(latestMembershipCurrentPeriodStartAtMillis).isEqualTo(1_655_000_000_000L)
            assertThat(latestMembershipCurrentPeriodEndAtMillis).isEqualTo(1_660_000_000_000L)
        }
    }

    @Test
    fun `fromRetailer output round-trips into a lean membership`() {
        val retailer = Retailer(
            token = "r_1",
            memberships = listOf(
                Membership(
                    token = "m_1",
                    type = Membership.Type.SELECT,
                    state = Membership.State.TRIALING,
                    active = true,
                    membershipVersion = 3L,
                    createdAt = 1_650_000_000_000L,
                    currentPeriodStartAt = 1_655_000_000_000L,
                    currentPeriodEndAt = 1_660_000_000_000L,
                ),
            ),
        )

        val leanMemberships = LayoutRetailer.fromRetailer(retailer).toRetailerProto().leanInsiderMemberships()

        assertThat(leanMemberships.single().currentPeriodEndAt).isEqualTo(1_660_000_000_000L)
    }

    @Test
    fun `toRetailerProto derives businessCategory the way the monolith does`() {
        val cases = mapOf(
            "Brick and mortar retail store" to Retailer.BusinessCategory.BRICK_AND_MORTAR,
            "Online only" to Retailer.BusinessCategory.ONLINE_ONLY,
            "Pop-up shop" to Retailer.BusinessCategory.POP_UP,
            "Something else entirely" to Retailer.BusinessCategory.BUSINESS_OTHER,
        )

        for ((businessType, expected) in cases) {
            val layoutRetailer = LayoutRetailer(businessType = businessType)

            assertThat(layoutRetailer.toRetailerProto().businessCategory).isEqualTo(expected)
        }
    }

    @Test
    fun `toRetailerProto derives BUSINESS_OTHER when businessType is absent`() {
        assertThat(LayoutRetailer().toRetailerProto().businessCategory)
            .isEqualTo(Retailer.BusinessCategory.BUSINESS_OTHER)
    }

    @Test
    fun `round trip keeps a cross-border retailer's default shipping country`() {
        val reconstructed = LayoutRetailer.fromRetailer(crossBorderRetailer()).toRetailerProto()

        with(reconstructed) {
            assertThat(address?.country).isEqualTo(STORE_COUNTRY)
            assertThat(defaultShippingAddress?.country).isEqualTo(SHIPPING_COUNTRY)
        }
        assertThat(InsiderBenefitServiceRetailer.fromRetailer(reconstructed).shippingCountry)
            .isEqualTo(SHIPPING_COUNTRY)
    }

    @Test
    fun `toRetailerProto keeps bestGeoLocation on the store address when the shipping country differs`() {
        val reconstructed = LayoutRetailer.fromRetailer(crossBorderRetailer()).toRetailerProto()

        assertThat(AddressUtils.bestGeoLocation(reconstructed)?.country).isEqualTo(STORE_COUNTRY)
    }

    @Test
    fun `toRetailerProto keeps the best address country when no shipping country was replicated`() {
        val layoutRetailer = LayoutRetailer(bestAddressCountryCode = STORE_COUNTRY, bestAddressPostalCode = "02114")

        assertThat(layoutRetailer.toRetailerProto().defaultShippingAddress?.country).isEqualTo(STORE_COUNTRY)
    }

    @Test
    fun `toRetailerProto carries the two exclusivity eligibility flags`() {
        val layoutRetailer = LayoutRetailer(bankrupted = true, blockedFromExclusivity = true)

        with(layoutRetailer.toRetailerProto()) {
            assertThat(bankrupted).isTrue()
            assertThat(blockedFromExclusivity).isTrue()
        }
    }

    private fun crossBorderRetailer(): Retailer = Retailer(
        token = "r_1",
        address = Address(postalCode = "02114", country = STORE_COUNTRY),
        defaultShippingAddress = Address(postalCode = "M5V 2T6", country = SHIPPING_COUNTRY),
    )

    private fun retailerWithLatestMembership(active: Boolean): Retailer = Retailer(
        memberships = listOf(
            Membership(
                type = Membership.Type.SELECT,
                state = Membership.State.ACTIVE,
                active = active,
            ),
        ),
    )
}
