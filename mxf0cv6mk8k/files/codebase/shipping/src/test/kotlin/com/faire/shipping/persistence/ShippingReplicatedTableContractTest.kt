package com.faire.shipping.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.getTableName
import com.faire.persistence.isHibernateProperty
import com.faire.shipping.TestDb
import com.faire.shipping.backend_views.ShippingAddressMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.ShippingAutoReimbursementProfileMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.ShippingBrandMilestoneMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.ShippingBrandMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.ShippingBrandOrderMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.ShippingBrandShippingCarrierMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.ShippingInventoryLocationMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.ShippingRetailerMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.ShippingShipWithFaireAvailabilityServicesOverrideMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.ShippingTrackedDataShippingRateMysqlTestReplicationEventConsumer
import com.faire.shipping.backend_views.entityFor
import com.faire.shipping.backend_views.mysqlSchemaTwin
import com.faire.shipping.backend_views.replicationConsumerFor
import com.faire.shipping.persistence.ShippingReplicatedTable.Addresses
import com.faire.shipping.persistence.ShippingReplicatedTable.AutoReimbursementProfiles
import com.faire.shipping.persistence.ShippingReplicatedTable.BrandMilestones
import com.faire.shipping.persistence.ShippingReplicatedTable.BrandOrders
import com.faire.shipping.persistence.ShippingReplicatedTable.BrandShippingCarriers
import com.faire.shipping.persistence.ShippingReplicatedTable.Brands
import com.faire.shipping.persistence.ShippingReplicatedTable.InventoryLocations
import com.faire.shipping.persistence.ShippingReplicatedTable.Retailers
import com.faire.shipping.persistence.ShippingReplicatedTable.ShipWithFaireAvailableServicesOverrides
import com.faire.shipping.persistence.ShippingReplicatedTable.TrackedDataShippingRates
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import javax.persistence.Entity
import javax.persistence.Id
import javax.persistence.MappedSuperclass
import javax.persistence.Transient
import kotlin.reflect.KClass
import kotlin.reflect.KProperty
import kotlin.reflect.full.declaredMemberProperties
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.jvm.javaField

private val CRDB_REPLICATION_COLUMNS = setOf("version", "sourceVersion")

