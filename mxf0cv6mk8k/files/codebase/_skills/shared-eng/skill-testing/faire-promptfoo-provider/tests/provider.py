"""
Promptfoo entry-point shim for the faire-promptfoo-provider package.

Promptfoo's ``python:`` provider prefix requires a *file* path
(e.g. ``python:./provider.py``), not a Python module path.  It imports the
file directly and looks for a ``call_api`` symbol in its global namespace.

Pointing at the package module string (``python:faire_promptfoo_provider.provider``)
does not work with Promptfoo's file-based loader, so this thin shim exists
solely to re-export ``call_api`` from the installed package into a file that
Promptfoo can resolve via a relative path.
"""

from faire_promptfoo_provider.provider import call_api  # noqa: F401
