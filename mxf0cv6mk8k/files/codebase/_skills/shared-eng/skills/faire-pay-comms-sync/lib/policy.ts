/**
 * The write boundary, in one place. references/field-policy.md explains why
 * each field sits where it does; this file is what the code enforces.
 */

/** Fields whose value comes from code or Braze and can be proposed with a citation. */
const DERIVABLE_FIELDS = [
  "Subject",
  "Message",
  "From",
  "Template / compiler",
  "Type",
  "Handler / fetcher",
  /**
   * Emails only, and unambiguous: a record either came from an `EmailTemplate`
   * binding or from a Braze asset. It doubles as the only cross-check on the
   * key, so a disagreement is reported instead of proposed.
   */
  "Source",
] as const;

/** Human-owned. Never given a machine-generated replacement value. */
export const EDITORIAL_FIELDS = ["Cadence", "Active", "Screenshots"] as const;

export const isDerivable = (field: string): boolean =>
  (DERIVABLE_FIELDS as readonly string[]).includes(field);
