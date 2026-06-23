#!/usr/bin/env bash
#
# tools/px4/run_sitl.sh — launch PX4 SITL with the new-Gazebo x500 quadcopter.
#
# Target verification note (P00):
#   PX4's simulator targets have changed across versions. As of PX4 v1.14+/main the
#   *new* Gazebo (gz-sim, formerly Ignition) target for the standard quad is:
#       make px4_sitl gz_x500
#   Older PX4 used Gazebo *Classic* (gazebo-classic_iris) or jMAVSim (jmavsim_iris).
#   Confirm the target list for your checkout with:  make px4_sitl list_config_targets
#   Docs: https://docs.px4.io/main/en/sim_gazebo_gz/
#
set -euo pipefail

PX4_DIR="${PX4_DIR:-$HOME/PX4-Autopilot}"
PX4_TARGET="${PX4_TARGET:-gz_x500}"

if [[ ! -d "${PX4_DIR}" ]]; then
  echo "!! PX4 checkout not found at ${PX4_DIR}. Run ./setup.sh first (or set PX4_DIR)."
  exit 1
fi

# Simulated home position. PX4 reads these env vars at SITL start. Defaults below are
# PX4's built-in default (Zurich). Override by exporting before calling this script.
export PX4_HOME_LAT="${PX4_HOME_LAT:-47.397742}"
export PX4_HOME_LON="${PX4_HOME_LON:-8.545594}"
export PX4_HOME_ALT="${PX4_HOME_ALT:-488.0}"

echo "==> Home position: lat=${PX4_HOME_LAT} lon=${PX4_HOME_LON} alt=${PX4_HOME_ALT}"
echo "==> Launching PX4 SITL target: ${PX4_TARGET}"
echo "    (first build is slow; subsequent launches are fast)"
echo
echo "    Once you see the 'pxh>' prompt, try:"
echo "        pxh> commander takeoff"
echo "        pxh> commander land"
echo

cd "${PX4_DIR}"
exec make px4_sitl "${PX4_TARGET}"

