#!/bin/sh
set -eu

# CdpBackend sets up file descriptors 3 and 4 before invoking this launcher.
# Replace Chromium's arguments with Moli's CDP server and enable real click geometry.
exec "${SKRAPE_MOLI:?Set SKRAPE_MOLI to the Moli executable}" serve --remote-debugging-pipe --lazy
