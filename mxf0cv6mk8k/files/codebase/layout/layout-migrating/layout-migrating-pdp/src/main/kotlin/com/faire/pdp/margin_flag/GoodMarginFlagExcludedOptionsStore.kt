package com.faire.pdp.margin_flag

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * Reads the options the good margin flag batch excludes from every market's median and flag. [isExcluded] returns
 * null when loading the store threw.
 */
internal interface GoodMarginFlagExcludedOptionsStore {
    fun isExcluded(optionToken: Token<PRODUCT_OPTION>): Boolean?
}
