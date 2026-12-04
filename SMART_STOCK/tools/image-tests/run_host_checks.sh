#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
python tools/image-tests/fixtures.py
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
java com.sun.tools.javac.Main -source 17 -target 17 -d "$classes" \
  app/src/main/java/com/smartstock/images/WorkbookImages.java \
  app/src/main/java/com/smartstock/core/XmlTokens.java \
  app/src/main/java/com/smartstock/core/WorksheetDrawing.java \
  app/src/main/java/com/smartstock/core/ProductRowMapping.java \
  tools/image-tests/ImageRoundTrip.java tools/image-tests/RowMappingTest.java
java -cp "$classes" ImageRoundTrip tools/image-tests/generated
java -cp "$classes" RowMappingTest
# Performance is deliberately separate: it generates larger fixtures and is not an Android test.
python tools/image-tests/verify_artifacts.py
