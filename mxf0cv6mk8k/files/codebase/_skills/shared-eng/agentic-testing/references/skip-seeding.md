# Skip seeding

## Logged-out reach

What a tester reaches with no account. Everything else needs a signed-in account.

| Platform     | Reachable with no account                                                                                                                                                                                                                                               |
| ------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Android, iOS | The landing, welcome, login, and signup screens                                                                                                                                                                                                                         |
| Web          | The `visitor` app (the marketplace home, search, category, brand, product, and collection pages, and landing pages), sign up and log in, the brand application, and public Help Center articles. The retailer app, the brand portal, and admin need a signed-in account |

## Scenarios that skip Seed

These need no seeded data, so Plan leaves `data` as `[]`:

- The logged-out landing and welcome screens.
- Signup, which creates its own account.
- Login's own screen. Logging in, logging out, or resetting a password still needs an
  account, so those are `true`.
- Public or static pages that read no particular entity, such as a help article.

Use judgement; these are examples, not a closed list. List `data` when the scenario
depends on specific existing data, such as a search for one particular product or brand,
a page about a named entity, or a state only an account can have. When unsure, list it:
Seed's data-requester can still answer `no_data_needed`.
