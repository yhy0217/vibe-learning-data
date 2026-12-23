#!/bin/bash
# Setup script for skill verification framework

set -e
set -o pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

echo "🔧 Setting up skill verification framework..."

# Check for uv
if ! command -v uv &>/dev/null; then
	echo "📦 Installing uv..."
	uv_installer="$(mktemp)"
	curl -LsSf https://astral.sh/uv/install.sh -o "${uv_installer}"
	sh "${uv_installer}"
	rm -f "${uv_installer}"
	export PATH="${HOME}/.local/bin:${PATH}"
fi

uv_version="$(uv --version)"
echo "✓ Found uv ${uv_version}"

# Install dependencies and create virtual environment
echo "📥 Installing dependencies..."
uv sync -q --directory "${SCRIPT_DIR}"

# Activate virtual environment
echo "🔄 Activating virtual environment..."
VENV_DIR="${SCRIPT_DIR}/.venv"
# shellcheck disable=SC1091
source "${VENV_DIR}/bin/activate"

# Check for API key
if [[ -f "${HOME}/.faire-bot-executor/.env" ]]; then
	if grep -q "ANTHROPIC_API_KEY" "${HOME}/.faire-bot-executor/.env"; then
		echo "✓ Found Anthropic API key in ~/.faire-bot-executor/.env"
		echo "  To use Judge verifier, run:"
		printf '%s\n' '  export $'"(grep ANTHROPIC_API_KEY ~/.faire-bot-executor/.env)"
	fi
else
	echo "⚠️  No API key found. Judge verifier will be skipped."
	echo "   Set ANTHROPIC_API_KEY environment variable to enable."
fi

echo ""
echo "✅ Setup complete!"
echo ""
echo "Usage:"
echo "  source ${VENV_DIR}/bin/activate"
echo "  python skill-testing/verify.py skills/my-skill/"
echo ""
echo "Quick test:"
echo "  python skill-testing/verify.py skills/write-skill/ --verifiers schema,lint"
