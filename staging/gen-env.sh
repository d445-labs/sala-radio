#!/bin/bash
# Generates staging/compose.env, app.env and admin.env from the *.example files,
# replacing every placeholder with a random password. The same password is used
# wherever a role appears, so the files cannot get out of sync.
# It never overwrites existing files and never prints the passwords.
set -euo pipefail
cd "$(dirname "$0")"

for f in compose.env app.env admin.env; do
  if [ -e "$f" ]; then
    echo "$f already exists, refusing to overwrite it" >&2
    exit 1
  fi
done

# 48 hex characters = 192 bits of randomness, and no characters that need escaping
# in .env files, Docker Compose interpolation or psql.
gen() { openssl rand -hex 24; }

SUPERUSER_PW=$(gen)
ROOT_PW=$(gen)
TOOLS_PW=$(gen)
EXTERNAL_PW=$(gen)
ADMIN_PW=$(gen)

umask 077   # files readable by the current user only

sed -e "s/change-me-superuser/$SUPERUSER_PW/" \
    -e "s/change-me-root/$ROOT_PW/" \
    -e "s/change-me-tools/$TOOLS_PW/" \
    -e "s/change-me-external/$EXTERNAL_PW/" \
    -e "s/change-me-admin/$ADMIN_PW/" \
    compose.env.example > compose.env

sed -e "s/change-me-root/$ROOT_PW/" app.env.example > app.env
sed -e "s/change-me-admin/$ADMIN_PW/" admin.env.example > admin.env

echo "Created compose.env, app.env and admin.env (mode 600)."
echo "Still to fill in manually: GTFS_RT_VEHICLE_POSITION_URL and GTFS_RT_TRIP_UPDATE_URL in app.env."