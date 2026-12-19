#!/bin/sh
set -eu

mkdir -p /app/uploads
for file in /app/default-uploads/*; do
    [ -f "$file" ] || continue
    cp -n "$file" /app/uploads/
done

exec java -jar /app/app.jar
