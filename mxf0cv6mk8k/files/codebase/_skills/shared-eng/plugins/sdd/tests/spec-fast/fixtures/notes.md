# Context notes

Remove the `FE_FOO` feature flag from banner rendering while keeping the
supported banner behavior unchanged. Update tests first, then remove dead flag
branches and any banner-path-only cleanup that remains.
