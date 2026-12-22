package com.faire.catalogs.events

import com.faire.catalogs.bulk_products.BulkProductsServiceSourceChecker
import com.faire.catalogs.bulk_products.DbBulkProductsMigratingReplicatedEntity
import com.faire.multi_services.MigratingEntity
import com.faire.multi_services.MigratingEntityOwnershipChecker
import com.faire.multi_services.MigratingEntityOwnershipChecker.Result
import com.faire.multi_services.ownershipCheckWhenSubjectIs
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BulkProductsMigratingEntityOwnershipChecker @Inject constructor(
    private val bulkProductsServiceSourceChecker: BulkProductsServiceSourceChecker,
) : MigratingEntityOwnershipChecker {

    override fun isSourceForEntity(entity: MigratingEntity): Result =
        entity.ownershipCheckWhenSubjectIs<DbBulkProductsMigratingReplicatedEntity<*>> {
            bulkProductsServiceSourceChecker.isSourceForBrand(it.brandToken)
        }
}
