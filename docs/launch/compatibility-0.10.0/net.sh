#!/usr/bin/env bash
# The network part of measure.sh, run by it inside unshare -rn: loopback only, nothing else reachable.
#   net.sh <run directory> <0.9.0 command line> <0.10.0 command line> <password>
set -uo pipefail
W=$1; OLD=$2; NEW=$3; PW=$4
ip link set lo up || exit 1
row() { printf '%s\t%s\t%s\t%s\t%s\n' "$@"; }
# what a version replays from a chain file: the same line for the same blocks, transfers and supply
replays() { printf '%s\n' "$PW" | "$1" balance --chain "$2" --wallet "$3" 2>/dev/null | grep -m1 "^replayed"; }
blocks() { replays "$@" | grep -oE "replayed [0-9]+ blocks" | grep -oE "[0-9]+"; }
listening() { for i in $(seq 1 120); do ss -tln | grep -q ":$1 " && return 0; sleep 0.25; done; return 1; }

# a node of one version serves, a sync of the other takes the whole chain; each version replays the
# file it wrote itself, since 0.9.0 cannot read one of 0.10.0
serve_and_sync() { # server-cli server-version chain port syncer-cli syncer-version
  "$1" node --chain "$3" --listen "$4" --no-discovery --no-default-peers --for 15 > "$W/node-$2.out" 2>&1 &
  local pid=$! target="$W/synced-by-$6.lethenon" rc served synced
  listening "$4" || row NOT-OK "$2" "node listens" "$(basename "$3")" "no listener on $4"
  "$5" sync --chain "$target" --peer "127.0.0.1:$4" --within 10 > "$W/sync-$6.out" 2>&1; rc=$?
  row "$([ $rc -eq 0 ] && echo ok || echo NOT-OK)" "$6" "sync from a node of $2" "$(basename "$3")" "exit $rc: $(tail -1 "$W/sync-$6.out")"
  wait $pid
  served=$(replays "$1" "$3" "$W/$2-A.wallet"); synced=$(replays "$5" "$target" "$W/$6-A.wallet")
  row "$([ -n "$served" ] && [ "$served" = "$synced" ] && echo ok || echo NOT-OK)" "$6" "the synced chain replays as the served one" "$(basename "$3")" "served '$served', synced '$synced'"
}
serve_and_sync "$NEW" 0.10.0 "$W/n-new.lethenon" 28101 "$OLD" 0.9.0 &
serve_and_sync "$OLD" 0.9.0 "$W/n-old.lethenon" 28091 "$NEW" 0.10.0 &
wait

# a node of one version mines, a node of the other is its peer and takes the blocks; both start from
# a copy of 0.9.0's chain, which both read
mine_into() { # miner-cli miner-version peer-cli peer-version port
  local before after mined; cp "$W/t-0.9.0.lethenon" "$W/miner-$2.lethenon"; cp "$W/t-0.9.0.lethenon" "$W/peer-$4.lethenon"
  before=$(blocks "$3" "$W/peer-$4.lethenon" "$W/0.9.0-A.wallet")
  "$3" node --chain "$W/peer-$4.lethenon" --listen "$5" --no-discovery --no-default-peers --for 24 > "$W/peer-$4.out" 2>&1 &
  local peer=$!
  listening "$5" || row NOT-OK "$4" "node listens" "peer-$4.lethenon" "no listener on $5"
  printf '%s\n' "$PW" | "$1" node --chain "$W/miner-$2.lethenon" --listen 0 --peer "127.0.0.1:$5" --no-discovery --mine --wallet "$W/$2-H.wallet" --for 12 > "$W/miner-$2.out" 2>&1
  wait $peer
  after=$(blocks "$3" "$W/peer-$4.lethenon" "$W/0.9.0-A.wallet"); mined=$(blocks "$1" "$W/miner-$2.lethenon" "$W/0.9.0-A.wallet")
  row "$([ "${after:-0}" -gt "${before:-0}" ] && [ "$after" = "$mined" ] && echo ok || echo NOT-OK)" "$4" "takes the blocks a miner of $2 mines" "t-0.9.0.lethenon" "peer before: $before blocks, after: $after; miner after: $mined"
}
mine_into "$NEW" 0.10.0 "$OLD" 0.9.0 28102
mine_into "$OLD" 0.9.0 "$NEW" 0.10.0 28092
