# Coverage and mutation exceptions

Every mutation the tests do not detect, survived or without coverage, with the reason it stays: one entry per
mutant, with its class, line and reason, as in mystic-crypt (decided by the maintainer on 2026-12-09, #327). A
mutant that is a gap gets a test, not an entry; an entry is for a mutant that is equivalent or cannot be reached,
and it says what was tried.

The list of mutants comes from the job `floor` of `.github/workflows/mutation.yml`, which prints each one that was
not detected, by part, class and line, in its log and its summary (#355). The parts are those of
`gradle/mutation-parts.json`. They are worked through one pull request each, the part with the fewest mutants not
detected first (#327, step 4); a part that has no section here is not worked through yet.

## root-Ca-Co

Measured in run [48528828850](https://github.com/astrapi69/lethenon/actions/runs/48528828850) on 849e6fc6: 89
mutations, 86 detected, 3 survived, 0 without coverage. Two of the three were gaps and have tests now:
`CanonicalEncodingTest.aBlockHeaderOfAnotherVersion_isRefused_insideAChainFileOfTheRightVersion`
for `CanonicalEncoding.readBlockHeader` (line 248, the removed call to `requireKnownVersion`) and
`ConsensusRulesTest.aLineWithARange_admitsOnlyInsideIt` for the lambda in `ConsensusRules.admits` (line 293,
`true` returned for every height). One stays:

- `ConsensusRules.requireAdmitted`, line 321, `ConditionalsBoundaryMutator`: `height < line.get().fromHeight()`
  becomes `height <= line.get().fromHeight()`. Equivalent. Line 321 is reached only when the chain has a line for
  the scheme and that line does not admit the height (line 311). `SchemeActivation` refuses a line whose end is not
  after its start (line 67), and its `admits` is `height >= fromHeight` and, where the line ends,
  `height < untilHeight` (line 120), so every line admits its own `fromHeight`. A height equal to `fromHeight`
  returns at line 311, and the two comparisons differ at no height that reaches line 321. Tried: a block at
  exactly `fromHeight` is admitted before the comparison runs, and a line that does not admit its own start cannot
  be built.

## root-T-W

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) on 6e978fc: 171
mutations, 165 detected, 5 survived, 1 without coverage. The five that survived were gaps and have tests now:

- `TransactionBody`, line 83, `>` becomes `>=`: `CanonicalEncodingTest.aMemo_ofExactlyTheLimit_isKept` builds a
  memo of exactly `MEMO_LIMIT` characters and reads it back through the encoding.
- `Transfers.prepare`, line 78, `<` becomes `<=`: `TransfersTest.exactlyWhatIsStillAvailable_feeIncluded_isPrepared`
  spends exactly what the waiting transfers leave, the fee included.
- `Transfers`, line 105, the filter of `countFrom` returning `true`:
  `TransfersTest.aWaitingTransferOfAnotherAccount_takesNoNonceOfThisOne`.
- `TypedText.asCharacterClass` and its lambda, line 80, `""` returned:
  `TypedTextTest.theCharacterClass_matchesExactlyTheList` compiles the class and compares it with the list at every
  code point. The tests of `SeedPhrase` detect the same mutant in a JVM of their own, yet PIT counted it as
  survived; the likely reason, not measured, is that `SeedPhrase` compiles its pattern once, when its class loads,
  and PIT's minion had loaded it before the mutant was in place. The class is read directly now, so the order no
  longer decides.

One stays:

- `WalletFile.cannotRun`, line 319, `NullReturnValsMutator`: `null` instead of the `IllegalStateException`, so
  `throw` would throw a `NullPointerException`. Not reached by a test, and not reachable on a working installation.
  It runs only when `PassphraseEnvelope` (mystic-crypt 13.15) throws a `GeneralSecurityException` while sealing
  (line 156) or opening (line 289), which it declares for a key that cannot be derived or sealing that fails: the
  JCA without PBKDF2 or AES-GCM. What a caller can cause arrives otherwise: a wrong password or an altered file as a
  `SecurityException`, another format as an `IllegalArgumentException`, and `PassphraseCryptor.decrypt`, which reads
  the files of 0.1.0, declares no `GeneralSecurityException` at all. Tried: taking the provider away in a test would
  take it from every other test in the same JVM.
