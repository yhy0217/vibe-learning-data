package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.ProductPrepackSettingsQueries
import com.faire.catalogs.products.ProductPrepackSettingsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductPrepackSettingsEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        productToken = testSetupHelper.publishProduct(brandToken = Token.generate<BRAND>()).token
    }

    private fun findSettings() = transactor.callReplicaReadOnly { session ->
        ProductPrepackSettingsQueries.findByProductTokens(session, listOf(productToken)).singleOrNull()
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

        with(findSettings()!!) {
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(sourceVersion).isEqualTo(1L)
            assertThat(enableOpenSizingForUnpublishedPrePacks).isTrue()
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

        with(findSettings()!!) {
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(enableOpenSizingForUnpublishedPrePacks).isFalse()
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

        with(findSettings()!!) {
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(enableOpenSizingForUnpublishedPrePacks).isFalse()
        }
    }

    @Test
    fun `advances the source version for a newer event even when the value is unchanged`() {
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
                enableOpenSizingForUnpublishedPrePacks = true,
            ),
        )

        with(findSettings()!!) {
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(enableOpenSizingForUnpublishedPrePacks).isTrue()
        }
    }

    @Test
    fun `does not let a stale event win after a newer one left the value unchanged`() {
        eventBus.simulatePublish(
            ProductPrepackSettingsEvent(
                version = 1L,
                productToken = productToken,
                enableOpenSizingForUnpublishedPrePacks = true,
            ),
        )
        eventBus.simulatePublish(
            ProductPrepackSettingsEvent(
                version = 3L,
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

        with(findSettings()!!) {
            assertThat(sourceVersion).isEqualTo(3L)
            assertThat(enableOpenSizingForUnpublishedPrePacks).isTrue()
        }
    }
}
