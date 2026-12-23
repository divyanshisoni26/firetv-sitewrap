#!/bin/bash
# Installs the Android build tools on an Ubuntu CI runner, as quickly as possible.
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
# man-db rebuilds its manual index after every install, which takes minutes on CI runners.
echo 'man-db man-db/auto-update boolean false' | sudo debconf-set-selections
sudo rm -f /var/lib/man-db/auto-update
sudo apt-get update -qq
sudo apt-get install -y -qq --no-install-recommends \
    aapt apksigner zipalign dalvik-exchange libandroid-23-java python3-pil fonts-dejavu-core >/dev/null
echo "tools installed"
