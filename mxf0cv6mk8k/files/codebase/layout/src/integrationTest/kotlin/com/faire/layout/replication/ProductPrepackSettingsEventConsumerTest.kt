package com.faire.layout.replication

import com.faire.catalogs.products.ProductPrepackSettingsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.ProductPrepackSettingsQueries
import com.faire.persistence.Transactor
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@DisableInjectorCache
internal class ProductPrepackSettingsEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = testSetupHelper.createBrand().token
        productToken = testSetupHelper.createProductForBrand(brandToken).token
    }

    @Test
    fun `replicates product prepack settings from an event`() {
        eventBus.simulatePublish(
            ProductPrepackSettingsEvent(
                version = 1L,
                productToken = productToken,
                enableOpenSizingForUnpublishedPrePacks = true,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val settings = ProductPrepackSettingsQueries
                .findByProductTokens(session, setOf(productToken))
                .getValue(productToken)
            with(settings) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(enableOpenSizingForUnpublishedPrePacks).isTrue()
            }
        }
    }

    @Test
    fun `updates existing prepack settings when a newer event arrives`() {
        eventBus.simulatePublish(
            ProductPrepackSettingsEvent(
                version = 1L,
                productToken = productToken,
                enableOpenSizingForUnpublishedPrePacks = true,
            ),
        )

        eventBus.simulatePublish(
            ProductPrepackSettingsEvent(
                version = 2L,
                productToken = productToken,
                enableOpenSizingForUnpublishedPrePacks = false,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val settings = ProductPrepackSettingsQueries
                .findByProductTokens(session, setOf(productToken))
                .getValue(productToken)
            with(settings) {
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(enableOpenSizingForUnpublishedPrePacks).isFalse()
            }
        }
    }

    @Test
    fun `ignores an older event for an existing product`() {
        eventBus.simulatePublish(
            ProductPrepackSettingsEvent(
                version = 2L,
                productToken = productToken,
                enableOpenSizingForUnpublishedPrePacks = false,
            ),
        )

        eventBus.simulatePublish(
            ProductPrepackSettingsEvent(
                version = 1L,
                productToken = productToken,
                enableOpenSizingForUnpublishedPrePacks = true,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val settings = ProductPrepackSettingsQueries
                .findByProductTokens(session, setOf(productToken))
                .getValue(productToken)
            with(settings) {
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(enableOpenSizingForUnpublishedPrePacks).isFalse()
            }
        }
    }
}
