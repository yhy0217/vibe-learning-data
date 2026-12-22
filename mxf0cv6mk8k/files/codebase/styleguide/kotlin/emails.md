# Emails

## Changing email data

Always create a new EMAIL_TEMPLATE enum value when changing the data that is sent to an
existing email compiler. Note that this isn't referring to the email data that the
email compiler generates so feel free to enhance that as needed for an existing email
template.

For example, if we need to send additional information to the email compiler or even when
the data structure remains the same but the data value has a different meaning (eg.
token string now refers to a different type of entity).

Changing the email data that's sent to an existing email compiler is not safe because:

- It's not rollback-proof. We might send a new email with an additional field but prod
  might be rolled back when we run the email compiler and the old code won't be aware
  of the new type of data or the meaning of it potentially resulting in incorrect
  behaviour.
- Existing product-management or data-science reports might silently become incorrect and
  produce misleading results. If we use a new EMAIL_TEMPLATE enum value then it will
  be more obvious when reports are missing data versus reports with misleading data.
- This results in extra complexity and tech debt in the email compilers as the data
  changes over time. This makes email compilers more prone to errors as it won't be
  obvious how to handle various combinations of fields from the data as the data
  changes over time (eg. token -> token & date -> token & state -> token & date &
  state etc.). If you want to use the same email compiler, you can map both the old
  and new EMAIL_TEMPLATE enum values to the same compiler and explicitly check which
  template you're dealing with as this makes it very clear what type of data you
  should expect rather than implicitly inferring it from the data.
