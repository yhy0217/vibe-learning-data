package com.faire.shipping.pallet_shipping.endpoint.brand_eligibility

import com.faire.api.isBadRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.UserSession
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.proto.data.BasicUser
import com.faire.proto.data.UserRole
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.DbPalletShippingBrandEligibility
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.PalletShippingBrandEligibilityQueries
import com.faire.shipping.proto.PalletShippingAdminOverride
import com.faire.shipping.proto.PalletShippingBrandEligibilityAdminResponse
import com.faire.shipping.proto.UpdatePalletShippingBrandEligibilityOverrideRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.javaMethod

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class PalletShippingBrandEligibilityAdminActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var action: PalletShippingBrandEligibilityAdminAction

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `reports a brand without a row as not eligible`() {
        val brandToken = Token.generate<BRAND>()

        assertThat(get(brandToken)).isEqualTo(
            PalletShippingBrandEligibilityAdminResponse(
                brandToken = brandToken.id,
                dagEligible = false,
                adminOverride = null,
                isEligible = false,
            ),
        )
    }

    @Test
    fun `enabling creates a row with dag eligibility false and makes the brand eligible`() {
        val brandToken = Token.generate<BRAND>()

        val response = update(brandToken, PalletShippingAdminOverride.ENABLED)

        assertThat(response).isEqualTo(
            PalletShippingBrandEligibilityAdminResponse(
                brandToken = brandToken.id,
                dagEligible = false,
                adminOverride = PalletShippingAdminOverride.ENABLED,
                isEligible = true,
            ),
        )
        assertThat(get(brandToken)).isEqualTo(response)
    }

    @Test
    fun `disabling overrides a brand that the DS file marked eligible`() {
        val brandToken = Token.generate<BRAND>()
        createRow(brandToken, isEligibleFromDag = true)

        val response = update(brandToken, PalletShippingAdminOverride.DISABLED)

        assertThat(response.dagEligible).isTrue()
        assertThat(response.adminOverride).isEqualTo(PalletShippingAdminOverride.DISABLED)
        assertThat(response.isEligible).isFalse()
    }

    @Test
    fun `clearing the override falls back to the DS value and leaves it untouched`() {
        val brandToken = Token.generate<BRAND>()
        createRow(brandToken, isEligibleFromDag = true)
        update(brandToken, PalletShippingAdminOverride.DISABLED)

        val response = update(brandToken, null)

        assertThat(response).isEqualTo(
            PalletShippingBrandEligibilityAdminResponse(
                brandToken = brandToken.id,
                dagEligible = true,
                adminOverride = null,
                isEligible = true,
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val row = PalletShippingBrandEligibilityQueries.singleOrNullByBrandToken(session, brandToken)
            assertThat(row?.adminOverride).isNull()
            assertThat(row?.isEligibleFromDag).isTrue()
        }
    }

    @Test
    fun `updating an override keeps a single row for the brand`() {
        val brandToken = Token.generate<BRAND>()

        update(brandToken, PalletShippingAdminOverride.ENABLED)
        update(brandToken, PalletShippingAdminOverride.DISABLED)

        transactor.callPrimaryReadOnly { session ->
            val rows = PalletShippingBrandEligibilityQueries.findByBrandTokens(session, listOf(brandToken))
            assertThat(rows).hasSize(1)
            assertThat(rows.single().adminOverride).isFalse()
        }
    }

    @Test
    fun `rejects the unknown override value`() {
        val brandToken = Token.generate<BRAND>()

        assertThatThrownBy {
            update(brandToken, PalletShippingAdminOverride.PALLET_SHIPPING_ADMIN_OVERRIDE_UNKNOWN)
        }.isBadRequest()
    }

    @Test
    fun `both endpoints are gated to admins with the edit brands capability`() {
        val methods = listOf(
            PalletShippingBrandEligibilityAdminAction::getPalletShippingBrandEligibility.javaMethod!!,
            PalletShippingBrandEligibilityAdminAction::updatePalletShippingBrandEligibilityOverride.javaMethod!!,
        )

        for (method in methods) {
            assertThat(method.getAnnotation(UserSession::class.java).allowedRoles.toList())
                .containsExactly(UserRole.ADMIN)
            assertThat(method.getAnnotation(RequiredCapabilities::class.java).requiredCapabilities.toList())
                .containsExactly(CapabilityEnum.ADMIN_EDIT_BRANDS)
        }
    }

    private fun get(brandToken: Token<BRAND>): PalletShippingBrandEligibilityAdminResponse {
        sessionDataProvider.set(BasicUser(isEmployee = true))
        return actionScopedRequestInformationProvider.enteringActionScope {
            action.getPalletShippingBrandEligibility(brandToken)
        }
    }

    private fun update(
        brandToken: Token<BRAND>,
        adminOverride: PalletShippingAdminOverride?,
    ): PalletShippingBrandEligibilityAdminResponse {
        sessionDataProvider.set(BasicUser(isEmployee = true))
        return actionScopedRequestInformationProvider.enteringActionScope {
            action.updatePalletShippingBrandEligibilityOverride(
                UpdatePalletShippingBrandEligibilityOverrideRequest(
                    brandToken = brandToken.id,
                    adminOverride = adminOverride,
                ),
            )
        }
    }

    private fun createRow(brandToken: Token<BRAND>, isEligibleFromDag: Boolean) {
        transactor.callPrimary { session ->
            DbPalletShippingBrandEligibility.Factory.create(
                session = session,
                brandToken = brandToken,
                isEligibleFromDag = isEligibleFromDag,
                adminOverride = null,
            )
        }
    }
}
