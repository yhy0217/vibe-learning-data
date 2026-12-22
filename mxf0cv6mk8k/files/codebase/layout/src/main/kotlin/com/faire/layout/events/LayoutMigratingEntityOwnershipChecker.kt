package com.faire.layout.events

import com.faire.multi_services.MigratingEntity
import com.faire.multi_services.MigratingEntityOwnershipChecker
import com.faire.multi_services.MigratingEntityOwnershipChecker.Result
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutMigratingEntityOwnershipChecker @Inject constructor() : MigratingEntityOwnershipChecker {

    override fun isSourceForEntity(entity: MigratingEntity): Result = Result.NOT_SOURCE
}
