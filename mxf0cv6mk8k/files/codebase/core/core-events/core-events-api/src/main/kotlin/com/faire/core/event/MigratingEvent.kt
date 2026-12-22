
package com.faire.core.event

import com.faire.core.env.ServiceName

/**
 * Defines an event for an entity that is in the process of being migrated from one service to another.
 *
 * Implementing this interface is required to correctly handle sending and receiving of events for entities
 * that are being migrated.
 */
interface MigratingEvent : Event {
    // this is populated in the EntityChangedEventJobHandler automatically. It can be left null in `getEvent`.
    val emittingService: ServiceName?
}
