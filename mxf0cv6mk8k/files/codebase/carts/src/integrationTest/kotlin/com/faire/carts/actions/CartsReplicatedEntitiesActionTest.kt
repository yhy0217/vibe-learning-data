package com.faire.carts.actions

import com.faire.api.NotFoundException
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.FakeEnv
import com.faire.core.event.GetReplicatedEntitiesServiceRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsReplicatedEntitiesActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var replicatedEntitiesAction: ReplicatedEntitiesAction

    @Inject
    private lateinit var env: FakeEnv

    @Test
    fun `check replicated retailer is found and with correct version`() {
        val token = Token.generate<RETAILER>()
        val checkResponseBeforeReplication = replicatedEntitiesAction.GetReplicatedEntities(
            GetReplicatedEntitiesServiceRequest(entityTokens = listOf(token.id)),
        )
        assertThat(checkResponseBeforeReplication.entitiesResponse).isEmpty()

        val retailer = testSetupHelper.createRetailer(token = token)
        val notReplicatedRetailer = Token.generate<RETAILER>().id
        val checkResponseAfterReplication = replicatedEntitiesAction.GetReplicatedEntities(
            GetReplicatedEntitiesServiceRequest(entityTokens = listOf(token.id, notReplicatedRetailer)),
        )
        with(checkResponseAfterReplication.entitiesResponse.single()) {
            assertThat(sourceVersion).isEqualTo(0L)
            assertThat(entityToken).isEqualTo(retailer.token.id)
        }
    }

    @Test
    fun `check replicated product is found and with correct version`() {
        val token = Token.generate<PRODUCT>()
        val checkResponseBeforeReplication = replicatedEntitiesAction.GetReplicatedEntities(
            GetReplicatedEntitiesServiceRequest(entityTokens = listOf(token.id)),
        )
        assertThat(checkResponseBeforeReplication.entitiesResponse).isEmpty()

        val product = testSetupHelper.publishProduct(token = token)
        val notReplicatedProduct = Token.generate<PRODUCT>().id
        val checkResponseAfterReplication = replicatedEntitiesAction.GetReplicatedEntities(
            GetReplicatedEntitiesServiceRequest(entityTokens = listOf(token.id, notReplicatedProduct)),
        )
        with(checkResponseAfterReplication.entitiesResponse.single()) {
            assertThat(sourceVersion).isEqualTo(0L)
            assertThat(entityToken).isEqualTo(product.token.id)
        }
    }

    @Test
    fun `check replicated for multiple entities type`() {
        val productToken = Token.generate<PRODUCT>()
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.publishProduct(token = productToken)
        testSetupHelper.createRetailer(token = retailerToken)

        val checkResponseAfterReplication = replicatedEntitiesAction.GetReplicatedEntities(
            GetReplicatedEntitiesServiceRequest(entityTokens = listOf(retailerToken.id, productToken.id)),
        )

        assertThat(
            checkResponseAfterReplication.entitiesResponse.single { it.entityToken == productToken.id }.sourceVersion,
        ).isEqualTo(0L)
        assertThat(
            checkResponseAfterReplication.entitiesResponse.single { it.entityToken == retailerToken.id }.sourceVersion,
        ).isEqualTo(0L)
    }

    @Test
    fun `check replicated entities should fail in prod`() {
        env.of("production") {
            assertThrows<NotFoundException> {
                replicatedEntitiesAction.GetReplicatedEntities(GetReplicatedEntitiesServiceRequest(entityTokens = listOf()))
            }
        }
    }
}
