#!/bin/sh
# Packages that still import @old/ui.
rg -l "@old/ui" packages | cut -d/ -f2 | sort -u
