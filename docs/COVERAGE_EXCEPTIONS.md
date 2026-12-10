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

## transport-D-F

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) on 6e978fc: 49
mutations, 46 detected (11 of them by a timeout), 3 survived, 0 without coverage. All three were gaps and have
tests now, so none stays:

- `Frames.write`, line 60, `>` becomes `>=`, and `Frames.read`, line 89, the boundary of one of its two
  comparisons changed (the log names the line, not which of the two): `FramesTest.aFrameAtAnEdgeOfTheLength_isWrittenAndRead`
  writes and reads a frame of length 1 (the type alone), one of exactly the maximum the reader accepts, and one of
  exactly `Frames.MAXIMUM_FRAME`, so it covers both comparisons.
- `Discovery.isItself`, line 132, the removed call to `PeerBook.isItself`:
  `DiscoveryTest.anAddressThatIsThisNodeItself_isNeverDialledAgain` follows Node's order (isItself, then
  unreachable) and asserts that the address does not wait, is not dialled after the pause, and is not taken up
  again when a peer passes it on.

## transport-Node-conditionals

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) on 6e978fc: 88
mutations, 81 detected (47 of them by a timeout), 7 survived, 0 without coverage. Six were gaps and have tests now:

- `Node.endedDial`, line 436, `if (admitted)` negated, and `Node.serveAnonymously`, line 1163, `peer != null`
  negated: `RedialTest.aConfiguredPeerThatEndsEveryHandshake_waitsLongerEachTime` and
  `RedialTest.aConfiguredOnionAddressThatEndsEveryHandshake_waitsLongerEachTime` let a configured peer end every
  handshake before HELLO and check that the fourth attempt waits the pause after three failures.
- `Node.preferred`, line 692, either comparison negated: `DuplicateConnectionTest.theConnectionBothKeep_isTheOneTheSmallerIdentityDialled`.
  A negated comparison still leaves both ends with the same connection, only the other one, so the existing tests
  of #117 passed; the new one checks which.
- `Node.listenAnonymously`, line 1011, `<` becomes `<=`, and `Node.acceptAnonymously`, line 1048, `>` becomes `>=`:
  `AnonymousInboundTest.anOnionServiceWithALimitOfOne_takesOneZonePeer_andRefusesTheSecond`.

One stays:

- `Node.preferred`, line 692, `ConditionalsBoundaryMutator`: `nodeId < peer.hello().nodeId()` becomes `<=`.
  Equivalent. The two differ only for a peer with this node's own identity, and such a peer never reaches
  `preferred`: its only caller is `admit` (line 671), which runs after `shakeHands` has refused a HELLO with this
  node's identity as "this node itself" (line 728), and an identity of 0, a command's, never counts as a duplicate
  (line 663). Tried: a node's identity is drawn and never 0 (`drawNodeId`, line 202), and no option sets it.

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

## root-A-B

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) (attempt 2) on
6e978fcb: 157 mutations, 144 detected, 12 survived, 1 without coverage. Ten were gaps and have tests now:

- `AddressTextTest.theForm_isCheckedPartByPart` refuses a text of one part and one of two parts whose first part
  is no network, for the lambda in `AddressText.readOldForm` (line 277, `true` returned for every part): until
  now only a text of four parts reached that refusal, and the number of parts alone refuses it there.
- `AddressTextTest.theTwoOldForms_areNotTakenForEachOther` for `AddressText.readOldForm` (line 287, the condition
  that picks the message negated): the old key of an account read as a published address, and an old address
  read as an account, each with its own message.
- `AddressTextTest.keysThatAreNoKeys_areRefused` refuses an address whose spend key is no Ed25519 key, naming
  part 3, for `AddressText.Written.publishedAddress` (line 426, the removed call to `requireDecodes`, and
  `firstKeyPart + 1` becoming `firstKeyPart - 1`).
- `AmountTest.theHashCode_followsTheAmount` and the new `BytesTest.theHashCode_followsTheContent` for the two
  `hashCode` methods (`Amount`, line 197, and `Bytes`, line 107, 0 returned). Both keep the contract of
  `hashCode` with the mutant; what they lose is the spread. `Bytes` is the key of the balances and nonces of
  `ChainState` and the senders of `TransactionPool`, all in hash maps, and is not comparable, so a map whose keys
  all collide finds a key by walking every entry.
