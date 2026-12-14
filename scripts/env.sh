# Source this (don't run it) to put the toolchain from setup-toolchain.sh on PATH:
#   source scripts/env.sh
export JAVA_HOME="${KAROO_TOOLCHAIN_DIR:-$HOME/.local/share/karoo-toolchain}/jdk-17"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

