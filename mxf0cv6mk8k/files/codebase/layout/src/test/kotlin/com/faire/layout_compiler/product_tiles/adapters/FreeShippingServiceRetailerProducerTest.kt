package com.faire.layout_compiler.product_tiles.adapters

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import com.faire.proto.layout.LayoutRetailer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

// Branch: jasmine-zhang/fsb-m2-fsrp-refactor-layout
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class FreeShippingServiceRetailerProducerTest {
    private val producer = FreeShippingServiceRetailerProducer()

    @Test
    fun `produce converts LayoutRetailer to proto Retailer with all fields`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            name = "Test Retailer",
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
            lastOrderedAtMillis = 1701388800000L,
            latestMembershipVersion = 1L,
            latestMembershipState = Membership.State.ACTIVE,
            latestMembershipFreeShippingAll = true,
            stateForInsider = "ACTIVE",
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result).isNotNull()
        assertThat(result?.token).isEqualTo("r_retailer1")
        assertThat(result?.country).isEqualTo("USA")
        assertThat(result?.currency).isEqualTo("USD")
        assertThat(result?.createdAt).isEqualTo(1609459200000L)
        assertThat(result?.lastOrderAt).isEqualTo(1701388800000L)
        assertThat(result?.insiderExperimentState).isEqualTo("ACTIVE")
        assertThat(result?.memberships).hasSize(1)
    }

    @Test
    fun `produce maps the fields FirstOrderFreeShippingRule reads`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
            firstOrderAtMillis = 1701388800000L,
            firstOrderFreeShippingEnabled = true,
        )

        val result = producer.produce(layoutRetailer)

        with(result!!) {
            assertThat(firstOrderAt).isEqualTo(1701388800000L)
            assertThat(firstOrderFreeShippingEnabled).isTrue()
        }
    }

    @Test
    fun `produce preserves a null firstOrderAt so a retailer without orders stays eligible`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
            firstOrderAtMillis = null,
            firstOrderFreeShippingEnabled = true,
        )

        val result = producer.produce(layoutRetailer)

        with(result!!) {
            assertThat(firstOrderAt).isNull()
            assertThat(firstOrderFreeShippingEnabled).isTrue()
        }
    }

    @Test
    fun `produce returns null when LayoutRetailer is null`() {
        val result = producer.produce(null)

        assertThat(result).isNull()
    }

    @Test
    fun `produce includes membership with free shipping benefit when latestMembershipFreeShippingAll is true`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            latestMembershipVersion = 2L,
            latestMembershipState = Membership.State.ACTIVE,
            latestMembershipFreeShippingAll = true,
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result?.memberships).hasSize(1)
        val membership = result?.memberships?.first()
        assertThat(membership?.type).isEqualTo(Membership.Type.SELECT)
        assertThat(membership?.active).isTrue()
        assertThat(membership?.membershipVersion).isEqualTo(2L)
        assertThat(membership?.state).isEqualTo(Membership.State.ACTIVE)
        assertThat(membership?.membershipBenefit).isNotNull()
        assertThat(membership?.membershipBenefit?.localFreeShippingType)
            .isEqualTo(MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL)
        assertThat(membership?.membershipBenefit?.xbFreeShippingType)
            .isEqualTo(MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL)
    }

    @Test
    fun `produce includes membership without benefit when latestMembershipFreeShippingAll is false`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            latestMembershipVersion = 2L,
            latestMembershipState = Membership.State.TRIALING,
            latestMembershipFreeShippingAll = false,
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result?.memberships).hasSize(1)
        val membership = result?.memberships?.first()
        assertThat(membership?.type).isEqualTo(Membership.Type.SELECT)
        assertThat(membership?.active).isTrue()
        assertThat(membership?.membershipVersion).isEqualTo(2L)
        assertThat(membership?.state).isEqualTo(Membership.State.TRIALING)
        assertThat(membership?.membershipBenefit).isNull()
    }

    @Test
    fun `produce marks membership inactive when latestMembershipState is not an active insider state`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            latestMembershipVersion = 3L,
            latestMembershipState = Membership.State.CANCELED,
            latestMembershipFreeShippingAll = false,
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result?.memberships).hasSize(1)
        val membership = result?.memberships?.first()
        assertThat(membership?.type).isEqualTo(Membership.Type.SELECT)
        assertThat(membership?.active).isFalse()
    }

    @Test
    fun `produce includes membership without benefit when latestMembershipFreeShippingAll is null`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            latestMembershipVersion = 2L,
            latestMembershipState = Membership.State.ACTIVE,
            latestMembershipFreeShippingAll = null,
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result?.memberships).hasSize(1)
        val membership = result?.memberships?.first()
        assertThat(membership?.membershipBenefit).isNull()
    }

    @Test
    fun `produce includes membership with null version when version is missing but state is active`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            latestMembershipVersion = null,
            latestMembershipState = Membership.State.ACTIVE,
            latestMembershipFreeShippingAll = true,
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result?.memberships).hasSize(1)
        with(result?.memberships?.first()) {
            assertThat(this?.membershipVersion).isNull()
            assertThat(this?.state).isEqualTo(Membership.State.ACTIVE)
            assertThat(this?.active).isTrue()
        }
    }

    @Test
    fun `produce returns empty memberships list when state is null`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            latestMembershipVersion = 1L,
            latestMembershipState = null,
            latestMembershipFreeShippingAll = true,
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result?.memberships).isEmpty()
    }

    @Test
    fun `produce returns null when createdAtMillis is missing`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = null,
            lastOrderedAtMillis = 1701388800000L,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result).isNull()
    }

    @Test
    fun `produce returns null when token is missing`() {
        val layoutRetailer = LayoutRetailer(
            token = null,
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
            lastOrderedAtMillis = 1701388800000L,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result).isNull()
    }

    @Test
    fun `produce returns null when countryCode is missing`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            countryCode = null,
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
            lastOrderedAtMillis = 1701388800000L,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result).isNull()
    }

    @Test
    fun `produce handles null lastOrderedAtMillis`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
            lastOrderedAtMillis = null,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result).isNotNull()
        assertThat(result?.lastOrderAt).isNull()
    }

    @Test
    fun `produce handles null stateForInsider`() {
        val layoutRetailer = LayoutRetailer(
            token = "r_retailer1",
            countryCode = "USA",
            currencyCode = "USD",
            createdAtMillis = 1609459200000L,
            stateForInsider = null,
        )

        val result = producer.produce(layoutRetailer)

        assertThat(result).isNotNull()
        assertThat(result?.insiderExperimentState).isNull()
    }

    @Test
    fun `produce handles different membership states`() {
        val states = listOf(
            Membership.State.ACTIVE,
            Membership.State.TRIALING,
            Membership.State.UNPAID,
            Membership.State.CANCELED,
        )

        for (state in states) {
            val layoutRetailer = LayoutRetailer(
                token = "r_retailer1",
                latestMembershipVersion = 1L,
                latestMembershipState = state,
                latestMembershipFreeShippingAll = false,
                countryCode = "USA",
                currencyCode = "USD",
                createdAtMillis = 1609459200000L,
            )

            val result = producer.produce(layoutRetailer)

            assertThat(result?.memberships).hasSize(1)
            assertThat(result?.memberships?.first()?.state).isEqualTo(state)
        }
    }
}
