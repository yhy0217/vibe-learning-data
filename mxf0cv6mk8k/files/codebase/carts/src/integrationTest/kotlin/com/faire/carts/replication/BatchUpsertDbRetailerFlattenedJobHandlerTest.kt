package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbRetailerFlattenedTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BatchUpsertDbRetailerFlattenedJobHandlerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    fun `job inserts a flattened retailer that does not exist yet`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(token = retailerToken, name = "Insert Me")
        deleteFlattenedRetailer(retailerToken)

        jobPublisher.publish(BatchUpsertDbRetailerFlattenedJob(setOf(retailerToken)))

        with(loadFlattenedRetailer(retailerToken)!!) {
            assertThat(token).isEqualTo(retailerToken)
            assertThat(name).isEqualTo("Insert Me")
        }
    }

    @Test
    fun `job refreshes an existing flattened retailer from the replicated retailer`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(token = retailerToken, name = "Before")
        makeFlattenedRetailerStale(retailerToken)

        jobPublisher.publish(BatchUpsertDbRetailerFlattenedJob(setOf(retailerToken)))

        assertThat(loadFlattenedRetailer(retailerToken)!!.name).isEqualTo("Before")
    }

    @Test
    fun `job upserts every retailer in the batch`() {
        val firstRetailerToken = Token.generate<RETAILER>()
        val secondRetailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(token = firstRetailerToken, name = "First")
        testSetupHelper.createRetailer(token = secondRetailerToken, name = "Second")
        deleteFlattenedRetailer(firstRetailerToken)
        deleteFlattenedRetailer(secondRetailerToken)

        jobPublisher.publish(BatchUpsertDbRetailerFlattenedJob(setOf(firstRetailerToken, secondRetailerToken)))

        assertThat(loadFlattenedRetailer(firstRetailerToken)!!.name).isEqualTo("First")
        assertThat(loadFlattenedRetailer(secondRetailerToken)!!.name).isEqualTo("Second")
    }

    @Test
    fun `job ignores retailers that have not been replicated`() {
        val retailerToken = Token.generate<RETAILER>()

        jobPublisher.publish(BatchUpsertDbRetailerFlattenedJob(setOf(retailerToken)))

        assertThat(loadFlattenedRetailer(retailerToken)).isNull()
    }

    private fun loadFlattenedRetailer(retailerToken: Token<RETAILER>) = transactor.callPrimaryReadOnly { session ->
        session.createYawnCriteria(DbRetailerFlattenedTable) { retailers ->
            addEq(retailers.token, retailerToken)
        }.uniqueResult()?.cartRetailer
    }

    private fun deleteFlattenedRetailer(retailerToken: Token<RETAILER>) {
        transactor.callPrimary { session ->
            val dbRetailerFlattened = session.createYawnCriteria(DbRetailerFlattenedTable) { retailers ->
                addEq(retailers.token, retailerToken)
            }.uniqueResult()!!
            session.delete(dbRetailerFlattened)
        }
    }

    private fun makeFlattenedRetailerStale(retailerToken: Token<RETAILER>) {
        transactor.callPrimary { session ->
            val dbRetailerFlattened = session.createYawnCriteria(DbRetailerFlattenedTable) { retailers ->
                addEq(retailers.token, retailerToken)
            }.uniqueResult()!!
            dbRetailerFlattened.cartRetailer = dbRetailerFlattened.cartRetailer.copy(name = "Stale")
            session.update(dbRetailerFlattened)
        }
    }
}
