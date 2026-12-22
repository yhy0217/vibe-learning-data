package com.faire.layout_compiler

import com.faire.common.notImplemented
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity

/**
 * This context can be used as a base with all properties throwing [NotImplementedError] when
 * accessed. You can extend this to override certain properties if needed.
 */
open class UnimplementedLayoutCalculatorContext : LayoutCalculatorContext() {
    override val retailer: LayoutRetailer by notImplemented()
    override val isApparelRetailer: Boolean by notImplemented()
    override val daysFromRetailerSignUp: Int by notImplemented()
    override val retailerPreSignUpActivity: RetailerPreSignUpActivity? by notImplemented()
}
