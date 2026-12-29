#!/usr/bin/env bash
# Compatibility of lethenon 0.10.0 with the published 0.9.0. The two directions are not alike this
# time: 0.10.0 gives the chain database version 2 of its tables (ADR 0006), reads version 1, and lifts
# it at its first write; 0.9.0 refuses version 2. Measured, on chains carrying real transfers -
# Ed25519, a payment to a published address and its sweep, ML-DSA-65: what each version does with the
# other's chain, the way back to 0.9.0 through `lethenon export`, wallets and addresses across the
# versions, and the network between them. The network part runs inside a network namespace of its own
# (unshare -rn), so nothing reaches a real node.
# Every row says what was expected and whether it came; the script fails when one did not.
# Run build.sh first. Writes results.tsv and measure.log into the data directory (see D below).
#   bash docs/launch/compatibility-0.10.0/measure.sh
set -uo pipefail
C=$(cd "$(dirname "$0")" && pwd)
REPO=$(dirname "$(git -C "$C" rev-parse --path-format=absolute --git-common-dir)")
D=${COMPATIBILITY_DIR:-$(dirname "$REPO")/$(basename "$REPO")-worktrees/_work/compatibility-0.10.0}
WT=${UNDER_TEST_DIR:-$(dirname "$REPO")/$(basename "$REPO")-worktrees/compatibility-0.10.0}
OLD=0.9.0; NEW=0.10.0
declare -A CLI=( [$OLD]=$D/old/lethenon-$OLD/bin/lethenon [$NEW]=$WT/build/install/lethenon/bin/lethenon )
for v in $OLD $NEW; do [ -x "${CLI[$v]}" ] || { echo "no command line of $v at ${CLI[$v]}, run build.sh first"; exit 1; }; done
W=$D/run; rm -rf "$W"; mkdir -p "$W"
PW=correct-horse-battery-staple
OUT=$D/results.tsv; : > "$OUT"
LOG=$D/measure.log; : > "$LOG"

lc() { local v=$1; shift; printf '%s\n' "$PW" | "${CLI[$v]}" "$@" 2> "$W/err.txt" > "$W/out.txt"; local rc=$?
  { echo "### $v $*  -> exit $rc"; cat "$W/out.txt" "$W/err.txt"; } >> "$LOG"; return $rc; }
# a row: verdict, version, what was done, on what, what came
row() { printf '%s\t%s\t%s\t%s\t%s\n' "$@" >> "$OUT"; }
# step <version> <what> <chain> <expected exit code> <arguments...>: the command and its first telling line
step() { local v=$1 action=$2 chain=$3 expected=$4; shift 4; lc "$v" "$@"; local rc=$? msg
  msg=$(grep -m1 -vE '^Picked up ' "$W/err.txt"); [ -z "$msg" ] && msg=$(grep -m1 -E "holds|mined|signed|replayed|took|wrote|export" "$W/out.txt")
  row "$([ $rc -eq "$expected" ] && echo ok || echo NOT-OK)" "$v" "$action" "$chain" "exit $rc: ${msg:0:200}"; return $rc; }
# check <version> <what> <chain> <expected> <came>
check() { row "$([ "$4" = "$5" ] && echo ok || echo NOT-OK)" "$1" "$2" "$3" "$5$([ "$4" = "$5" ] || echo " (expected: $4)")"; }

acct() { grep -m1 -oE "account \(ed25519\): \S+" "$W/out.txt" | awk '{print $3}'; }
pq() { grep -m1 -oE "account \(ml-dsa-65\): \S+" "$W/out.txt" | awk '{print $3}'; }
addr() { grep -m1 -oE "address \(publish this\): \S+" "$W/out.txt" | awk '{print $4}'; }
holds() { grep -m1 -oE "holds [0-9.]+ LETH" "$W/out.txt"; }
onetime() { grep -m1 -oE "holding [0-9.]+ LETH" "$W/out.txt"; }
replayed() { grep -m1 -oE "replayed [0-9]+ blocks, applied [0-9]+ transfers" "$W/out.txt"; }
sha() { sha256sum "$1" | cut -c1-16; }
# the version of the tables, read without the sqlite3 command: bytes 60 to 63 of an SQLite header
tables() { head -c 15 "$1" | grep -q "SQLite format 3" && echo "database, tables of version $(od -An -tu1 -j63 -N1 "$1" | tr -d ' ')" || echo "chain file of 0.5.0"; }

