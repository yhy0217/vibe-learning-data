package com.faire.shipping.pallet_shipping.persistence.retailer_preferences

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_ADDRESS_PALLET_PREFERENCE
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.proto.data.RetailerPalletPreference
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.Rule
import org.junit.Test
import javax.persistence.PersistenceException

@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class DbRetailerAddressPalletPreferenceTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingRetailerPalletPreferenceEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    private val retailerToken = Token.generate<RETAILER>()
    private val userToken = Token.generate<USER>()

    @Test
    fun `a preference round-trips and can be updated in place`() {
        val addressToken = Token.generate<ADDRESS>()

        val token = transactor.callPrimary { session ->
            DbRetailerAddressPalletPreference.Factory.create(
                session = session,
                retailerToken = retailerToken,
                addressToken = addressToken,
                palletPreference = RetailerPalletPreference.ACCEPTED,
                updatedByUserToken = userToken,
            ).token
        }
        assertThat(token.type()).isEqualTo(RETAILER_ADDRESS_PALLET_PREFERENCE)

        val saved = transactor.callPrimaryReadOnly { session ->
            RetailerAddressPalletPreferenceQueries.singleOrNullByAddressToken(session, addressToken)
        }
        assertThat(saved).isNotNull()
        assertThat(saved!!.token).isEqualTo(token)
        assertThat(saved.retailerToken).isEqualTo(retailerToken)
        assertThat(saved.addressToken).isEqualTo(addressToken)
        assertThat(saved.palletPreference).isEqualTo(RetailerPalletPreference.ACCEPTED)
        assertThat(saved.updatedByUserToken).isEqualTo(userToken)
        assertThat(saved.version).isEqualTo(0L)

        val otherUserToken = Token.generate<USER>()
        transactor.callPrimary { session ->
            RetailerAddressPalletPreferenceQueries.singleOrNullByAddressToken(session, addressToken)!!
                .update(session, RetailerPalletPreference.DECLINED, otherUserToken)
        }

        val updated = transactor.callPrimaryReadOnly { session ->
            RetailerAddressPalletPreferenceQueries.singleOrNullByAddressToken(session, addressToken)!!
        }
        assertThat(updated.token).isEqualTo(token)
        assertThat(updated.palletPreference).isEqualTo(RetailerPalletPreference.DECLINED)
        assertThat(updated.updatedByUserToken).isEqualTo(otherUserToken)
        assertThat(updated.version).isEqualTo(1L)
    }

    @Test
    fun `a second row for the same address violates the unique index`() {
        val addressToken = Token.generate<ADDRESS>()
        transactor.callPrimary { session ->
            DbRetailerAddressPalletPreference.Factory.create(
                session,
                retailerToken,
                addressToken,
                RetailerPalletPreference.ACCEPTED,
                updatedByUserToken = null,
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                DbRetailerAddressPalletPreference.Factory.create(
                    session,
                    Token.generate<RETAILER>(),
                    addressToken,
                    RetailerPalletPreference.DECLINED,
                    updatedByUserToken = null,
                )
            }
        }.isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `listByAddressTokens returns only the requested addresses that have a row`() {
        val accepted = Token.generate<ADDRESS>()
        val declined = Token.generate<ADDRESS>()
        val unanswered = Token.generate<ADDRESS>()
        val other = Token.generate<ADDRESS>()
        transactor.callPrimary { session ->
            DbRetailerAddressPalletPreference.Factory.create(
                session,
                retailerToken,
                accepted,
                RetailerPalletPreference.ACCEPTED,
                updatedByUserToken = null,
            )
            DbRetailerAddressPalletPreference.Factory.create(
                session,
                retailerToken,
                declined,
                RetailerPalletPreference.DECLINED,
                updatedByUserToken = null,
            )
            DbRetailerAddressPalletPreference.Factory.create(
                session,
                retailerToken,
                other,
                RetailerPalletPreference.ACCEPTED,
                updatedByUserToken = null,
            )
        }

        val found = transactor.callPrimaryReadOnly { session ->
            RetailerAddressPalletPreferenceQueries.listByAddressTokens(session, listOf(accepted, declined, unanswered))
        }

        assertThat(found.associate { it.addressToken to it.palletPreference }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                accepted to RetailerPalletPreference.ACCEPTED,
                declined to RetailerPalletPreference.DECLINED,
            ),
        )
        val noneRequested = transactor.callPrimaryReadOnly { session ->
            RetailerAddressPalletPreferenceQueries.listByAddressTokens(session, listOf())
        }
        assertThat(noneRequested).isEmpty()
        val unansweredRow = transactor.callPrimaryReadOnly { session ->
            RetailerAddressPalletPreferenceQueries.singleOrNullByAddressToken(session, unanswered)
        }
        assertThat(unansweredRow).isNull()
    }
}
