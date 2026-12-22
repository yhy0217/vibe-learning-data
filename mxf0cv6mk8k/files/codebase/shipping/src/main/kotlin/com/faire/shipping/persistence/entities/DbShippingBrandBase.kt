package com.faire.shipping.persistence.entities

import com.faire.brands.BrandEvent
import com.faire.core.email.EmailAddress
import com.faire.persistence.DbEntity
import com.faire.phone.PhoneNumber
import com.faire.privacy.redaction.RedactionPolicy
import javax.persistence.Column
import javax.persistence.MappedSuperclass

/**
 * Column layout shared by the shipping service's view of the monolith MySQL database that is also being added to the
 * shipping CRDB version of this table. To be used in shipping service application logic while we transition the
 * service from MySQL to CRDB.
 */
@MappedSuperclass
abstract class DbShippingBrandBase : DbEntity {
    @Column(nullable = false)
    lateinit var name: String
        protected set

    @Column(nullable = false)
    var active: Boolean = false
        protected set

    @Column
    @RedactionPolicy(
        policy = RedactionPolicy.Policy.REPLACE_EMAIL,
        redactionValue = "<id>@deleted.faire.com",
    )
    var emailAddress: EmailAddress? = null
        protected set

    @Column
    @RedactionPolicy(policy = RedactionPolicy.Policy.NULLIFY)
    var phoneNumber: PhoneNumber? = null
        protected set

    internal fun applyBrandFields(
        name: String,
        active: Boolean,
        emailAddress: EmailAddress? = null,
        phoneNumber: PhoneNumber? = null,
    ) {
        this.name = name
        this.active = active
        this.emailAddress = emailAddress
        this.phoneNumber = phoneNumber
    }

    internal fun applyBrandFields(event: BrandEvent) {
        applyBrandFields(
            name = event.name,
            active = event.active,
            emailAddress = event.emailAddress,
            phoneNumber = event.phoneNumber,
        )
    }
}
