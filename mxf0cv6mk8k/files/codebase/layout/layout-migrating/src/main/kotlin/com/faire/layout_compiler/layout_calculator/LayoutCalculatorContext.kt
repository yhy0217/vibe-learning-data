package com.faire.layout_compiler.layout_calculator

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.LayoutElement
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity

/**
 * Context class for calculating a layout.
 */
abstract class LayoutCalculatorContext {
    var isRunningCalculator: Boolean = false

    fun runCalculator(block: () -> Unit) {
        this.isRunningCalculator = true
        block()
        this.isRunningCalculator = false
    }

    var retailerToken: Token<RETAILER>? = null
    var isAsyncGeneration: Boolean = true
    var displayPage: LayoutElement.DisplayPage = LayoutElement.DisplayPage.DISPLAY_PAGE_UNKNOWN

    abstract val retailer: LayoutRetailer
    abstract val isApparelRetailer: Boolean
    abstract val daysFromRetailerSignUp: Int
    abstract val retailerPreSignUpActivity: RetailerPreSignUpActivity?

    fun setRetailerToken(retailerToken: Token<RETAILER>?): LayoutCalculatorContext {
        this.retailerToken = retailerToken
        return this
    }

    fun setAsyncGeneration(isAsyncGeneration: Boolean): LayoutCalculatorContext {
        this.isAsyncGeneration = isAsyncGeneration
        return this
    }

    fun setDisplayPage(displayPage: LayoutElement.DisplayPage): LayoutCalculatorContext {
        this.displayPage = displayPage
        return this
    }

    fun setIsRunningCalculator(isRunningCalculator: Boolean): LayoutCalculatorContext {
        this.isRunningCalculator = isRunningCalculator
        return this
    }

    companion object {
        @JvmStatic
        protected val MAX_DAYS_INCLUDE_PRE_SIGNUP_ACTIVITY = 90
    }
}
