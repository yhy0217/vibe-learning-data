package com.faire.users

import com.faire.address.DbAddressReplicationView
import com.faire.persistence.Id

/**
 * Read-only view of address data for shipping service.
 * Extends DbAddressReplicationView to maintain compatibility with orders service during migration.
 */
interface DbShippingAddressView : DbAddressReplicationView {
    override val id: Id<out DbShippingAddressView>
}
