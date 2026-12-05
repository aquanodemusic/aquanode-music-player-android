#!/usr/bin/env bash
# Puts JUCE 9.0.6 into third_party/JUCE (or pass -DJUCE_DIR=... to CMake to use one elsewhere).
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
if [ ! -d "$root/third_party/JUCE/modules" ]; then
    git clone --depth 1 --branch 9.0.6 https://github.com/juce-framework/JUCE "$root/third_party/JUCE"
fi
echo "JUCE is ready"
