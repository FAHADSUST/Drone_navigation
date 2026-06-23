#!/usr/bin/env bash
#
# tools/px4/setup.sh — one-time PX4-Autopilot checkout + toolchain install.
#
# PX4 SITL builds on Linux or macOS only. On Windows run this inside WSL2 (Ubuntu).
# This is a convenience wrapper around the *official* PX4 setup steps; if anything here
# drifts from upstream, the PX4 docs are the source of truth:
#   https://docs.px4.io/main/en/dev_setup/dev_env.html
#   https://docs.px4.io/main/en/sim_gazebo_gz/          (new Gazebo)
#
set -euo pipefail

# Where to put the PX4-Autopilot checkout. Override with: PX4_DIR=/some/path ./setup.sh
PX4_DIR="${PX4_DIR:-$HOME/PX4-Autopilot}"
PX4_REPO="https://github.com/PX4/PX4-Autopilot.git"

echo "==> PX4 checkout target: ${PX4_DIR}"

if [[ -d "${PX4_DIR}/.git" ]]; then
  echo "==> Existing checkout found; fetching + updating submodules."
  git -C "${PX4_DIR}" pull --ff-only
  git -C "${PX4_DIR}" submodule update --init --recursive
else
  echo "==> Cloning PX4-Autopilot (recursive; this pulls several GB of submodules)."
  git clone "${PX4_REPO}" "${PX4_DIR}" --recursive
fi

# The upstream setup script detects the OS and installs the correct toolchain +
# simulator dependencies. On Ubuntu/WSL2 it is Tools/setup/ubuntu.sh; on macOS macos.sh.
UNAME="$(uname -s)"
case "${UNAME}" in
  Linux)
    echo "==> Running Ubuntu/Linux setup script (installs toolchain + sim deps)."
    bash "${PX4_DIR}/Tools/setup/ubuntu.sh"
    ;;
  Darwin)
    echo "==> Running macOS setup script."
    bash "${PX4_DIR}/Tools/setup/macos.sh"
    ;;
  *)
    echo "!! Unsupported OS '${UNAME}'. PX4 SITL needs Linux or macOS."
    echo "   On Windows, run this script from inside WSL2 (Ubuntu)."
    exit 1
    ;;
esac

cat <<EOF

==> Done.
    PX4 checked out at: ${PX4_DIR}

    Next:
      export PX4_HOME_LAT=47.397742    # optional custom home position
      export PX4_HOME_LON=8.545594
      export PX4_HOME_ALT=488.0
      ./run_sitl.sh                    # launches 'make px4_sitl gz_x500'

    You may need to log out / restart the shell so newly-installed groups
    (e.g. dialout) and PATH changes take effect.
EOF

