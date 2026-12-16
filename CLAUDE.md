# Lethenon

A protest chain against the politics of surveillance: a joke currency whose point is a working
demonstration. Java 25, Gradle, JUnit 6. The library goes to Maven Central (#30), the chain does not:
no pool, no listing, nothing tradeable.

## Family rules

The rules every agent session in this family follows are public at
<https://github.com/astrapi69/astrapi69/tree/main/rules>. Read them before any work: the entry point
`rules/index.md` and the core under `rules/core/`, which `index.md` loads into every session. The
rules in this repository add only what is specific to it.

## The first rule

**Use this family's libraries - crypt-api, crypt-data, mystic-crypt, checksum-up, gen-tree - and
search them before writing anything.** The chain is their acceptance test. See
`.claude/rules/use-the-family-libraries.md`; it also says what stays this project's own, and what
to do when a library does not fit.

## What is decided

Issues [#1](https://github.com/astrapi69/lethenon/issues/1) (the reasoning) and
[#2](https://github.com/astrapi69/lethenon/issues/2) (the cut, the numbers, the milestones) carry
every decision. In short: account model, proof of pun, Ed25519 by default with ML-DSA-65 selectable
per transaction and the suite named inside the signed bytes, one canonical encoder, one-time
addresses in the format from the start, 1,984,000,000 LETH at genesis, all of it in a pool the
declining block reward is paid out of, and a tail emission of 66 LETH a block once the pool's share
falls below it (#111, #133).

**It stays private.** Nobody can buy it: no pool, no listing, no promotion. A tradeable joke is a
financial product with real losers, and in the EU it falls under MiCA.

## How the work is done here

- tests first, and a counter-run that proves the test bites: break the thing on purpose, watch the
  right test fail, revert
- integers only for money, `Math.addExact`, and the supply invariant after every block: the sum of
  every balance is the genesis supply plus what the tail has minted
- every number in a commit message or an issue carries the command that measured it
- data minimisation is a rule, not a setting: no account, no identity check, no telemetry, and a
  balance is computed from the chain rather than requested from anybody (`NoBalanceQueryTest`
  fails when the chain package can name a networking type at all)
- `./gradlew build` prints what ran, including "no test classes" while that is true
- `make` (= `make help`) lists the make targets, one for each task this build has; `make build` is
  the everyday gate
- mutation testing runs in GitHub Actions only (`.github/workflows/mutation.yml`: weekly, by hand,
  and when its own setup changes), in parts, never on a developer's machine;
  `gradle/mutation-parts.json` names the parts and the floor their sum is held to; beside the floor the
  mutation ratchet holds the detected mutants themselves to `mutation-baseline.txt` (lenient, see
  `docs/COVERAGE_EXCEPTIONS.md`)
- commits and pull requests made with an AI agent may name it (a `Co-Authored-By` trailer, a
  session link, a "Generated with" line): `AI_USAGE.md` in the profile repository says how the
  projects are made. The rule that kept such lines out, and its check, were withdrawn by the
  maintainer on 2026-11-10 (astrapi69/astrapi69#14)
