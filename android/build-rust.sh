#!/bin/sh
set -e
cd "$(dirname "$0")/rust"
# Start from the TUI's lockfile so both use the same rodio commit.
[ -f Cargo.lock ] || cp ../../Cargo.lock .
cargo ndk -t arm64-v8a -P 26 -o ../app/src/main/jniLibs build --release
cargo run --bin uniffi-bindgen -- generate --library target/aarch64-linux-android/release/libtidal_android.so --language kotlin --no-format --out-dir ../app/src/main/java
