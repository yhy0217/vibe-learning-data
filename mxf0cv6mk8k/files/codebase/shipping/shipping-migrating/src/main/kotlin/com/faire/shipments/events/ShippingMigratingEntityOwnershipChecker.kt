package com.faire.shipments.events

import com.faire.core.env.ServiceName
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.multi_services.MigratingEntity
import com.faire.multi_services.MigratingEntityOwnershipChecker
import com.faire.multi_services.MigratingEntityOwnershipChecker.Result
import com.faire.multi_services.MigratingSourceOfTruthChecker
import com.faire.multi_services.MigratingSourceOfTruthChecker.EnforcementMode
import com.faire.shipments.ShippingAppName.SHIPPING_APP_NAME
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class ShippingMigratingEntityOwnershipChecker @Inject internal constructor(
    serviceName: ServiceName,
    private val sourceOfTruthChecker: MigratingSourceOfTruthChecker<DbShippingMigratingReplicatedEntity<*>>,
) : MigratingEntityOwnershipChecker {

    private val isShippingService: Boolean = serviceName.serviceName == SHIPPING_APP_NAME

    override fun isSourceForEntity(entity: MigratingEntity): Result {
        val shippingEntity = entity as? DbShippingMigratingReplicatedEntity<*>
            ?: return Result.CANNOT_DETERMINE

        return when (sourceOfTruthChecker.enforcementMode(shippingEntity::class)) {
            EnforcementMode.DISABLED -> Result.CANNOT_DETERMINE
            EnforcementMode.SHADOW -> {
                if (!isShippingService) {
                    val error = IllegalStateException(
                        "Shadow-mode shipping write violation: ${entity::class.simpleName}",
                    )
                    logger.warn(
                        error,
                        "Shadow-mode shipping write violation: ${entity::class.simpleName}",
                        mapOf(
                            "faire.entity.class" to (entity::class.qualifiedName.orEmpty()),
                            "faire.shipping.enforcement_mode" to "SHADOW",
                        ),
                    )
                }
                Result.IS_SOURCE
            }
            EnforcementMode.ENFORCE ->
                if (isShippingService) Result.IS_SOURCE else Result.NOT_SOURCE
        }
    }
}
