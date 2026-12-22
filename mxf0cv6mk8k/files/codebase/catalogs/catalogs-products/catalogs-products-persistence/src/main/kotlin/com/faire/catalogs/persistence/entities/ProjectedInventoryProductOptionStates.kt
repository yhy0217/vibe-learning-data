package com.faire.catalogs.persistence.entities

import com.faire.catalogs.inventory.api.InventoryProductOptionStates
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import org.joda.time.DateTime

internal data class ProjectedInventoryProductOptionStates(
    override val state: State,
    override val lifecycleState: LifecycleState,
    override val backorderedUntilDate: DateTime?,
) : InventoryProductOptionStates
