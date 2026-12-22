package com.faire.shipments.events

import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingMigratingEntityProductAreaOverrideTest {

    private val override = ShippingMigratingEntityProductAreaOverride()

    @Test
    fun `returns SHIPPING for shipping migrating entities`() {
        assertThat(override.overrideProductAreaForEntity(TestShippingEntity()))
            .isEqualTo(ProductArea.SHIPPING)
    }

    @Test
    fun `returns null for non-shipping entities`() {
        assertThat(override.overrideProductAreaForEntity(NonShippingEntity()))
            .isNull()
    }

    private class TestShippingEntity : DbShippingMigratingReplicatedEntity<ShippingPlaceholderEvent> {
        override lateinit var id: Id<TestShippingEntity>
        override var sourceVersion: Long = 0L

        @Transient
        override var wasReplicated: Boolean = false

        override fun sync(event: ShippingPlaceholderEvent) = Unit
        override fun initialize(session: WriteSession, event: ShippingPlaceholderEvent) {
            this.id = Id.generate()
        }
    }

    private class NonShippingEntity : DbMigratingReplicatedEntity<ShippingPlaceholderEvent> {
        override lateinit var id: Id<NonShippingEntity>
        override var sourceVersion: Long = 0L

        @Transient
        override var wasReplicated: Boolean = false

        override fun sync(event: ShippingPlaceholderEvent) = Unit
        override fun initialize(session: WriteSession, event: ShippingPlaceholderEvent) {
            this.id = Id.generate()
        }
    }
}
