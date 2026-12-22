package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.shipping.TestShippingAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class DbBrandShippingAddressUpsDapCarrierAccountTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var dbBrandShippingAddressUpsDapCarrierAccountFactory: DbBrandShippingAddressUpsDapCarrierAccount.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `create creates a new entity with default termsState as PENDING`() {
        transactor.callPrimary { session ->
            val brandToken = Token.generate<BRAND>()
            val addressToken = Token.generate<ADDRESS>()
            val carrierAccountId = "test_carrier_account_123"

            val entity = dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                carrierAccountId = carrierAccountId,
            )

            with(entity) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.addressToken).isEqualTo(addressToken)
                assertThat(this.carrierAccountId).isEqualTo(carrierAccountId)
                assertThat(termsState).isEqualTo(UpsDapTermsState.PENDING)
                assertThat(deletedAt).isNull()
                assertThat(version).isEqualTo(0)
            }
        }
    }

    @Test
    fun `create stores accountNumber when provided`() {
        transactor.callPrimary { session ->
            val brandToken = Token.generate<BRAND>()
            val addressToken = Token.generate<ADDRESS>()
            val carrierAccountId = "test_carrier_account_with_account_number"

            val entity = dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                carrierAccountId = carrierAccountId,
                accountNumber = "24B3H6",
            )

            assertThat(entity.accountNumber).isEqualTo("24B3H6")
        }
    }

    @Test
    fun `create leaves accountNumber null when not provided`() {
        transactor.callPrimary { session ->
            val brandToken = Token.generate<BRAND>()
            val addressToken = Token.generate<ADDRESS>()
            val carrierAccountId = "test_carrier_account_without_account_number"

            val entity = dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                carrierAccountId = carrierAccountId,
            )

            assertThat(entity.accountNumber).isNull()
        }
    }

    @Test
    fun `create can set termsState to ACCEPTED`() {
        transactor.callPrimary { session ->
            val brandToken = Token.generate<BRAND>()
            val addressToken = Token.generate<ADDRESS>()
            val carrierAccountId = "test_carrier_account_456"

            val entity = dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                carrierAccountId = carrierAccountId,
                termsState = UpsDapTermsState.ACCEPTED,
            )

            with(entity) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.addressToken).isEqualTo(addressToken)
                assertThat(this.carrierAccountId).isEqualTo(carrierAccountId)
                assertThat(termsState).isEqualTo(UpsDapTermsState.ACCEPTED)
                assertThat(deletedAt).isNull()
            }
        }
    }

    @Test
    fun `create can set termsState to DECLINED`() {
        transactor.callPrimary { session ->
            val brandToken = Token.generate<BRAND>()
            val addressToken = Token.generate<ADDRESS>()
            val carrierAccountId = "test_carrier_account_456"

            val entity = dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                carrierAccountId = carrierAccountId,
                termsState = UpsDapTermsState.DECLINED,
            )

            with(entity) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.addressToken).isEqualTo(addressToken)
                assertThat(this.carrierAccountId).isEqualTo(carrierAccountId)
                assertThat(termsState).isEqualTo(UpsDapTermsState.DECLINED)
                assertThat(deletedAt).isNull()
            }
        }
    }

    @Test
    fun `acceptTerms and declineTerms can set termsState`() {
        transactor.callPrimary { session ->
            val brandToken = Token.generate<BRAND>()
            val addressToken = Token.generate<ADDRESS>()
            val carrierAccountId = "test_carrier_account_789"

            val entity = dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                carrierAccountId = carrierAccountId,
            )

            assertThat(entity.termsState).isEqualTo(UpsDapTermsState.PENDING)

            entity.acceptTerms()
            session.save(entity)

            assertThat(entity.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)

            entity.declineTerms()
            session.save(entity)

            assertThat(entity.termsState).isEqualTo(UpsDapTermsState.DECLINED)

            entity.acceptTerms()
            session.save(entity)

            assertThat(entity.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)
        }
    }

    @Test
    fun `entity has timestamps set correctly`() {
        transactor.callPrimary { session ->
            val brandToken = Token.generate<BRAND>()
            val addressToken = Token.generate<ADDRESS>()
            val carrierAccountId = "test_carrier_account_111"

            val entity = dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                carrierAccountId = carrierAccountId,
            )

            assertThat(entity.createdAt).isNotNull()
            assertThat(entity.updatedAt).isNotNull()
        }
    }

    @Test
    fun `findByBrandToken returns all entities for a brand`() {
        val brandToken = Token.generate<BRAND>()
        val address1 = Token.generate<ADDRESS>()
        val address2 = Token.generate<ADDRESS>()
        val carrierAccountId1 = "carrier_account_1"
        val carrierAccountId2 = "carrier_account_2"

        transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = address1,
                carrierAccountId = carrierAccountId1,
                termsState = UpsDapTermsState.ACCEPTED,
            )
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = address2,
                carrierAccountId = carrierAccountId2,
                termsState = UpsDapTermsState.DECLINED,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val results = BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
            )

            assertThat(results).hasSize(2)
            assertThat(results.map { it.addressToken }).containsExactlyInAnyOrder(address1, address2)
            assertThat(results.map { it.carrierAccountId }).containsExactlyInAnyOrder(carrierAccountId1, carrierAccountId2)
            assertThat(results.map { it.termsState }).containsExactlyInAnyOrder(UpsDapTermsState.ACCEPTED, UpsDapTermsState.DECLINED)
        }
    }

    @Test
    fun `findByBrandTokenAndAddressToken returns correct entity`() {
        val brandToken = Token.generate<BRAND>()
        val addressToken = Token.generate<ADDRESS>()
        val carrierAccountId = "carrier_account_999"

        transactor.callPrimary { session ->
            dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                carrierAccountId = carrierAccountId,
                termsState = UpsDapTermsState.ACCEPTED,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val result = BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
            )

            checkNotNull(result)
            assertThat(result.brandToken).isEqualTo(brandToken)
            assertThat(result.addressToken).isEqualTo(addressToken)
            assertThat(result.carrierAccountId).isEqualTo(carrierAccountId)
            assertThat(result.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)
        }
    }

    @Test
    fun `findByBrandTokenAndAddressToken returns null when not found`() {
        transactor.callPrimaryReadOnly { session ->
            val result = BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = Token.generate(),
                addressToken = Token.generate(),
            )

            assertThat(result).isNull()
        }
    }
}
