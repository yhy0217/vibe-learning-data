package com.faire.core.event

/**
 * Lightweight entry point to the publish-filtering type hierarchy.
 *
 * The entity-change listener runs a heterogeneous set of [PrePublishEventFilter] instances before
 * emitting an event. Each filter only cares about one entity family, but all filters receive every changed entity.
 * This marker lets filters accept the entity without depending on the heavier [PublishableEntity] contract and its
 * transitive [com.faire.core.cache.WireAdapter] / cache / settings graph.
 *
 * **Type hierarchy.** [PublishableEntity] extends this interface, so every publishable entity is already a valid
 * filter subject. Implement this interface directly (without [PublishableEntity]) when an entity needs to participate
 * in publish filtering but does not produce events itself — for example, a lightweight "source entity" shape used
 * only for ownership checks.
 *
 * **Why memberless.** The filter set is heterogeneous: filters for bulk-products entities coexist with filters for
 * CRM entities. A shared member contract would force a lowest-common-denominator API that helps nobody. Instead,
 * each filter narrows the subject to its own family with a type check and returns `true` for everything else.
 *
 * @see PublishableEntity the full contract that extends this marker
 * @see PrePublishEventFilter the filter interface that receives this type
 */
interface PrePublishEventFilterSubject
