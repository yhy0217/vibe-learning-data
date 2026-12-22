package com.faire.shipments.events

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.multi_services.MigratingSourceOfTruthChecker.EnforcementMode
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.settings.FakeSettings
import com.faire.shipments.events.ShippingMigratingSetting.SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES
import com.faire.shipments.events.ShippingMigratingSetting.SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class RealShippingMigratingSourceOfTruthCheckerTest {
    private val settings = FakeSettings.create(definitions = setOf(ShippingMigratingSetting))
    private val checker = RealShippingMigratingSourceOfTruthChecker(settingsProvider = { settings })

    @BeforeEach
    fun resetSettings() {
        settings.writeSingleValue(SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES, listOf())
        settings.writeSingleValue(SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES, listOf())
    }

    @Test
    fun `returns DISABLED when entity is in neither list`() {
        assertThat(checker.enforcementMode(TestShippingEntity::class))
            .isEqualTo(EnforcementMode.DISABLED)
    }

    @Test
    fun `returns SHADOW when entity is only in the shadow list`() {
        settings.writeSingleValue(SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES, listOf("TestShippingEntity"))

        assertThat(checker.enforcementMode(TestShippingEntity::class))
            .isEqualTo(EnforcementMode.SHADOW)
    }

    @Test
    fun `returns ENFORCE when entity is only in the enforce list`() {
        settings.writeSingleValue(SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES, listOf("TestShippingEntity"))

        assertThat(checker.enforcementMode(TestShippingEntity::class))
            .isEqualTo(EnforcementMode.ENFORCE)
    }

    @Test
    fun `ENFORCE wins when entity is in both lists`() {
        settings.writeSingleValue(SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES, listOf("TestShippingEntity"))
        settings.writeSingleValue(SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES, listOf("TestShippingEntity"))

        assertThat(checker.enforcementMode(TestShippingEntity::class))
            .isEqualTo(EnforcementMode.ENFORCE)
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
}
