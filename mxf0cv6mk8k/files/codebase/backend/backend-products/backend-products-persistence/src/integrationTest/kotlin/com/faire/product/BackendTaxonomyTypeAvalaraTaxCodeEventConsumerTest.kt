package com.faire.product

import com.faire.catalogs.products.createTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.products.updateTaxonomyTypeAvalaraTaxCode
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendTaxonomyTypeAvalaraTaxCodeEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `replicates taxonomy type avalara tax code on create and update`() {
        val taxonomyTypeToken = Token.generate<TAXONOMY_TYPE>()
        serviceEventFixture.createTaxonomyTypeAvalaraTaxCode(
            taxonomyTypeToken = taxonomyTypeToken,
            avalaraTaxCode = "T0000000",
            isRisky = false,
        )

        transactor.callReplicaReadOnly { session ->
            val entity = BackendTaxonomyTypeAvalaraTaxCodeQueries.singleOrNullByTaxonomyTypeToken(
                session,
                taxonomyTypeToken,
            )!!
            assertThat(entity.taxonomyTypeToken).isEqualTo(taxonomyTypeToken)
            assertThat(entity.avalaraTaxCode).isEqualTo("T0000000")
            assertThat(entity.isRisky).isFalse()
            assertThat(entity.sourceVersion).isEqualTo(1L)
        }

        serviceEventFixture.updateTaxonomyTypeAvalaraTaxCode(taxonomyTypeToken) { event ->
            event.copy(avalaraTaxCode = "T1111111", isRisky = true)
        }

        transactor.callReplicaReadOnly { session ->
            val entity = BackendTaxonomyTypeAvalaraTaxCodeQueries.singleOrNullByTaxonomyTypeToken(
                session,
                taxonomyTypeToken,
            )!!
            assertThat(entity.avalaraTaxCode).isEqualTo("T1111111")
            assertThat(entity.isRisky).isTrue()
            assertThat(entity.sourceVersion).isEqualTo(2L)
        }
    }
}
