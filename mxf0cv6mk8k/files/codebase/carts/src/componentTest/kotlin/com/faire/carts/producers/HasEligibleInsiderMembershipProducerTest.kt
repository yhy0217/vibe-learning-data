package com.faire.carts.producers

import com.faire.carts.InsiderBenefitServiceRetailerFixture
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.Membership
import com.faire.retailers.insider.CoreInsiderEligibilityService
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class HasEligibleInsiderMembershipProducerTest {
    private val insiderEligibilityServiceStub = mockk<CoreInsiderEligibilityService>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<CoreInsiderEligibilityService>().toInstance(insiderEligibilityServiceStub)
        }
    }

    @Inject
    private lateinit var hasEligibleInsiderMembershipProducer: HasEligibleInsiderMembershipProducer

    @Test
    fun `producer returns false when insiderRetailer is null`() {
        assertThat(hasEligibleInsiderMembershipProducer.produces(null)).isFalse()
    }

    @Test
    fun `producer returns true when insiderRetailer has active membership`() {
        val retailerToken = Token.generate<RETAILER>()
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create(
            token = retailerToken,
            latestMembershipState = Membership.State.ACTIVE,
        )

        assertThat(hasEligibleInsiderMembershipProducer.produces(insiderRetailer)).isTrue()
    }

    @Test
    fun `producer returns true when insiderRetailer has trialing membership`() {
        val retailerToken = Token.generate<RETAILER>()
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create(
            token = retailerToken,
            latestMembershipState = Membership.State.TRIALING,
        )

        assertThat(hasEligibleInsiderMembershipProducer.produces(insiderRetailer)).isTrue()
    }

    @Test
    fun `producer returns true when insiderRetailer is not active but has eligible membership`() {
        val retailerToken = Token.generate<RETAILER>()
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create(
            token = retailerToken,
            latestMembershipState = Membership.State.CANCELED,
        )

        every { insiderEligibilityServiceStub.hasEligibleMembership(retailerToken) } returns true

        assertThat(hasEligibleInsiderMembershipProducer.produces(insiderRetailer)).isTrue()
    }

    @Test
    fun `producer returns false when insiderRetailer is not active and has no eligible membership`() {
        val retailerToken = Token.generate<RETAILER>()
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create(
            token = retailerToken,
            latestMembershipState = Membership.State.CANCELED,
        )

        every { insiderEligibilityServiceStub.hasEligibleMembership(retailerToken) } returns false

        assertThat(hasEligibleInsiderMembershipProducer.produces(insiderRetailer)).isFalse()
    }

    @Test
    fun `producer returns false when insiderRetailer has no membership state and no eligible membership`() {
        val retailerToken = Token.generate<RETAILER>()
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create(
            token = retailerToken,
            latestMembershipState = null,
        )

        every { insiderEligibilityServiceStub.hasEligibleMembership(retailerToken) } returns false

        assertThat(hasEligibleInsiderMembershipProducer.produces(insiderRetailer)).isFalse()
    }

    @Test
    fun `producer returns true when insiderRetailer has no membership state but has eligible membership`() {
        val retailerToken = Token.generate<RETAILER>()
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create(
            token = retailerToken,
            latestMembershipState = null,
        )

        every { insiderEligibilityServiceStub.hasEligibleMembership(retailerToken) } returns true

        assertThat(hasEligibleInsiderMembershipProducer.produces(insiderRetailer)).isTrue()
    }
}
