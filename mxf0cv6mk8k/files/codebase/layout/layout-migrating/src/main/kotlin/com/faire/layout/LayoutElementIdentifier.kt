package com.faire.layout

/**
 * This class defines some well known identifiers to drive the behavior of page layout and layout elements.
 * When we fetch a page layout (say for the homepage), we want to find a set of layout elements that apply to
 * the user in the session. To do that, we first search by retailer token if available. We also search for broader
 * identifiers that also apply to the specific retailer.
 */
object LayoutElementIdentifier {
    /** The element can be shown to everybody (with or without a retailer in the session).  */
    const val ALL = "all"

    const val LAYOUT_ELEMENTS_TABLE_NAME = "layout_elements"
    const val LAYOUT_ELEMENTS_PARTITION_KEY = "identifier"

    /** The element can be shown only to sessions with a retailer in it.  */
    const val RETAILER = "retailer"

    const val NO_RETAILER = "no_retailer"
}