- `BlocksTest.aPunOfExactlyTheLimit_isTaken` for the constructor of `BlockBody` (line 82, `pun.length() >
  PUN_LIMIT` becomes `>=`): until now only a pun one character beyond the limit was built, which both refuse.
- The new `BlockLimitsTest` for the constructor of `BlockLimits` (line 59, `futureMillis < 0L` becoming
  `<= 0L`, and line 64, `maximumBytes < 1` becoming `<= 1`): no time in the future and one byte are taken, one
  below each is refused with its message.
- `BlocksTest.aCounterThatReachesTheLimitExactly_isStillMined` for `Blocks.mine` (line 177, `pun.length() >
  BlockBody.PUN_LIMIT` becomes `>=`): the pun a counter brings exactly to the limit is mined, one character more
  is not.

Two are not in this part any more, each removed by a pull request of its own:

- `Amount.parse`, line 102, `ConditionalsBoundaryMutator`: `point < 0` became `point <= 0`. The two differed for
  a text that starts with the point, which both refused, by a `NumberFormatException` that did not name the
  text. Looking at it showed that `parse` took texts `toString` never writes, such as "1.-0000001" for
  0.99999999 LETH; #371 made it refuse them, with the text, and `parse` now checks the whole text against what
  `toString` writes before it looks for the point.
- `Blocks.utf8`, line 195, `NullReturnValsMutator`: no coverage, because nothing called the method. #369
  removed it.

One stays:

- `AddressText.normalised`, line 219, `ConditionalsBoundaryMutator`: `codePoint < 0x80` becomes
  `codePoint <= 0x80`. Equivalent. The two differ only at U+0080, a C1 control character, for which
  `Character.isLetterOrDigit` is false, so `asciiLetterOrDigit` is false either way and line 220 refuses the
  character with its position and code point. Tried:
  `AddressTextTest.anInvisibleCharacter_isRefusedWithItsPositionAndCodePoint` has the case U+0080 now, and it
  passes with the mutant in place as it does without.

## transport-A-B-C

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) (attempt 2) on
6e978fcb: 72 mutations, 62 detected (17 by timeout), 9 survived, 1 without coverage. Nine were gaps and have
tests now:

- `AnonymityZoneTest.aTransferHandedOverThroughTheOnionService_isRelayedInTheClear` for `AnonymityZone.isMember`
  (line 86, `false` returned): a command connected through the onion service is a zone peer without a node
  identity, and its transfer came from the zone, so it is relayed in the clear rather than taken for the node's own.
- `AnonymousInboundTest.aFullZone_doesNotDialWhatItLearns` for `AnonymityZone.outgoing` (line 116, `0` returned): a
  zone of one connection that has it leaves an onion address it learns in the book, rather than dialling it only to
  be refused for its own limit.
- `AnonymityZoneTest.anOwnTransfer_goesOnlyToTheZone` asserts now that nothing says the transfer waits, for
  `AnonymityZone.send` (line 151, `false` returned after the transfer went out).
- `AnonymityZoneTest.aWaitingTransfer_goesOutOnce` for `AnonymityZone.joined` (line 161, the removed call that
  empties the waiting transfers).
- `SyncMessagesTest.aPayloadWithAByteAfterItsEnd_isRefused` for `BlockRequest.decode` (line 56) and
  `ChainEntry.decode` (line 79), the removed calls to `Wire.requireEnd`. The same test covers `Locator.decode`
  (line 104) of the part transport-L-M-NoRoom-O.
- `ClientTest.aNodeThatNeverSaysHello_isGivenUp_andTheConnectionClosed` for `Client.open` (line 74, the removed
  handshake time, and line 88, the removed `close` when the HELLO does not come) and
  `ClientTest.aClosedClient_closesItsConnection` for `Client.close` (line 131).

One stays:

- `Bootstrap.genesisFrom`, line 107, `VoidMethodCallMutator`: the call to `Client.closeInOrder` removed. Equivalent
  for every peer that keeps the protocol. `closeInOrder` closes the client's direction and reads until the peer
  closes the other (lines 112 to 125 of `Client`), so that a node has handled everything that was sent. Here the one
  request the bootstrap sends (line 105) has been answered and the answer checked (line 106) before line 107, and
  without the call the `try` with resources (line 92) closes the socket at once. A node records nothing when the
  connection of a peer past its handshake ends with an `IOException` that is neither a `ProtocolViolation` nor a
  timeout (`Node.recordTheEnd`, lines 629 to 645). The two differ only for a peer that, after its answer, sends a
  frame `Frames.read` refuses (a length outside 1 to the maximum, line 89) or never closes its side: with the call,
  `genesisFrom` refuses a block it has checked already; without it, the block is taken. No test pins that refusal, since it is not what the bootstrap is for:
  the block was checked against the HELLO and verified before. Tried: `BootstrapTest` passes with the mutant in
  place.

