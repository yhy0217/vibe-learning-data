package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.persistence.WriteSession

internal interface InventoryAlertTransitionListener {
    fun onTransitionRecorded(session: WriteSession, transition: DbProductInventoryStatusTransition)
}
