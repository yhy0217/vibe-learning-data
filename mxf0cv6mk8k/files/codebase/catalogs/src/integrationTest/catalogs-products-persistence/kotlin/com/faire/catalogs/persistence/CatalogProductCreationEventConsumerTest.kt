package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductCreationSourceQueries
import com.faire.catalogs.products.ProductCreationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.product.adminBulkUpload
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogProductCreationEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        productToken = Token.generate()
        brandToken = Token.generate()
    }

    @Test
    @RunJobs
    fun `consume product creation event before product event with catalogs source of truth creates an entity`() {
        eventBus.simulatePublish(
            ProductCreationEvent(
                token = productToken,
                time = null,
                source = ProductCreationSource.adminBulkUpload,
                brandToken = brandToken,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductCreationSourceQueries.existsByProductToken(session, productToken)).isTrue()
        }
    }
}