## transport-G-H

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) (attempt 2) on
6e978fcb: 130 mutations, 115 detected (56 by timeout), 10 survived, 5 without coverage. Fourteen were gaps and
have tests now. The tests of `Gossip` talk to a node through `RawPeer`, a peer that speaks the protocol frame by
frame, so that the frame the node sends next, or its disconnect, is what they read. While a synchronisation runs
a CHAIN answer is taken; once it has ended, the next one is a CHAIN answer nobody asked for and disconnects the
peer, which is how most of them see that it ended:

- `SyncEndTest.blocksWithoutABlock_endTheSynchronisation` for `Gossip.onBlocks` (line 298, the removed
  `endSynchronising` after BLOCKS without a block, which no test sent).
- `SyncEndTest.blocksWithABlockThePeerDidNotAnnounce_areRefusedAtItsHeight` for `Gossip.onBlocks` (line 307, the
  negated loop condition that skips the check of the hashes, and line 311, `asked.first() + index` becoming a
  subtraction): the second block is not the one announced, so the refusal names height 3, where the mutant of
  line 311 names height 1.
- `SyncEndTest.blocksForAForkPointTheChainLeft_endTheSynchronisation` for `Gossip.onBlocks` (line 318, the removed
  `endSynchronising` after a stale fetch): a second peer moves the chain away from the first peer's fork point
  while the first peer's blocks are on their way.
- `SyncEndTest.aForkWithNoMoreWork_isRecordedAndEndsTheSynchronisation` for `Gossip.continueFetching` (line 341,
  `rest.base() + 1` becoming a subtraction; line 343, the negated `rest.more()` that adds "within one CHAIN
  answer"; line 344, the removed `endSynchronising`). `ForkChoiceTest.aForkDeeperThanOneChainAnswer_isRecordedAndNotFollowed`
  asserts the whole record now as well, with the remark.
- `SyncEndTest.aForkTakenWhole_endsTheSynchronisation` and
  `SyncEndTest.afterAFullChainAnswer_blocksBeforeTheNextAnswerWereNotAskedFor` for `Gossip.continueFetching`
  (line 346, the negated `rest.more()`, one test for each direction), the second also for line 348 (the removed
  `peer.fetch(null)`, after which BLOCKS that come before the next CHAIN answer are read against the fetch that
  ended).
- `ServedChainFileTest.aServedFileThatCannotBeWritten_isNamedInARefusal` for `Gossip.write` (line 429, the negated
  `withChain` in the refusal and the removed `refusals.add`): a directory takes the place of the served file, and
  the chain and the pool each name what could not be written.
- `ServedChainFileTest.aDoubleSpendWrittenIntoAServedFile_isNotSentOn` for `Gossip.takeIn` (line 450, `true`
  returned for a transfer the pool refused, which then went to the peers as the node's own).
- `HandshakeTest.aListeningPortFrom0To65535_isTaken` and `HandshakeTest.aListeningPortOutside0To65535_isRefused`
  for the constructor of `Hello` (line 87, `listenPort > 65_535` becoming `>=`).
- `HandshakeTest.aHelloThatEndsEarly_isRefusedForWhatItLacks` for `Hello.decode` (line 220, `payload.length <
  MAGIC_BYTES.length` becoming `<=`): the magic alone is refused where the version should begin, the magic
  without its last byte for the missing magic.

One stays:

- `Gossip.write`, line 414, `VoidMethodCallMutator`: the removed `takenIn.clear()` at the start of the function
  given to `ChainFile.writeMerging`. Equivalent. `takenIn` is a new list in each call of `write` (line 407), and
  the function runs once per call: `ChainDatabase.changeMerging` applies it once, inside one transaction that
  `inTransaction` opens once and does not repeat (lines 222 to 235 and 336 to 375 of `ChainDatabase`). The list is
  empty whenever the clear runs; the clear keeps the function right for a transaction that is tried again, which
  no write does. Tried: no write in the tests or the main code runs the function twice, so no test can see a list
  that was not cleared.
