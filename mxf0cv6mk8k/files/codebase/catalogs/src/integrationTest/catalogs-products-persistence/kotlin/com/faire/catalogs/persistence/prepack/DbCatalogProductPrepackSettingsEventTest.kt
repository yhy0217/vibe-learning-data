package com.faire.catalogs.persistence.prepack

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductPrepackSettings
import com.faire.catalogs.persistence.prepack.queries.ProductPrepackSettingsQueries
import com.faire.catalogs.products.ProductPrepackSettingsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class DbCatalogProductPrepackSettingsEventTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbCatalogProductPrepackSettings.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `publishes event on create`() {
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = productToken,
                enableOpenSizingForUnpublishedPrePacks = true,
            )
        }

        val events = eventBus.takeEvents<ProductPrepackSettingsEvent>()
        assertThat(events).hasSize(1)

        with(events.single()) {
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(enableOpenSizingForUnpublishedPrePacks).isTrue()
            assertThat(version).isEqualTo(0L)
        }
    }

    @Test
    fun `publishes event on update`() {
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = productToken,
                enableOpenSizingForUnpublishedPrePacks = true,
            )
        }

        eventBus.takeEvents<ProductPrepackSettingsEvent>()

        transactor.callPrimary { session ->
            val dbSettings = ProductPrepackSettingsQueries.findByProductToken(session, productToken)!!
            dbSettings.enableOpenSizingForUnpublishedPrePacks = false
            session.update(dbSettings)
        }

        val updateEvents = eventBus.takeEvents<ProductPrepackSettingsEvent>()
        assertThat(updateEvents).hasSize(1)

        with(updateEvents.single()) {
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(enableOpenSizingForUnpublishedPrePacks).isFalse()
            assertThat(version).isEqualTo(1L)
        }
    }
}