/**
 * Enforces the invariants that make a [ShippingReplicatedTable]'s two versions interchangeable views of one table, so
 * that they cannot drift apart silently as columns are added to either.
 *
 * Parameterized over the registry rather than looping inside each test, so that a failure names the table it belongs
 * to and so that an empty registry fails outright instead of passing vacuously.
 */
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingReplicatedTableContractTest {
    @ParameterizedTest
    @MethodSource("replicatedTables")
    fun `both versions map the declared table under distinct entity names`(table: ShippingReplicatedTable<*>) {
        val mysql = table.mysqlSchemaTwin()

        assertThat(table.crdbEntity.getTableName()).isEqualTo(table.tableName)
        assertThat(mysql.getTableName()).isEqualTo(table.tableName)
        assertThat(table.crdbEntity.entityName()).isNotEqualTo(mysql.entityName())
    }

    @ParameterizedTest
    @MethodSource("replicatedTables")
    fun `both versions share the shared column base`(table: ShippingReplicatedTable<*>) {
        val base = table.crdbEntity.java.superclass

        assertThat(base).isEqualTo(table.mysqlSchemaTwin().java.superclass)
        assertThat(base.isAnnotationPresent(MappedSuperclass::class.java)).isTrue()
    }

    @ParameterizedTest
    @MethodSource("replicatedTables")
    fun `crdb version adds only its key, replication plumbing and declared crdb-only columns to the shared base`(
        table: ShippingReplicatedTable<*>,
    ) {
        val properties = table.crdbEntity.declaredPersistentProperties()
        val keyProperties = properties.filterValues { it.hasFieldAnnotation<Id>() }

        assertThat(keyProperties).isNotEmpty()
        assertThat(properties.keys).containsExactlyInAnyOrderElementsOf(
            CRDB_REPLICATION_COLUMNS + keyProperties.keys + table.crdbOnlyColumns + table.columnsDeclaredInEntities(),
        )
        assertThat(table.crdbEntity.declaredProperty("id").hasFieldAnnotation<Transient>()).isTrue()
    }

    @ParameterizedTest
    @MethodSource("replicatedTables")
    fun `mysql version maps its own primary key and no replication or crdb-only columns`(
        table: ShippingReplicatedTable<*>,
    ) {
        val properties = table.mysqlSchemaTwin().declaredPersistentProperties()

        assertThat(properties.filterValues { it.hasFieldAnnotation<Id>() }).isNotEmpty()
        assertThat(properties).doesNotContainKey("sourceVersion")
        assertThat(properties.keys.intersect(table.crdbOnlyColumns)).isEmpty()
    }

    @ParameterizedTest
    @MethodSource("replicatedTables")
    fun `tests bind the mysql twin or crdb entity according to TestDb`(table: ShippingReplicatedTable<*>) {
        assertThat(table.entityFor(TestDb.MYSQL)).isEqualTo(table.mysqlSchemaTwin())
        assertThat(table.entityFor(TestDb.CRDB)).isEqualTo(table.crdbEntity)
        assertThat(table.entityFor(TestDb.MYSQL)).isNotEqualTo(table.entityFor(TestDb.CRDB))
    }

    @ParameterizedTest
    @MethodSource("replicatedTables")
    fun `crdb tests install the production replication consumer`(table: ShippingReplicatedTable<*>) {
        assertThat(table.replicationConsumerFor(TestDb.CRDB)).isEqualTo(table.consumer)
    }

    @ParameterizedTest
    @MethodSource("replicatedTables")
    fun `mysql tests install the mysql test replication consumer`(table: ShippingReplicatedTable<*>) {
        val expected = when (table) {
            is Addresses -> ShippingAddressMysqlTestReplicationEventConsumer::class
            is AutoReimbursementProfiles -> ShippingAutoReimbursementProfileMysqlTestReplicationEventConsumer::class
            is BrandMilestones -> ShippingBrandMilestoneMysqlTestReplicationEventConsumer::class
            is BrandShippingCarriers -> ShippingBrandShippingCarrierMysqlTestReplicationEventConsumer::class
            is Brands -> ShippingBrandMysqlTestReplicationEventConsumer::class
            is InventoryLocations -> ShippingInventoryLocationMysqlTestReplicationEventConsumer::class
            is Retailers -> ShippingRetailerMysqlTestReplicationEventConsumer::class
            is TrackedDataShippingRates -> ShippingTrackedDataShippingRateMysqlTestReplicationEventConsumer::class
            is BrandOrders -> ShippingBrandOrderMysqlTestReplicationEventConsumer::class
            is ShipWithFaireAvailableServicesOverrides ->
                ShippingShipWithFaireAvailabilityServicesOverrideMysqlTestReplicationEventConsumer::class
        }
        assertThat(table.replicationConsumerFor(TestDb.MYSQL)).isEqualTo(expected)
    }

    companion object {
        @JvmStatic
        fun replicatedTables(): Set<ShippingReplicatedTable<*>> = ShippingReplicatedTable.all
    }
}

private fun KClass<out DbEntity>.entityName(): String? = findAnnotation<Entity>()?.name

private fun KClass<out DbEntity>.declaredPersistentProperties(): Map<String, KProperty<*>> =
    declaredMemberProperties.filter { it.isHibernateProperty() }.associateBy { it.name }

private fun ShippingReplicatedTable<*>.columnsDeclaredInEntities(): Set<String> {
    if (crdbEntity.java.superclass != DbTimestampedEntity::class.java) {
        return setOf()
    }
    val crdbColumns = crdbEntity.declaredPersistentProperties().filterValues { !it.hasFieldAnnotation<Id>() }.keys
    val mysqlColumns = mysqlSchemaTwin().declaredPersistentProperties()
        .filterValues { !it.hasFieldAnnotation<Id>() }.keys - "id"
    assertThat(crdbColumns - CRDB_REPLICATION_COLUMNS - crdbOnlyColumns)
        .containsExactlyInAnyOrderElementsOf(mysqlColumns)
    return mysqlColumns
}

private fun KClass<out DbEntity>.declaredProperty(name: String): KProperty<*> =
    declaredMemberProperties.single { it.name == name }

private inline fun <reified A : Annotation> KProperty<*>.hasFieldAnnotation(): Boolean =
    javaField?.isAnnotationPresent(A::class.java) == true
