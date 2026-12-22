package com.faire.catalogs.tax

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.products.tax.TaxonomyTypeAvalaraTaxCodeEvent
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class TaxonomyTypeAvalaraTaxCodeEventEmissionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var taxonomyTypeAvalaraTaxCodeFactory: DbTaxonomyTypeAvalaraTaxCode.Factory

    @BeforeEach
    fun setUp() {
        // Clear any existing events
        eventBus.clearEvents<TaxonomyTypeAvalaraTaxCodeEvent>()
    }

    @Test
    @RunJobs
    fun `create taxonomy type avalara tax code emits event`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(
            name = "Test Taxonomy",
            groupName = "Test Group",
            deleted = false,
        )

        transactor.callPrimary { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, taxonomyType.token)!!
            taxonomyTypeAvalaraTaxCodeFactory.create(
                session = session,
                taxonomyTypeToken = dbTaxonomyType.token,
                avalaraTaxCode = "P0000000",
                isRisky = true,
            )
        }

        with(eventBus.takeEvents<TaxonomyTypeAvalaraTaxCodeEvent>().single()) {
            assertThat(taxonomyTypeToken).isEqualTo(taxonomyType.token)
            assertThat(avalaraTaxCode).isEqualTo("P0000000")
            assertThat(isRisky).isTrue()
            assertThat(version).isEqualTo(0)
        }
    }
}
