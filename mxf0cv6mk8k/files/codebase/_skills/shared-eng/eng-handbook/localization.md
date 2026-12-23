# Localizing Content

> **Status:** This document is a work-in-progress checklist. Topics marked with ☐ need documentation.

## Checklist

### Strings and Translations

- ☐ When to localize (user-facing) vs not (error messages, logs)
- ☐ StringTranslator basics (reference existing styleguide/localization.md)
- ☐ Translation pipeline: how strings_en.properties changes flow to other locales
- ☐ Testing localized strings

### Database Considerations

- ☐ Collation for storing localized strings
  - `utf8mb4_general_ci` - accent-insensitive ("rouge" = "rougé")
  - `utf8mb4_0900_as_ci` - accent-sensitive ("rouge" ≠ "rougé")
  - When to use each and implications for unique constraints
  - Reference: [PR #230567](https://github.com/Faire/backend/pull/230567)

### Formatting

- ☐ Dates and times (DateFormatter)
- ☐ Currency amounts (FaireMoney.formatWithCurrencySymbol)
- ☐ Number formatting

### Frontend

- ☐ Frontend localization patterns (if applicable)

## Further Reading

- [Localization Guidelines](https://github.com/Faire/backend/blob/main/styleguide/localization.md) - Detailed StringTranslator usage and IntelliJ tips
