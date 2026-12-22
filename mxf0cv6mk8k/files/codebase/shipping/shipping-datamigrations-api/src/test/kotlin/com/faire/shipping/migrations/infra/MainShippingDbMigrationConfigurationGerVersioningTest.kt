package com.faire.shipping.migrations.infra

import com.faire.core.cache.WireAdapter
import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.event.GerCerVersionedEntityEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DatabaseType
import com.faire.persistence.GerVersioningColumnName
import com.faire.persistence.ReplicationTargetDb
import com.faire.persistence.ServiceMigrationConfiguration.MigratingEntity
import com.faire.settings.Settings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class MainShippingDbMigrationConfigurationGerVersioningTest {

    @Test
    fun `CerGer entity to MySQL overrides to SOURCE_VERSION`() {
        val override = MainShippingDbMigrationConfiguration.getGerVersioningColumnNameOverride(
            entity = FakeCerGerEntity(),
            targetDb = ReplicationTargetDb.MYSQL,
        )

        assertThat(override).isEqualTo(GerVersioningColumnName.SOURCE_VERSION)
    }

    @Test
    fun `CerGer entity to CRDB has no override`() {
        val override = MainShippingDbMigrationConfiguration.getGerVersioningColumnNameOverride(
            entity = FakeCerGerEntity(),
            targetDb = ReplicationTargetDb.COCKROACHDB,
        )

        assertThat(override).isNull()
    }

    @Test
    fun `non-CerGer entity to MySQL has no override`() {
        val override = MainShippingDbMigrationConfiguration.getGerVersioningColumnNameOverride(
            entity = FakeNonCerGerEntity(),
            targetDb = ReplicationTargetDb.MYSQL,
        )

        assertThat(override).isNull()
    }
}

private class FakeCerGerEntity :
    MigratingEntity,
    CerGerPublishableEntity<FakeCerGerEvent> {
    override val configuration = MainShippingDbMigrationConfiguration
    override val version: Long = 1L

    override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    override fun checkTargetDatabase(settings: Settings, dbType: DatabaseType): String? = null
    override fun getEvent(wireAdapter: WireAdapter): FakeCerGerEvent = FakeCerGerEvent(version)
}

private data class FakeCerGerEvent(override val version: Long) : GerCerVersionedEntityEvent {
    override var performCerReplication: Boolean? = true
    override fun shardingKey(): String = version.toString()
}

private class FakeNonCerGerEntity : MigratingEntity {
    override val configuration = MainShippingDbMigrationConfiguration

    override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    override fun checkTargetDatabase(settings: Settings, dbType: DatabaseType): String? = null
}
