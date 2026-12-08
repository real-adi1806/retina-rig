#!/bin/sh
# Serves the live view on http://localhost:8765 (a secure context, so camera access works) and opens it.
cd "$(dirname "$0")" || exit 1
( sleep 1; open "http://localhost:8765/" 2>/dev/null ) &
exec python3 -m http.server 8765 --bind 127.0.0.1
