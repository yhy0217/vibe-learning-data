package com.faire.shipping.migrations.infra

import com.faire.common.toDateTime
import com.faire.core.env.SystemVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.GerReplicationJob
import com.faire.persistence.GerReplicationPayload
import com.faire.persistence.ReplicationCommand
import com.faire.persistence.ReplicationTargetDb
import com.faire.persistence.ServiceMigrationConfiguration
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingGerWiringTest {
    private val configVars = SystemVars()

    @ParameterizedTest
    @MethodSource("gerConfigurations")
    fun `GER is disabled by default and wraps payloads in a distinct job class`(
        configuration: ServiceMigrationConfiguration<*>,
        expectedJobClass: Class<out GerReplicationJob>,
        tableName: String,
        entityClassName: String,
    ) {
        with(configuration) {
            assertThat(gerPublishingEnabled(configVars)).isFalse()
            assertThat(gerConsumerEnabled(configVars)).isFalse()
            assertThat(cerOwnsReplication(configVars)).isFalse()

            val jobType = gerReplicationJobType!!
            assertThat(jobType.jobClass).isEqualTo(expectedJobClass)

            val payload = GerReplicationPayload(
                targetDb = ReplicationTargetDb.MYSQL,
                tableName = tableName,
                entityClassName = entityClassName,
                entityData = mapOf(),
                primaryKeyColumns = mapOf(),
                replicationTimestamp = 0L.toDateTime(),
                command = ReplicationCommand.INSERT,
            )
            val job = jobType.wrap(payload)
            assertThat(job.javaClass).isEqualTo(jobType.jobClass)
            assertThat(job.payload).isEqualTo(payload)
        }
    }

    @Test
    fun `each shipping GER configuration uses a distinct job class`() {
        val jobClasses = listOf(
            FaireOwnedShippingDbMigrationConfiguration,
            FulfillmentInboundShippingDbMigrationConfiguration,
            FulfillmentOrderShippingDbMigrationConfiguration,
            MainShippingDbMigrationConfiguration,
            ProductTokenShippingDbMigrationConfiguration,
            ScheduledPickupShippingDbMigrationConfiguration,
            ThirdPartyBillingShippingDbMigrationConfiguration,
        ).map { it.gerReplicationJobType!!.jobClass }

        assertThat(jobClasses).doesNotHaveDuplicates()
    }

    companion object {
        @JvmStatic
        fun gerConfigurations(): Stream<Arguments> = Stream.of(
            Arguments.of(
                FaireOwnedShippingDbMigrationConfiguration,
                FaireOwnedShippingEntityReplicationJob::class.java,
                "carrier_account_pool",
                "com.faire.shipping.persistence.DbCarrierAccountPool",
            ),
            Arguments.of(
                FulfillmentInboundShippingDbMigrationConfiguration,
                FulfillmentInboundShippingEntityReplicationJob::class.java,
                "fulfillment_inbound_shipments",
                "com.faire.fulfillment.persistence.DbFulfillmentInboundShipment",
            ),
            Arguments.of(
                FulfillmentOrderShippingDbMigrationConfiguration,
                FulfillmentOrderShippingEntityReplicationJob::class.java,
                "fulfillment_requests",
                "com.faire.fulfillment.persistence.DbFulfillmentRequest",
            ),
            Arguments.of(
                MainShippingDbMigrationConfiguration,
                MainShippingEntityReplicationJob::class.java,
                "shipments",
                "com.faire.shipping.persistence.DbShippingShipment",
            ),
            Arguments.of(
                ProductTokenShippingDbMigrationConfiguration,
                ProductTokenShippingEntityReplicationJob::class.java,
                "fulfillment_product_vendor_matches",
                "com.faire.fulfillment.persistence.DbFulfillmentProductVendorMatches",
            ),
            Arguments.of(
                ScheduledPickupShippingDbMigrationConfiguration,
                ScheduledPickupShippingEntityReplicationJob::class.java,
                "scheduled_pickups",
                "com.faire.shipments.DbScheduledPickup",
            ),
            Arguments.of(
                ThirdPartyBillingShippingDbMigrationConfiguration,
                ThirdPartyBillingShippingEntityReplicationJob::class.java,
                "third_party_billing_account_numbers",
                "com.faire.shipments.DbThirdPartyBillingAccountNumber",
            ),
        )
    }
}