for v in $OLD $NEW; do for w in H A P; do step $v "wallet create" "$v-$w.wallet" 0 wallet create --wallet "$W/$v-$w.wallet"; done; done

write_chain() { # version chainfile
  local v=$1 f=$2 n a p hpq; n=$(basename "$f")
  step $v "mine (genesis)" "$n" 0 mine --testnet --chain "$f" --wallet "$W/$v-H.wallet"
  step $v "mine" "$n" 0 mine --chain "$f" --wallet "$W/$v-H.wallet"
  lc $v balance --chain "$f" --wallet "$W/$v-A.wallet"; a=$(acct)
  lc $v balance --chain "$f" --wallet "$W/$v-P.wallet"; p=$(addr)
  lc $v balance --chain "$f" --wallet "$W/$v-H.wallet"; hpq=$(pq)
  step $v "send ed25519 12.5" "$n" 0 send --chain "$f" --wallet "$W/$v-H.wallet" --to "$a" --amount 12.5 --memo "no permanent record"
  step $v "send to address 20" "$n" 0 send --chain "$f" --wallet "$W/$v-H.wallet" --to-address "$p" --amount 20
  step $v "send to own ml-dsa-65 100" "$n" 0 send --chain "$f" --wallet "$W/$v-H.wallet" --to "$hpq" --amount 100
  step $v "mine" "$n" 0 mine --chain "$f" --wallet "$W/$v-H.wallet"
  step $v "sweep" "$n" 0 sweep --chain "$f" --wallet "$W/$v-P.wallet"
  step $v "send ml-dsa-65 5" "$n" 0 send --chain "$f" --wallet "$W/$v-H.wallet" --suite ml-dsa-65 --to "$a" --amount 5
  step $v "mine" "$n" 0 mine --chain "$f" --wallet "$W/$v-H.wallet"
}
# balances <reader> <chainfile> <wallets of> <what A holds>: A's transfers and P's swept payment
balances() {
  local v=$1 f=$2 n; n=$(basename "$f")
  step $v "balance of $3's A" "$n" 0 balance --chain "$f" --wallet "$W/$3-A.wallet"; check $v "A" "$n" "holds $4 LETH" "$(holds)"
  step $v "balance of $3's P" "$n" 0 balance --chain "$f" --wallet "$W/$3-P.wallet"; check $v "P" "$n" "holds 20.00000000 LETH" "$(holds)"
}


echo "## each version writes its own test chain" >> "$OUT"
write_chain $OLD "$W/t-$OLD.lethenon"; write_chain $NEW "$W/t-$NEW.lethenon"
balances $OLD "$W/t-$OLD.lethenon" $OLD 17.50000000
balances $NEW "$W/t-$NEW.lethenon" $NEW 17.50000000
check $OLD "tables" "t-$OLD.lethenon" "database, tables of version 1" "$(tables "$W/t-$OLD.lethenon")"
check $NEW "tables" "t-$NEW.lethenon" "database, tables of version 2" "$(tables "$W/t-$NEW.lethenon")"

echo "## $NEW on a chain $OLD wrote: reading leaves it as it is, the first write lifts it" >> "$OUT"
x=$W/x-lifted.lethenon; cp "$W/t-$OLD.lethenon" "$x"; before=$(sha "$x")
balances $NEW "$x" $OLD 17.50000000
check $NEW "file unchanged by reading" x-lifted.lethenon "$before" "$(sha "$x")"
lc $OLD balance --chain "$x" --wallet "$W/$OLD-A.wallet"; r=$(acct)
step $OLD "send 7, left waiting" x-lifted.lethenon 0 send --chain "$x" --wallet "$W/$OLD-H.wallet" --to "$r" --amount 7
check $OLD "tables before $NEW writes" x-lifted.lethenon "database, tables of version 1" "$(tables "$x")"
step $NEW "mine, takes the waiting transfer" x-lifted.lethenon 0 mine --chain "$x" --wallet "$W/$NEW-H.wallet"
check $NEW "says that it lifted the tables" x-lifted.lethenon 1 "$(grep -c 'from version 1 to version 2' "$W/out.txt")"
check $NEW "tables after $NEW wrote" x-lifted.lethenon "database, tables of version 2" "$(tables "$x")"
balances $NEW "$x" $OLD 24.50000000

