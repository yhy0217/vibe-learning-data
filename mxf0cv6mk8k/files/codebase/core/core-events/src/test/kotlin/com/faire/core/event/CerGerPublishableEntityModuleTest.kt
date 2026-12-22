package com.faire.core.event

import com.faire.api.isIllegalStateException
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class CerGerPublishableEntityModuleTest {
    @Test
    fun `getEventPublishedByCerGerEntity extracts event from direct implemented class`() {
        assertThat(getEventPublishedByCerGerEntity(DirectImplementation::class.java))
            .isEqualTo(TestCerGerEvent::class.java)
    }

    @Test
    fun `getEventPublishedByCerGerEntity extracts event from indirect implementation via overridden method`() {
        assertThat(getEventPublishedByCerGerEntity(IndirectImplementation::class.java))
            .isEqualTo(TestCerGerEvent::class.java)
    }

    @Test
    fun `getEventPublishedByCerGerEntity fails to extract event from double indirect implementation with no override`() {
        assertThatThrownBy { getEventPublishedByCerGerEntity(DoubleIndirectionFails::class.java) }
            .isIllegalStateException()
            .hasMessageContainingAll(
                "Unable to compute published event type for ${DoubleIndirectionFails::class.java.name}",
                "Directly implement ${CerGerPublishableEntity::class.simpleName}<E>",
            )
    }

    @Test
    fun `CerGerPublishableEntityModule resolves event type for MigratingEntity implementor`() {
        val module = CerGerPublishableEntityModule<DirectMigratingImplementation>()
        assertThat(module).isNotNull()
    }

    private interface DirectImplementation : CerGerPublishableEntity<TestCerGerEvent>

    private open class IndirectImplementation : DirectImplementation {
        override val version: Long = 0L

        override fun getEvent(wireAdapter: WireAdapter): TestCerGerEvent {
            throw NotImplementedError()
        }
    }

    private class DoubleIndirectionFails : IndirectImplementation()

    private class DirectMigratingImplementation :
        DbEntity,
        CerGerPublishableEntity<TestCerGerEvent>,
        ServiceMigrationConfiguration.MigratingEntity {
        override lateinit var id: Id<DirectMigratingImplementation>
        override val version: Long = 0L
        override val configuration: ServiceMigrationConfiguration<*> = TestMigrationConfiguration
        override fun writeEnforcementEnabled(settings: Settings): Boolean = false
        override fun checkTargetDatabase(settings: Settings, dbType: DatabaseType): String? = null
        override fun getEvent(wireAdapter: WireAdapter): TestCerGerEvent {
            throw NotImplementedError()
        }
    }

    private object TestMigrationConfiguration : ServiceMigrationConfiguration<Unit>() {
        override fun enableShadowReads(settings: Settings): Boolean = false
        override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean = false
        override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean = false
        override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean = false
        override fun experimentId(identifier: Unit): ExperimentId = ExperimentId.NONE
    }

    private data class TestCerGerEvent(
        override val version: Long = 0L,
        override var performCerReplication: Boolean? = true,
    ) : GerCerVersionedEntityEvent {
        override fun shardingKey(): String = "test"
    }
}
