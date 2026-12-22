package com.faire.shipments.events

import com.faire.core.env.ServiceName
import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.multi_services.MigratingEntityOwnershipChecker.Result
import com.faire.multi_services.MigratingSourceOfTruthChecker
import com.faire.multi_services.MigratingSourceOfTruthChecker.EnforcementMode
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingMigratingEntityOwnershipCheckerTest {

    private val sourceOfTruthChecker: MigratingSourceOfTruthChecker<DbShippingMigratingReplicatedEntity<*>> = mockk()

    private fun checkerFor(serviceName: String) =
        ShippingMigratingEntityOwnershipChecker(
            serviceName = ServiceName(serviceName),
            sourceOfTruthChecker = sourceOfTruthChecker,
        )

    @Test
    fun `returns CANNOT_DETERMINE for non-shipping migrating entities`() {
        assertThat(checkerFor("shipping").isSourceForEntity(NonShippingEntity()))
            .isEqualTo(Result.CANNOT_DETERMINE)
    }

    @Test
    fun `returns CANNOT_DETERMINE when entity enforcement is DISABLED`() {
        every { sourceOfTruthChecker.enforcementMode(TestShippingEntity::class) } returns EnforcementMode.DISABLED

        assertThat(checkerFor("backend").isSourceForEntity(TestShippingEntity()))
            .isEqualTo(Result.CANNOT_DETERMINE)
    }

    @Test
    fun `returns IS_SOURCE in SHADOW mode from either service`() {
        every { sourceOfTruthChecker.enforcementMode(TestShippingEntity::class) } returns EnforcementMode.SHADOW

        assertThat(checkerFor("backend").isSourceForEntity(TestShippingEntity()))
            .isEqualTo(Result.IS_SOURCE)
        assertThat(checkerFor("shipping").isSourceForEntity(TestShippingEntity()))
            .isEqualTo(Result.IS_SOURCE)
    }

    @Test
    fun `returns IS_SOURCE in ENFORCE mode when current service is shipping`() {
        every { sourceOfTruthChecker.enforcementMode(TestShippingEntity::class) } returns EnforcementMode.ENFORCE

        assertThat(checkerFor("shipping").isSourceForEntity(TestShippingEntity()))
            .isEqualTo(Result.IS_SOURCE)
    }

    @Test
    fun `returns NOT_SOURCE in ENFORCE mode when current service is not shipping`() {
        every { sourceOfTruthChecker.enforcementMode(TestShippingEntity::class) } returns EnforcementMode.ENFORCE

        assertThat(checkerFor("backend").isSourceForEntity(TestShippingEntity()))
            .isEqualTo(Result.NOT_SOURCE)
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
