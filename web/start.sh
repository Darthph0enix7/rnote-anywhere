#!/usr/bin/env bash
set -e

# Add Node.js from nvm to PATH
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

echo "Starting Rnote Web Viewer..."
echo "Local:   http://localhost:5173"
echo "Network: http://$(hostname -I | awk '{print $1}'):5173"
echo ""

exec npx vite dev --host 0.0.0.0
