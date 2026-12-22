package com.faire.pdp.producers.suggested_orders

/**
 * A way a previous order can diverge from what the catalog offers today.
 *
 * Every case is counted, including the ones nothing is done about, because the counts are how the
 * long tail gets sized before deciding how much of it is worth handling, and whether the section
 * is worth suppressing outright.
 *
 * The first three are found while resolving order lines into rows and leave no row behind; the
 * rest are found while reconciling a row that does exist.
 */
internal enum class SuggestedOrderDrift {
    /** The option is no longer on the product, so there is nothing to point a row at. */
    OPTION_NOT_FOUND,

    /** The prepack is no longer published, so its own token can no longer be added. */
    PREPACK_NOT_PUBLISHED,

    /**
     * The prepack still exists but no longer holds what it did: the ordered units are not a whole
     * number of packs of today's composition, so no pack count describes what was bought.
     */
    PREPACK_COMPOSITION_CHANGED,

    /** The option is still on the product but cannot be bought right now. */
    OPTION_NOT_PURCHASABLE,

    /**
     * The option's style has since moved to prepacks, which locks every size of that style out of
     * individual sale even though the option is still published and in stock.
     */
    OPTION_NOT_INDIVIDUALLY_ORDERABLE,

    /**
     * Too little stock left to meet the option's minimum, so no quantity we could suggest is
     * orderable and the ordered one is left for the client to mark unavailable.
     */
    BELOW_MINIMUM_ORDER_QUANTITY,

    /**
     * The brand has raised the minimum past what was ordered, so the suggestion goes up to meet it
     * rather than being rejected as short. Open sizing is exempt: its minimum is met across the
     * sizes of a style, so no single row is ever short of it.
     */
    RAISED_TO_MINIMUM_ORDER_QUANTITY,

    /**
     * The brand has changed the case size, so what was ordered is no longer a whole number of
     * cases. The suggestion goes up to the next whole one rather than being rejected as a part
     * case. A pack ships one at a time, so no pack row is ever short of a case.
     */
    RAISED_TO_WHOLE_CASE,

    /**
     * Enough stock to meet the minimum but less than was ordered, so the suggestion comes down to
     * what is left rather than failing at add-to-cart. On a prepack row this counts whole packs,
     * so the ratio the retailer ordered is kept.
     */
    COERCED_TO_AVAILABLE_UNITS,

    /**
     * Coming down to stock would take an open-sizing style under the minimum its sizes meet
     * together, which the cart rejects the whole style for. The group is left as the retailer
     * ordered it, since no smaller version of it is addable either.
     */
    STYLE_BELOW_MINIMUM_ORDER_QUANTITY,
}
