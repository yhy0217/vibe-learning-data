package com.faire.third_party_billing

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.shipping.ThirdPartyBillingProfile
import com.faire.proto.shipping.ThirdPartyBillingProfileState.ACTIVE
import com.faire.proto.shipping.ThirdPartyBillingProfileState.INACTIVE
import com.faire.settings.FakeSettings
import com.faire.settings.ShipmentSetting
import com.faire.settings.ShipmentSetting.THIRD_PARTY_BILLING_SUNSET_260805
import com.faire.shipments.DbThirdPartyBillingProfile
import com.faire.shipments.ThirdPartyBillingProfileQueries
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class RealThirdPartyBillingProfileServiceTest {
    private val brandToken = Token.generate<BRAND>()
    private val settings = FakeSettings.create(definitions = setOf(ShipmentSetting))
    private val session: ReadSession = mockk(relaxed = true)
    private val transactor: Transactor = mockk()
    private val wireAdapter: WireAdapter = mockk()
    private val dbThirdPartyBillingProfileFactory: DbThirdPartyBillingProfile.Factory = mockk(relaxed = true)
    private val clock: Clock = mockk(relaxed = true)

    private val service = RealThirdPartyBillingProfileService(
        transactor = transactor,
        wireAdapter = wireAdapter,
        dbThirdPartyBillingProfileFactory = dbThirdPartyBillingProfileFactory,
        clock = clock,
        settings = settings,
    )

    private val activeProfile = ThirdPartyBillingProfile(
        brandToken = brandToken.id,
        thirdPartyBillingProfileState = ACTIVE,
    )
    private val inactiveProfile = ThirdPartyBillingProfile(
        brandToken = brandToken.id,
        thirdPartyBillingProfileState = INACTIVE,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(ThirdPartyBillingProfileQueries)
        every {
            transactor.callPrimaryReadOnly<Any?>(any(), any())
        } answers {
            val lambda = secondArg<(ReadSession) -> Any?>()
            lambda(session)
        }
        val activeDbProfile = mockk<DbThirdPartyBillingProfile>()
        val inactiveDbProfile = mockk<DbThirdPartyBillingProfile>()
        every {
            ThirdPartyBillingProfileQueries.findActiveAndInactiveProfilesByBrandToken(
                session = session,
                brandToken = brandToken,
            )
        } returns listOf(activeDbProfile, inactiveDbProfile)
        every { wireAdapter.toWire(activeDbProfile) } returns activeProfile
        every { wireAdapter.toWire(inactiveDbProfile) } returns inactiveProfile
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ThirdPartyBillingProfileQueries)
    }

    @Test
    fun `getActiveThirdPartyBillingProfiles returns empty list when 3PB is sunset for brand`() {
        settings.writeSingleValue(THIRD_PARTY_BILLING_SUNSET_260805, true)

        val profiles = service.getActiveThirdPartyBillingProfiles(brandToken)

        assertThat(profiles).isEmpty()
    }

    @Test
    fun `getActiveThirdPartyBillingProfiles returns active profiles when 3PB is not sunset for brand`() {
        settings.writeSingleValue(THIRD_PARTY_BILLING_SUNSET_260805, false)

        val profiles = service.getActiveThirdPartyBillingProfiles(brandToken)

        assertThat(profiles).containsExactly(activeProfile)
    }
}
