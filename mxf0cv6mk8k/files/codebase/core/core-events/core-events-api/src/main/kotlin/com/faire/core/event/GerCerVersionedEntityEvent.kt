package com.faire.core.event

/**
 * An event type to be used during data extraction phase.
 * This is used to coordinate Generic Event Replication and Custom Event Replication.
 * We want exactly one of these mechanisms to handle a given update.
 *
 * When performCerReplication is false, it means that MySql row is being handled by Generic Event Replication.
 * In that case, the exporting service will ensure that Generic Event Replication update has happened before
 * the event is emitted.
 * In this case, the event consumer needs to only perform side effects.
 *
 * When performCerReplication is true, it means that Generic Event Replication is not handling this update,
 * and Custom Event Replication should handle data replication as well as side effects.
 */
interface GerCerVersionedEntityEvent : VersionedEntityEvent {
    /**
     * When false, skip custom event replication for this event but still run consumer side effects.
     *
     * A GerCer consumer that receives an event with no performCerReplication field (such as the one by the Cer
     *    framework) reads it as null and falls back to its migration configuration's cerGerFallsbackToReplicate.
     */
    var performCerReplication: Boolean?
}