echo "## $OLD on tables of version 2: refused, nothing written" >> "$OUT"
for f in "$x" "$W/t-$NEW.lethenon"; do
  before=$(sha "$f")
  step $OLD "balance" "$(basename "$f")" 1 balance --chain "$f" --wallet "$W/$OLD-A.wallet"
  check $OLD "names the version" "$(basename "$f")" 1 "$(grep -c 'has tables of version 2 and this build reads version 1' "$W/err.txt")"
  step $OLD "mine" "$(basename "$f")" 1 mine --chain "$f" --wallet "$W/$OLD-H.wallet"
  check $OLD "file unchanged" "$(basename "$f")" "$before" "$(sha "$f")"
done

echo "## the way back: export writes a chain file of 0.5.0, which $OLD migrates and goes on with" >> "$OUT"
b=$W/back.lethenon
step $NEW "send 1, left waiting" x-lifted.lethenon 0 send --chain "$x" --wallet "$W/$OLD-H.wallet" --to "$r" --amount 1
before=$(sha "$x")
step $NEW "export" x-lifted.lethenon 0 export --chain "$x" --to "$b"
check $NEW "file unchanged by the export" x-lifted.lethenon "$before" "$(sha "$x")"
check $NEW "kind of the export" back.lethenon "chain file of 0.5.0" "$(tables "$b")"
balances $OLD "$b" $OLD 24.50000000
step $OLD "mine, takes the waiting transfer" back.lethenon 0 mine --chain "$b" --wallet "$W/$OLD-H.wallet"
balances $OLD "$b" $OLD 25.50000000
check $OLD "tables" back.lethenon "database, tables of version 1" "$(tables "$b")"

echo "## wallets and addresses across the versions" >> "$OUT"
step $NEW "balance with $OLD's wallet A" "t-$OLD.lethenon" 0 balance --chain "$W/t-$OLD.lethenon" --wallet "$W/$OLD-A.wallet"; a=$(holds)
step $OLD "balance with $OLD's wallet A" "t-$OLD.lethenon" 0 balance --chain "$W/t-$OLD.lethenon" --wallet "$W/$OLD-A.wallet"; oldform=$(acct); oldaddr=$(addr)
check $NEW "the same balance" "t-$OLD.lethenon" "$(holds)" "$a"
y=$W/y.lethenon; cp "$W/t-$OLD.lethenon" "$y"
step $OLD "balance with $NEW's wallet A" y.lethenon 0 balance --chain "$y" --wallet "$W/$NEW-A.wallet"; na=$(acct)
step $NEW "balance with $NEW's wallet A" y.lethenon 0 balance --chain "$y" --wallet "$W/$NEW-A.wallet"; newform=$(acct); newaddr=$(addr)
check $NEW "the same account in the new form" y.lethenon "$na" "$(echo "$newform" | cut -d: -f2)"
step $OLD "send to an account in the new form, refused" y.lethenon 1 send --chain "$y" --wallet "$W/$OLD-H.wallet" --to "$newform" --amount 1
step $OLD "send to an address in the new form, refused" y.lethenon 1 send --chain "$y" --wallet "$W/$OLD-H.wallet" --to-address "$newaddr" --amount 1
step $NEW "send to an account in the old form" y.lethenon 0 send --chain "$y" --wallet "$W/$OLD-H.wallet" --to "$oldform" --amount 1
step $NEW "send to an address in the old form" y.lethenon 0 send --chain "$y" --wallet "$W/$OLD-H.wallet" --to-address "$oldaddr" --amount 1

echo "## the network, inside unshare -rn" >> "$OUT"
cp "$W/t-$OLD.lethenon" "$W/n-old.lethenon"; cp "$W/t-$NEW.lethenon" "$W/n-new.lethenon"
# a part that cannot run is a failure, not an empty section: in a systemd service unshare may not
# write /proc/self/uid_map
if ! unshare -rn bash "$C/net.sh" "$W" "${CLI[$OLD]}" "${CLI[$NEW]}" "$PW" >> "$OUT" 2>> "$LOG"; then
  row NOT-OK - "the network" - "NOT MEASURED: unshare -rn or net.sh failed, see measure.log"
fi
wrong=$(grep -c '^NOT-OK' "$OUT")
echo "$(grep -vc '^##' "$OUT") rows in $OUT, $wrong not as expected"
[ "$wrong" -eq 0 ]
