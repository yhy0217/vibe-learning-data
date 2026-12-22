package com.faire.shipping.backfills.drift_heal

import com.faire.common.mapToSet
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbEntity
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.GerColumnMappingGuard
import com.faire.persistence.MySqlReadWrite
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.ServiceMigrationConfiguration.MigratingEntity
import com.faire.persistence.TestDualDbCockroachDbModule
import com.faire.persistence.TransactorRouterModule
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.shipments.ShippingMigratingEntitiesModule
import com.faire.shipping.persistence.ShippingEntitiesModule
import com.google.inject.spi.Elements
import com.google.inject.spi.InstanceBinding
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.SessionFactory
import org.hibernate.engine.spi.SessionFactoryImplementor
import org.junit.Rule
import org.junit.Test
import javax.persistence.EntityListeners
import kotlin.reflect.KClass

private object ShippingProductionEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> =
        Elements.getElements(ShippingEntitiesModule, ShippingMigratingEntitiesModule)
            .asSequence()
            .filterIsInstance<InstanceBinding<*>>()
            .map { it.instance }
            .filterIsInstance<Class<*>>()
            .filter { DbEntity::class.java.isAssignableFrom(it) }
            .mapToSet { it.asSubclass(DbEntity::class.java).kotlin }
}

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingDriftHealColumnMappingComponentTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withDualDatabaseMode()
        .addExtraModules(
            ShippingProductionEntitiesModule,
            TestDualDbCockroachDbModule(),
            TransactorRouterModule(defaultDatabaseType = DatabaseType.MYSQL),
            DatabaseSelectorModule(),
            TestJobPublisherModule(),
        )
        .build()

    @Inject
    @MySqlReadWrite
    private lateinit var mysqlSessionFactory: SessionFactory

    @Inject
    @CrdbReadWrite
    private lateinit var crdbSessionFactory: SessionFactory

    @Test
    fun `no writable migrating shipping entity mapped on MySQL maps a column the GER writer cannot replicate`() {
        assertNoUnreplicableColumns(DatabaseType.MYSQL, mysqlSessionFactory)
    }

    @Test
    fun `no writable migrating shipping entity mapped on CRDB maps a column the GER writer cannot replicate`() {
        assertNoUnreplicableColumns(DatabaseType.CRDB, crdbSessionFactory)
    }

    private fun assertNoUnreplicableColumns(db: DatabaseType, factory: SessionFactory) {
        val sessionFactory = factory.unwrap(SessionFactoryImplementor::class.java)
        val entityClasses = writableMigratingEntityClasses(sessionFactory)
        assertThat(entityClasses).describedAs("migrating entities mapped on $db").isNotEmpty()

        assertThat(GerColumnMappingGuard.findViolations(sessionFactory, entityClasses))
            .describedAs("columns the GER writer cannot replicate on $db")
            .isEmpty()
    }

    private fun writableMigratingEntityClasses(sessionFactory: SessionFactoryImplementor): List<Class<out DbEntity>> {
        return sessionFactory.metamodel.entities
            .asSequence()
            .map { it.javaType }
            .filter { MigratingEntity::class.java.isAssignableFrom(it) && !isReadOnlyView(it) }
            .map { it.asSubclass(DbEntity::class.java) }
            .toList()
    }

    private fun isReadOnlyView(entityClass: Class<*>): Boolean {
        val listeners = entityClass.getAnnotation(EntityListeners::class.java)?.value ?: return false
        return ReadOnlyEntity::class in listeners
    }
}
