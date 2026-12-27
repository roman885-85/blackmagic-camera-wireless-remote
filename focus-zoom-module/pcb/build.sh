#!/bin/sh
# Заводська плата FZ-1: зібрати все однією командою / FZ-1 factory board: build everything with one command
#   ./build.sh          усе / everything
#   ./build.sh doc      лише документ № 8, після заміни знімків у docs/img / document no. 8 only, after changing the pictures in docs/img
cd "$(dirname "$0")/tools" && exec python3 -B make.py "$@"
