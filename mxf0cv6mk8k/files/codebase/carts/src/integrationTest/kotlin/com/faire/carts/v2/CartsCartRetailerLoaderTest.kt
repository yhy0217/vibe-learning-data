package com.faire.carts.v2

import com.faire.api.isNotFound
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbRetailerFlattenedTable
import com.faire.carts.persistence.RetailerQueries
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.idv.BusinessIdentifier.IdentifierState.VALID
import com.faire.proto.idv.BusinessIdentifier.IdentifierType.AUSTRALIA_GST
import com.faire.proto.idv.BusinessIdentifier.IdentifierType.VAT
import com.faire.retailers.BusinessIdentifierEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsCartRetailerLoaderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cartRetailerLoader: CartRetailerLoader

    @Test
    fun `loads the flattened retailer when it exists`() {
        val (retailerToken, _) = createRetailer(name = "Flattened Retailer")

        assertThat(cartRetailerLoader.loadCartRetailer(retailerToken).name).isEqualTo("Flattened Retailer")
    }

    @Test
    fun `falls back to the replicated retailer when the flattened retailer is missing`() {
        val (retailerToken, overrideBrandTokens) = createRetailer(name = "Racing Retailer")
        val fromFlattened = cartRetailerLoader.loadCartRetailer(retailerToken)

        deleteFlattenedRetailer(retailerToken)

        val fromReplicatedRetailer = cartRetailerLoader.loadCartRetailer(retailerToken)
        assertThat(fromReplicatedRetailer)
            .usingRecursiveComparison()
            .ignoringCollectionOrder()
            .isEqualTo(fromFlattened)
        with(fromReplicatedRetailer) {
            assertThat(name).isEqualTo("Racing Retailer")
            assertThat(bestLocation).isNotNull()
            assertThat(taxIdentifiers.map { it.identifierType to it.identifierValue }).containsExactlyInAnyOrder(
                VAT to "12345",
                AUSTRALIA_GST to "67890",
            )
            assertThat(orderMinimumOverrides.map { it.brandToken }).containsExactlyInAnyOrderElementsOf(
                overrideBrandTokens.map { it.id },
            )
            assertThat(emailAddress).isEqualTo("owner@faire.com")
        }
    }

    @Test
    fun `loadCartRetailers batch-loads collections without duplicating bag entries`() {
        val first = createRetailer(name = "First")
        val second = createRetailer(name = "Second")

        val cartRetailers = transactor.callReplicaReadOnly { session ->
            RetailerQueries.loadCartRetailers(session, listOf(first.first, second.first))
        }

        assertThat(cartRetailers).hasSize(2)
        for ((retailerToken, overrideBrandTokens) in listOf(first, second)) {
            val cartRetailer = cartRetailers.single { it.token == retailerToken }
            assertThat(cartRetailer.taxIdentifiers.map { it.identifierType to it.identifierValue })
                .containsExactlyInAnyOrder(VAT to "12345", AUSTRALIA_GST to "67890")
            assertThat(cartRetailer.orderMinimumOverrides.map { it.brandToken })
                .containsExactlyInAnyOrderElementsOf(overrideBrandTokens.map { it.id })
        }
    }

    @Test
    fun `throws when the retailer has not been replicated`() {
        assertThatThrownBy {
            cartRetailerLoader.loadCartRetailer(Token.generate())
        }.isNotFound()
    }

    private fun createRetailer(name: String): Pair<Token<RETAILER>, List<Token<BRAND>>> {
        val retailerToken = Token.generate<RETAILER>()
        val overrideBrandTokens = List(2) { Token.generate<BRAND>() }
        for (overrideBrandToken in overrideBrandTokens) { testSetupHelper.createBrand(token = overrideBrandToken) }
        val ownerUser = testSetupHelper.createUser(emailAddress = "owner@faire.com")

        testSetupHelper.createRetailer(
            name = name,
            token = retailerToken,
            bestLocation = Address(
                token = Token.generate<ADDRESS>().id,
                address1 = "300 California St",
                city = "San Francisco",
                state = "California",
                stateOrProvince = USA_CA,
                postalCode = "94105",
                country = "USA",
                latitude = 37.793450,
                longitude = -122.400340,
            ),
            businessIdentifiers = listOf(
                BusinessIdentifierEvent(type = VAT, value = "12345", state = VALID, isForDefaultStore = true),
                BusinessIdentifierEvent(type = AUSTRALIA_GST, value = "67890", state = VALID, isForDefaultStore = true),
            ),
            overrideBrandTokens = overrideBrandTokens,
            ownerUserToken = ownerUser.token,
        )

        return retailerToken to overrideBrandTokens
    }

    private fun deleteFlattenedRetailer(retailerToken: Token<RETAILER>) {
        transactor.callPrimary { session ->
            val dbRetailerFlattened = session.createYawnCriteria(DbRetailerFlattenedTable) { retailers ->
                addEq(retailers.token, retailerToken)
            }.uniqueResult()!!
            session.delete(dbRetailerFlattened)
        }
    }
}
