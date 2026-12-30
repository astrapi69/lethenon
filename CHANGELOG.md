## Change log
----------------------

Unreleased
-------------

CHANGED:

- the javadoc jar holds no web fonts any more, which made it about 4 MB larger; the pages use the fonts of the system

Version 0.10.0
--------------

**0.10.0 shows a wallet's history, writes addresses with a checksum, and lets a transfer reach the node
that serves the chain file.** Three things to know before the update:

- **The chain database has a new format.** The first write of 0.10.0 lifts a chain database of 0.6.0 to
  0.9.0 to version 2 of its tables, and from then on those versions refuse the file, and so does every
  program built on them, such as mystic-crypt-ui's plugin until it moves to 0.10.0. Copy the chain file
  before the first start if you may want to go back; without a copy, `lethenon export` writes a file
  that 0.9.0 reads.
- **There is no seed node of the test network at present.** A new node needs `--peer <host>:<port>`, the
  address of a node somebody you know runs; a node without one says so.
- **Update both sides of a transfer.** 0.10.0 prints accounts and addresses as `tleth1:...`, which 0.9.0
  and earlier refuse; the old form is still read on the test chain.

SECURITY:

- Fixes a security issue; its advisory follows once this release is on Maven Central (GHSA-6vj6-wrhj-mw4c).

FORMAT:

- **The chain database has version 2 of its tables** (#299, ADR 0006), which adds the table
  `served`, the mark a listening node sets on the file it serves. This version reads versions 1 and 2,
  and every write lifts a database of version 1, in the same transaction; reading lifts nothing. 0.6.0
  to 0.9.0, and the desktop plugin built on them, refuse a database of version 2 with "has tables of
  version 2". A file lifted while an older program has it open fails at that program's next access,
  loudly. `lethenon export` still writes a chain file of 0.5.0
- **The wallet file, the block encoding, HELLO and the peer list are those of 0.9.0**, and so are the
  chain identifier and the genesis block of the test network: wallets move between the two versions, and
  nodes of both talk to each other.
- **Measured against the published 0.9.0** (`docs/launch/compatibility-0.10.0/`):
  - 0.9.0 is the tar.gz of the GitHub release, its `.sha256` and its signature by the release key's
    signing subkey checked. This one was built from fc979a7, whose code and build are the release's,
    with the full gate (`bash docs/launch/compatibility-0.10.0/build.sh fc979a7`: 132 classes, 1558
    tests, 0 failures, 0 errors, 1 skipped). `measure.sh` next to it ran both command lines: 86 rows,
    0 not as expected.
  - Each version wrote a test chain of four blocks: an Ed25519 transfer of 12.5 LETH, 20 LETH to a
    published address and its sweep, and 100 LETH to the holder's ML-DSA-65 account with 5 LETH from
    it. Both compute the recipient's 17.5 LETH and the address owner's 20 LETH.
  - **This version on 0.9.0's chain:** the same balances, and reading leaves the file as it was. A
    transfer of 7 LETH left waiting by 0.9.0 is mined by this version, whose first write says that it
    lifted the tables from version 1 to version 2: the recipient holds 24.5 LETH after 5 blocks.
  - **0.9.0 on a chain of version 2:** `balance` and `mine` end with exit code 1 and "has tables of
    version 2 and this build reads version 1; it is not used", and the file stays as it was.
  - **The way back:** `lethenon export` writes the chain and what waits as a chain file of 0.5.0.
    0.9.0 reads it, mines the transfer that waited, and has a database of version 1 again: 25.5 LETH
    after 6 blocks.
  - **Wallets in both directions:** each version computes the balances of the other's wallets.
    0.9.0 refuses an account or an address in the new form; this version takes the old form and says
    that it has no checksum.
  - **The network:** `lethenon sync` fetches the chain in both directions, and a node of each version
    takes the blocks a miner of the other mines: 177 each in the 12 seconds the miners ran.
- **For programs, one constructor is gone**: that of the record `Sync.Synced`, which has a fourth
  component. Everything else public in 0.9.0 is still there, compared with `javap -protected` over both
  jars, the command line's package left out.
- A command that writes into a chain database of 0.6.0 to 0.9.0 says that it lifted the database's
  tables from version 1 to version 2, in one line on standard output when it happens, before
  anything else it prints about the chain: lethenon 0.9.0 and earlier can no longer read the chain
  afterwards. A read lifts nothing. For programs: `ChainFile.nextWriteLiftsTables()` says
  beforehand whether the next write lifts them, reading the version and changing no file, and
  `ChainFile(Path, Consumer<Migration>, Consumer<Lift>)` learns of each `ChainFile.Lift` once the
  write that made it is committed

ADDED:

- `lethenon history --chain <file> --wallet <file>` prints the wallet's history (#266): one line per
  movement, with its block and time or "waiting for a block", its direction and kind, the amount, the
  fee the wallet paid, the other side and the memo, then a line that says what was read and what it
  adds up to. A payment out to a one-time destination names no address, since the address it was
  made for is not in the chain; a chain that does not verify is refused with exit code 1
- A wallet's history, computed from the chain the caller holds and asked of nobody (#266):
  `WalletHistory.of(chain, waiting, accounts, address, viewPrivateKey)` lists every movement of the
  wallet's money in the order of the chain, each with its block and time or "waiting", its
  direction (in, out, or within the wallet), its kind (a transfer to an account, a payment to a
  one-time destination, a sweep, a block reward), the amount, the fee the wallet paid, the
  counterparty and the memo. A sweep and a transfer between the wallet's two accounts read as one
  movement within the wallet, of which only the fee leaves it. The movements in blocks add up to
  what the replayed state holds on the wallet's accounts and on its recognised one-time
  destinations; a waiting transfer is listed and not counted, and one whose signature does not
  verify is left out. Like `WalletScan` it takes the view private key and no spending key, and a
  chain that does not verify has no history
- An address is written with its chain and a checksum (#309, ADR 0007): `leth1:` or `tleth1:`, the
  keys as before and 8 hex characters of SHA-256, read through `AddressText` in the order the record
  fixes - normalise, form, checksum, network, keys - so a mistyped, truncated or garbled address, an
  unknown version and an address of the other chain are each refused with their own message.
  Normalising drops 24 listed spaces anywhere, at the start and the end too, and refuses every other
  character outside ASCII letters, digits and `:` with its position and code point, invisible ones
  such as U+200B and U+FEFF and direction controls such as U+202E included; the seed phrase reader
  takes the same 24 from the same list (`TypedText`) and reads exactly what it read before. The
  command line prints the new form everywhere it prints an account or an address, and `wallet
  create` and `wallet restore` print both chains' forms. A program on a lethenon from before this
  change, such as mystic-crypt-ui's plugin before its version bump, refuses the new form; the old
  forms are still read on the test chain and as a recorded address, and `PublishedAddress.parse`
  reads both
- `node --mine --threads N` mines on N threads, from 1, the default, to as many as the machine has
  processors; any other number is refused before the password is read (#201). Thread `i` of `N` tries
  the counters `i, i+N, i+2N, ...` of the same block, so no two try the same pun, and the first block
  found ends the round for the others. The start line names the threads. For programs:
  `Blocks.mine(body, attempts, first, step)` beside `Blocks.mine(body, attempts)`, which is its part
  0 of 1, and `Miner.start(node, beneficiary, pun, threads)`. The mining threads are platform threads
  now, also the one of the default, so that they cannot hold the carriers the node's virtual threads
  answer its peers on
- A wallet can be closed (#311): `Wallet` is `AutoCloseable`, and `close()` overwrites the entropy and
  the seed it keeps. Every use of a closed wallet throws an `IllegalStateException` rather than
  answering with the keys of a seed of zeros, writing it to a wallet file included; closing it again
  does nothing, and a close waits for a key being derived instead of overwriting the seed under it.
  Every command that opens or makes a wallet closes it once it has what it needs, on success and when
  it refuses; `mine` and `node --mine` close it as soon as they have the account to pay, before they
  mine
- The 24 words of a wallet go in and out as a character array the caller overwrites, as the password
  does (#311): `Wallet.phraseChars()` and `Wallet.fromPhrase(char[])`, `SeedPhrase.phraseChars(byte[])`
  and `SeedPhrase.toEntropy(char[])`. `Wallet.phrase()`, `Wallet.fromPhrase(String)`,
  `SeedPhrase.fromEntropy(byte[])` and `SeedPhrase.toEntropy(List)` stay and are deprecated, since a
  String cannot be overwritten. The characters are read exactly as a String is: `TypedPhraseTest`
  compares both readers over every code point of the Basic Multilingual Plane in four places of a
  phrase. Every copy a wallet makes on its way to being one - its fresh entropy, the entropy of its
  words, of its shares or of its file, the checksum of the entropy, the words its seed is stretched
  from - is overwritten before it is dropped, and so is the entropy of a phrase that is refused.
  `lethenon wallet create` prints the words and `wallet restore` reads them, and every wallet command
  its password, without a String of them, a line ending where it did before. Out of reach of the
  library: the platform's PBKDF2 key keeps a copy of the words and of the seed until the collector
  reaches it, the buffers of standard input and output hold the characters too, and a wallet keeps
  its entropy and its seed for as long as it is used
- `ChainFile.needsMigration()` says whether the next read or write of a chain starts with a migration
  from the file format of 0.5.0 into a database, before it happens (#222): true for a file that is
  not an SQLite database and for a migration an earlier run stopped between its two renames, false
  for a database and when there is no chain yet. It reads at most the first 16 bytes of the file and
  creates, changes and deletes nothing, so a program can say what the migration does, and that 0.5.0
  cannot read the chain afterwards, before the first read
- A command that migrates a chain file of 0.5.0 into a database says so (#219): one line on standard
  output, before anything else it prints about the chain and before a node's start line, naming the
  chain, the blocks and waiting transfers it compared and the old files it kept, and that 0.5.0 can no
  longer read the chain. A migration an earlier run began and this one finished says that instead. For
  programs: `new ChainFile(path, consumer)` hands each migration to the consumer as a
  `ChainFile.Migration`; `new ChainFile(path)` reports nothing, as before

CHANGED:

- CHANGED BEHAVIOUR: there is no seed node of the test network at present, and the list of the seeds'
  IP addresses, `TestNetworkSeeds.CLEARNET`, is empty. A node that is given no `--peer` and does not go
  through Tor says so and names `--peer`. On an empty chain file it is refused, also with `--mine`,
  which would otherwise start a chain of its own instead of joining the test network; on the test
  network's chain it runs and waits for others to connect. A test chain of one's own starts with
  `--no-default-peers --mine`, as before. The seed's onion address stays, and through Tor a node
  without `--peer` still dials it
- CHANGED BEHAVIOUR: a transfer written into a chain file that a node serves reaches the node
  (#299, ADR 0003). Before, the node wrote its pool over the file's waiting transfers at its next
  block, and a transfer that `send` without `--node` or another program had written there was gone
  without a word. A node that listens now marks the file it serves with its address, its process id
  and the start of its process, and removes the mark when it stops. `send` and `faucet` without
  `--node` hand the transfer to the node of a live mark, and fail with a message naming `--node`,
  writing nothing, when it does not take it; on a mark a killed node left behind they write into
  the file and say so. Before a node writes its pool over the file, it offers its pool every waiting
  transfer there that it did not write, in the same transaction: one admitted is sent on as its own,
  one refused is dropped with a refusal on its output. For programs: `ChainFile.servedBy()` and
  `ServingNode.isRunning()` ask whether a node serves the file, `ChainFile.writeMerging` writes the
  way a node does, and `ChainFile.markServedBy` and `unmarkServedBy` set and remove the mark
- CHANGED BEHAVIOUR: a seed of the test network is held to the genesis block in the code (#342,
  ADR 0003). A node or a sync on an empty chain file that takes its genesis block from a seed's
  address, clearnet or onion, dialled by default or given with `--peer`, refuses it unless the
  seed's HELLO announces `TestNetworkSeeds.GENESIS_HASH`; the refusal names the seed and both
  hashes, nothing is written, and a node tries its next peer. Before, whatever answered at a seed's
  address chose the chain a newcomer joined. Any other peer is still trusted on first use
- CHANGED BEHAVIOUR: a failed attempt on an address no longer forgets it (#296, ADR 0003). A dial
  that is refused, or a connection that ends without a handshake, counts a failure: the address
  waits 60 seconds, twice as long after each further counted failure and at most an hour, and is
  neither dialled nor passed on while it waits. It leaves the book after 3 counted failures without
  ever a success, or after 10 with no success for 24 hours. A further failure counts only once a
  connection to some other address has succeeded since the last one, so an outage on the node's own
  side no longer empties its book. The refusal log says how long the address waits and how many
  failures it has, instead of forgetting it. An attempt sets the address's last try when discovery
  takes the address, so a retry waits again from then: neither a fill running at the same time nor
  one running before the retry's outcome is recorded dials it a second time, and a failure sets the
  last try once more, so the pause runs from the failure. A dial this node had no room for gives the
  last try back. A first attempt is taken once as well: two fills at once never take the same
  address, and a connection that ends without a handshake records its failure before the address
  leaves its handshake, on the clearnet and in the anonymity zone. No family caller is affected:
  `PeerBook` and `Discovery` are package-private
- CHANGED BEHAVIOUR: `lethenon sync` says when it switched to a fork with more work, and how many of
  the file's blocks the fork replaced: "switched to a fork with more work: 1 block(s) of the file
  replaced by 2, now at height 2" where it printed "took 1 block(s), now at height 2", as if the
  chain had only grown. `Sync.Synced` has a fourth component, `replaced()`, the file's blocks after
  the last one the file and the new chain share, 0 when the chain only grew or stayed; the fork
  brought `replaced() + taken()` blocks. A program that builds a `Synced` itself passes it as well
- CHANGED BEHAVIOUR: `Amount.parse` reads only what `toString()` writes (#371): the digits 0-9
  without a leading zero, a point and exactly eight decimals. It read more, since both parts went to
  `Long.parseLong`, which takes a sign and any Unicode decimal digit: `1.-0000001` was read as
  0.99999999 LETH, `0.+0000001` as one lethe, `+1.00000000` and the Arabic-Indic one followed by
  `.00000000` as one LETH. Every other text is refused with an `IllegalArgumentException` that names
  it, and so is a text of that form beyond the largest amount, 92233720368.54775807, which was an
  `ArithmeticException` or a `NumberFormatException` without the text. `Amount.parseLeth`, which the
  command line reads typed amounts with, is not changed
- mystic-crypt 14.0 and crypt-data 13.4 under the library, from 13.10 and 13.3. With them come Bouncy
  Castle 1.87, guava 33.8.0, jackson 2.23.1, commons-lang3 3.22.0 and commons-text 1.15.0, and
  commons-beanutils, commons-collections 3.2.2, commons-logging and jobj-compare leave the class path:
  the command line ships 39 jars where 0.9.0 shipped 43
- sqlite-jdbc 3.55.0.0, from 3.54.1.0. The build runs on Gradle 9.9.3
- Reproducible builds are checked on every push and pull request (#310): the workflow
  `reproducible.yml` builds the jar, its sources and javadoc jars and the command line's zip and
  tar.gz twice from the same commit, in two checkouts and in another time zone, locale and umask, and
  fails naming the archive that differs. The README's "Rebuilding a release" says how to rebuild a
  release from its tag and compare it with Maven Central and the GitHub release; 0.9.0 rebuilt that
  way gives all five of its files byte for byte, and the release notes link it from now on

FIXED:

- `lethenon sync` writes the chain it ends on also when the peer is on a fork with more work and no
  more blocks than the file held: until now the file kept the lighter chain, while the sync reported
  the height of the fork it had taken. `Sync.once` writes whenever the chain changed; `Synced.taken()`
  stays the difference in blocks, which is 0 or less after such a switch
- `Amount.toString()` writes its decimals in the digits 0-9 whatever the default format locale
  (#370). Under a locale with digits of its own, such as `ar-EG` or `fa-IR`, the eight decimals came
  out in that locale's digits, behind a whole part in 0-9. What is signed never changed: a block
  holds an amount as its lethe, a number, not as text. The text reached what the commands print and
  what a program shows
- A wallet overwrites the 32 bytes each of its key pairs is made from once the pair exists, and also
  when the pair is refused; the randomness the platform's generator reads them from keeps no copy of
  its own. Every node those bytes are derived through is overwritten as well, its private key and its
  chain code: mystic-crypt 14.0 closes all but the last one, and the wallet closes that one
  (mystic-crypt#422). Out of reach of this library: the copies the JDK makes inside `Mac` and
  `SecretKeySpec`
- `Node.close()` returns once the node's ports no longer take a connection (#325). It returned
  while the thread accepting on a listener had not yet finished closing it, and a dial right after
  `close()` was taken and reset instead of refused: 139 of 200 such dials without load. `close()`
  now waits for the accepting threads, at most five seconds
- Two fills at once never take more addresses than the node has free slots (#325). The room was
  counted outside the step that takes an address, and the last free slot could go to both: one
  dial was refused for the node's own limit, and its address stayed undialled while the node was
  full
- A node that has printed its start line always prints its stop line and what it refused when it is
  stopped (#336). It registered the hook that prints them after the start line, so a node stopped in
  between ended without either
- `SeedPhrase` no longer says that a phrase with one wrong word is never read as another wallet.
  The checksum of 24 words is eight bits, and of 12 words four, so about one wrong phrase in 256,
  or in 16, still holds its checksum and is a valid phrase of another wallet; the class comment
  and `toEntropy` now say so. No code of the library changes. `WalletTest`'s "a phrase with one
  wrong word is refused" took a wallet of fresh randomness and failed for the one wallet in 256
  whose changed phrase is valid, as it did once in CI; it takes a fixed wallet now, and a test of
  its own holds the case it failed on

DEPRECATED:

- `Amount.parse` is deprecated and goes in a later version. Nothing calls it, neither this library
  nor mystic-crypt-ui's plugin: a program that keeps an amount keeps its lethe (`Amount.lethe()`,
  `Amount.ofLethe`), and `Amount.parseLeth` reads a typed amount and also what `toString()` writes,
  which a test holds now. Until it goes, `parse` reads as #371 made it read

Version 0.9.0
-------------

**0.9.0 cleans the distribution and helps with typing a seed phrase.** The tar.gz ships no
pre-release any more, the libraries underneath are mystic-crypt 13.10 and crypt-data 13.3, and the
seed-phrase field completes the words of the list. The waiting-list ownership of a served chain
file (#299) stays as documented, by the decision of 2026-11-07; it is the next cycle's question.
No format change against 0.8.1.

ADDED:

- typing in the seed-phrase field offers the words of the list that start with what is typed, so a
  word is picked instead of spelled out; the completion never fills in a word by itself (#305)

FIXED:

- the pre-release pattern of `RuntimeDependenciesTest` reads a numbered build such as
  `-b180830.0359`, so a jar like jaxb-api 2.4.0-b180830.0359 can no longer ship unflagged, as it
  did in 0.8.0 and 0.8.1 (#301)
- CORRECTION to 0.8.1: its entry says "a release ships no pre-release" and that the command line
  distribution ships none. Both statements were false: the 0.8.0 and 0.8.1 tar.gz hold
  `lib/jaxb-api-2.4.0-b180830.0359.jar`, a numbered build of a jaxb-api 2.4.0 that was never
  released, which crypt-data 13.2 brought to the runtime class path and the pre-release pattern of
  those releases did not read (#301)

CHANGED:

- mystic-crypt 13.10 and crypt-data 13.3: the class path carries no pre-release any more. jaxb-api
  2.4.0-b180830.0359 left with crypt-data#133, silly-collection brings commons-collections4 4.6.0
  itself, and the dependency constraint of 0.8.1 is gone with its version property (#301). The
  library releases are verified on Maven Central with the family's signing subkey (RL-127's family
  exemption)
- sqlite-jdbc 3.54.1.0, published 2026-10-29 and so fourteen days in the open (RL-127)
- the archives carry a static manifest and fixed entry times and order, so a build of the tag
  reproduces the published bytes whatever the machine, language or directory (#314, family
  standard crypt-data#139)
- ADR 0007 proposes writing an address with its network and a checksum (#309); the decision and
  its implementation are open and nothing of it is in this release

Version 0.8.1
-------------

**0.8.1 brings fixes, above all for a program that uses the library, such as mystic-crypt-ui's
plugin.** A seed phrase pasted with the numbers of a backup sheet, with commas or with non-breaking
spaces is read (#286), and so is a single word (#292). A host that loads lethenon in a class loader
of its own opens chains (#223). A killed or crashed process no longer leaves a copy of sqlite-jdbc's
native library in the temporary directory, and a second copy of lethenon or of sqlite-jdbc in the
same JVM logs no error over it (#241). A node no longer stays below its twelve outgoing connections
while it has addresses to dial (#278). Also in this release: `--no-discovery` holds in the anonymity
zone too (#284), and the Windows launcher stops after its own error message, with the Gradle 9.8.2
of #276. No API is added or removed. The declared dependencies are those of 0.8.0, except that
commons-collections4 is held at 4.6.0: the libraries underneath bring the milestone 4.5.0-M2, and a
release ships no pre-release. Everything under CHANGED is in the build, the tests and the
documentation.

FORMAT:

- **Nothing changes in what is written.** The chain database (ADR 0006), the wallet file, the block
  encoding, HELLO and the peer list are those of 0.8.0. Since RELEASE-0.8.0 the code changed in
  `SeedPhrase` (#286), in how `ChainDatabase` opens a connection and loads sqlite-jdbc's native
  library (#223, #241), in `Discovery` (#278) and in `Node` (`--no-discovery`, #284). `BlockBody`,
  `BlockLimits`, `TransactionBody`, `TransactionSigner`, `Wallet`, `WalletScan` and `Hello` changed in
  their Javadoc only (`git diff -U0 RELEASE-0.8.0 <release commit> -- <file>`, every changed line a
  comment), and no changed line of `ChainDatabase` is a statement of its schema.
- **Measured on the release, against the published 0.8.0, in both directions**
  (`docs/launch/compatibility-0.8.1/`):
  - 0.8.0 is the tar.gz of the GitHub release, its `.sha256` and its signature by the release key's
    signing subkey checked. This one was built from c44bbed, whose code and build are the release's,
    with the full gate (`./gradlew clean build installDist`: 95 classes, 896 tests, 0 failures, 0
    errors, 0 skipped), on JDK 25.0.5.
  - Each version wrote a test chain of four blocks: an Ed25519 transfer of 12.5 LETH, 20 LETH to a
    published address and its sweep, and 100 LETH to the holder's ML-DSA-65 account with 5 LETH from
    it. Both compute the recipient's 17.5 LETH and the address owner's 20 LETH.
  - **Each version on a chain the other wrote:** the same balances and the same supply, and reading
    leaves the file as it was. A transfer of 7 LETH left waiting by one version is mined by the other,
    and the first reads the block back: the recipient holds 24.5 LETH after 5 blocks.
  - **Wallets in both directions:** each version computes the balances of the other's wallets.
  - **The network**, in a namespace of its own (`unshare -rn`, loopback only): `sync` from a node of
    the other version takes the whole chain, and it replays to the same blocks, transfers and supply,
    in both directions. A miner of one version with a node of the other as its peer: the peer took
    every block, 212 from a miner of 0.8.1 and 206 from a miner of 0.8.0, and ended at the miner's
    height.
  - 46 rows in `results.tsv`: 36 commands, every one exit 0, and 10 checks, every one passed; none a
    mismatch. Commands: `bash docs/launch/compatibility-0.8.1/build.sh c44bbed`, then `bash
    docs/launch/compatibility-0.8.1/measure.sh`. The network part needs a user namespace, which a
    systemd service may refuse (`/proc/self/uid_map`). `measure.sh` then fails, where 0.8.0's script
    went on and said done without a network row.
- **The way back to 0.5.0 is not measured again**: `lethenon export` is that of 0.8.0
  (`git diff --stat RELEASE-0.8.0 c44bbed -- src/main/java/io/github/astrapi69/lethenon/ChainExport.java
  src/main/java/io/github/astrapi69/lethenon/cli/ExportCommand.java` is empty), and the chain database
  only opens its connection another way, so 0.7.0's round trip still stands for it.

FIXED:

- `SeedPhrase.parse` reads a phrase as people paste it (#286). It may be numbered with `1.`, `1)`,
  `01`, `1:` or a bare number, with or without a space after it, and it may have commas, or a
  non-breaking space (U+00A0) or any other Unicode space separator between the words.
  `Wallet.fromPhrase` reads through it, and so does `lethenon wallet restore`, which takes the
  phrase on the first line of standard input. Such a phrase was refused as an unknown word or a wrong
  word count, which is why mystic-crypt-ui's plugin refused the words copied from its own numbered
  backup display (astrapi69/mystic-crypt-ui#802). Other marks are still refused, among them a hyphen
  or `(1)` in front of a word and a semicolon after one. `SeedPhrase.isKnownWord` reads a single word
  the same way (#292): a word of the list with any of these marks around it is a known word, two words or a
  number alone are not. Measured in `SeedPhraseTest`: ten pasted forms of a 24-word phrase each parse
  to its words and give its entropy back, and all ten were red before the change; seven single words,
  among them `1.abandon`, `zoo,` and a word with U+00A0, U+2007 or U+202F around it, are known words,
  and all seven were red before
- a host that loads lethenon in a class loader of its own, a pf4j plugin host for example, opens chains
  (#223). lethenon takes its SQLite connection from sqlite-jdbc's driver class itself
  (`org.sqlite.JDBC.createConnection`) instead of asking `java.sql.DriverManager`. The registry hands
  out only drivers its caller's class loader can see, and in such a host it had none for lethenon,
  whether no SQLite driver was registered at all or only the application's. Opening a chain failed
  with "No suitable driver found for jdbc:sqlite:..." unless `org.sqlite.JDBC` had first been
  initialised through the class loader that loads lethenon, the workaround mystic-crypt-ui's plugin
  carries. The command line was not affected, because there the library and the driver share one
  class path. Measured in `ChainFileOwnClassLoaderTest`, which writes a chain through a class loader of
  its own after the registry was set up from the application's, and reads it back; red before the
  change with "No suitable driver found for jdbc:sqlite:..."
- a process ended with `kill -9`, a crash or a power cut no longer leaves a copy of sqlite-jdbc's native
  library behind in the temporary directory: one copy per user and sqlite-jdbc version lives in the
  user's cache (#241). sqlite-jdbc extracts a fresh copy, 1.1 MB on Linux x86_64, in every JVM that
  loads it, and removes it only when the JVM ends normally, so every node, command or host ended that
  way added one.
  - Before its first database connection, the first lethenon of a JVM puts the library once into
    `$XDG_CACHE_HOME/lethenon/native/<sqlite-jdbc version>/<os>/<arch>/`, or `~/.cache/lethenon/...`
    when `XDG_CACHE_HOME` is unset, empty or not an absolute path, and reuses it while its bytes
    match.
  - It has sqlite-jdbc load it from there through the system properties `org.sqlite.lib.path` and
    `org.sqlite.lib.name`, which it sets only while sqlite-jdbc loads and takes back then.
  - Every sqlite-jdbc in the JVM reads those properties, and a native library loads into one class
    loader only. So the first lethenon claims the cache, in one step
    (`lethenon.sqlite.lib.claimed`). Another lethenon in the same JVM, a plugin loaded again or one
    starting at the same moment, and another program's sqlite-jdbc each extract a copy of their own,
    as before, without logging an error once the first lethenon's load is done. A sqlite-jdbc that is
    not lethenon's and loads its library in the few milliseconds the properties are set still reads
    them and logs the failure.
  - A host that set `org.sqlite.lib.path` itself keeps its choice, and a library name it set in
    `org.sqlite.lib.name` is put back.
  - Where the cache cannot be written, sqlite-jdbc extracts as before. Copies that earlier runs left in
    the temporary directory are not removed.
  - Measured in `OneNativeLibraryPerUserTest`: three writers, each killed after its first write, leave
    no copy in their temporary directory, and the cache holds one, written by the first and reused by
    the others; red before the change, with no copy in the cache. And in
    `NativeLibraryInClassLoadersTest`, each case in a JVM of its own: lethenon loaded again, another
    program's sqlite-jdbc after lethenon, and two lethenons at one moment all write and connect, and
    sqlite-jdbc logs no failure to load its library. With the properties left set, as the change first
    had them, it logged `Failed to load native library` with "already loaded in another classloader"
- a node no longer stays below its twelve outgoing connections while it has addresses it could dial
  (#278). A dial was counted twice between the slot it takes and the end of its connect, so a fill
  that ran then stopped one slot early, and only a failed dial filled again. Now every dial that
  found room fills again when it ends. The slot stayed free, with no refusal to explain it, until
  the next PEERS answer, an ended connection or a failed dial; nothing of a chain or a wallet was
  touched. It has been so since peer exchange came in 0.3.0. Measured in `DiscoveryTest`, which
  forces a dial and two fills into that order: eleven outgoing connections before the change, twelve
  after. And in the twelve-outgoing scenario with 16 virtual-thread carriers on two loaded cores: 3
  of 149 runs stuck at eleven for 60 s before, none of 150 after
- `lethenon node --no-discovery` keeps a node with its given peers in the anonymity zone (`--tx-proxy`)
  too (#284), and so does `Node.discoverPeers(false)` in the library. The switch never reached the
  zone's own peer exchange, so such a node still dialled, through the zone's proxy, the onion addresses
  a zone peer passed on while the zone had room (10 peers on the command line unless `--tx-proxy` names
  another maximum). That peer could therefore choose the node's other zone connections. The node still
  hears of those addresses and dials none of them, whether the switch is set before or after the zone.
  With discovery on, the default, nothing changes. Measured in `AnonymousInboundTest`, with the switch
  set before the zone and after it: the node hears of the learnt address and opens a connection to
  its given peer alone; red before the change, with two zone peers instead of one
- the Windows launcher of the command line, `bin\lethenon.bat`, ends with exit code 1 right after it
  reports that no `java` was found or that `JAVA_HOME` names a directory without one. The launcher of
  0.8.0 ran on past its message into the `JAVA_HOME` check and an attempt to start Java. The launcher
  is Gradle's start script, and the build moved from Gradle 9.7.1 to 9.8.2 under #276, whose script
  stops there; read from the two generated scripts. Windows itself is still untried
  (`docs/testnet.md`)
- the command line distribution ships no pre-release: `lib/` holds commons-collections4 4.6.0
  instead of the milestone 4.5.0-M2 that 0.8.0 shipped. lethenon does not use it itself. The family's
  comparator-extensions 2 brings the milestone, through silly-collection 28.2, which mystic-crypt
  13.9 and crypt-data 13.2 use. A dependency constraint raises it to 4.6.0, the version
  silly-collection 29.1 and comparator-extensions 3.1 declare, until the libraries bring a final
  release themselves. Of the 45 jars in `lib/`, the two that call into it call 8 of its members, and
  all 8 are in 4.6.0 with the same signatures. Measured in `RuntimeDependenciesTest`, which finds
  no pre-release on the class path; red before the change, with the milestone
- `AnonymousInboundTest`'s "a learnt onion address that never says HELLO gives its zone slot back" no
  longer fails when the node under test asks for peers late (#282), as it did once in CI. The node
  that passed the address on forgot it once its own handshake with it timed out, after
  `Node.HANDSHAKE_MILLIS` (5 s), so the node under test, asking later, never heard of it. The address is
  now a live onion node for the other nodes, so it stays known, and a mute listener only the node under
  test reaches, so the test also proves that this node dialled it. Reproduced with a pause of
  `Node.HANDSHAKE_MILLIS` and one second before the node under test connects: the old test fails with
  the CI run's message, the new one passes

CHANGED:

- a Javadoc warning fails the build; the Javadoc is English in any locale (#290). The `javadoc` task
  runs with `-Werror` and `failOnError` and `check` depends on it, so CI and a release's publish run
  stop on a missing comment; the published Javadoc of 0.8.0 was English already. The missing comments
  are written, not suppressed, among them those of the compact constructors of `BlockBody`,
  `BlockLimits`, `TransactionBody`, `WalletScan` and `Hello`, and of `TransactionSigner.verify` and
  `Wallet.split`; only comments change in those sources
- the test task fails the build, naming the classes, when a compiled test class left no JUnit XML
  result (#267). A test that ends the test JVM early, with `System.exit` for example, can therefore no
  longer let the build pass over classes that never ran; a run narrowed with `--tests` is not checked
  and says so. The check is the Gradle plugin `io.github.astrapi69.test-results-complete` 1.0,
  published on Maven Central, instead of a copied script (#276);
  `settings.gradle` resolves build plugins from the Gradle Plugin Portal and from Maven Central
- `PeerExchangeTest`'s "a node keeps at most twelve outgoing connections however many it learns of"
  waits until the newcomer has learnt the hub's addresses and has settled, at twelve peers or with
  nothing left to dial (#278). It then asserts what holds however the dials end: never more than
  twelve, twelve whenever an address is still heard of, and, when no dial failed, the three addresses
  beyond the twelve all heard of. It runs with every learnt address answering and with three that
  refuse. `FailedDialTest` measures what a refused learnt address does: it is forgotten with its
  refusal recorded, as ADR 0003 says, so three refused of fourteen leave twelve peers and nothing
  heard of. A wait that runs out names the newcomer's peers, its outgoing connections, what it heard
  of and its refusals
- the README has a section "How this project is made", before the licence: the project is developed
  with AI agents as a tool, its maintainer sets the goals, the rules and the architecture, and the
  section links the family-wide statement `AI_USAGE.md` (#279)

NOT YET IMPLEMENTED:

- `node --mine` computes on one thread (#201)
- a node or command that migrates a chain file of 0.5.0 prints no line about it (#219)
- `ChainFile` cannot tell a caller beforehand whether reading a file would migrate it (#222)

Version 0.8.0
-------------

**0.8.0 brings the wallet as bytes** (#258), for a program that keeps a wallet somewhere other than a
file - mystic-crypt-ui keeps it in its vault - and `SeedPhrase.isKnownWord`, for a check that names a
misspelled word of a seed phrase. Nothing changes in what is written: 0.7.0 and 0.8.0 read each other's
chains, wallets and blocks, and talk to each other. Also in this release: guava 33.7.2 through
mystic-crypt 13.9 and crypt-data 13.2 (#262), and a node that binds its port with SO_REUSEADDR (#247).

FORMAT:

- **Nothing changes in what is written.** The chain database (ADR 0006), the wallet file, the block
  encoding, HELLO and the peer list are those of 0.7.0; the byte API of #258 writes and reads the
  wallet file's own format, and the path API is written in terms of it.
- **Measured on the release, against the published 0.7.0, in both directions**
  (`docs/launch/compatibility-0.8.0/`):
  - 0.7.0 is the tar.gz of the GitHub release, its `.sha256` and its signature by the release key's
    signing subkey checked; this one was built from the release commit with the full gate
    (`./gradlew clean build`: 91 classes, 862 tests, 0 failures, 0 errors, 0 skipped).
  - Each version wrote a test chain of four blocks: an Ed25519 transfer of 12.5 LETH, 20 LETH to a
    published address and its sweep, and 100 LETH to the holder's ML-DSA-65 account with 5 LETH from
    it. Both compute the recipient's 17.5 LETH and the address owner's 20 LETH.
  - **Each version on a chain the other wrote:** the same balances and the same supply, and reading
    leaves the file as it was. A transfer of 7 LETH left waiting by one version is mined by the other,
    and the first reads the block back: the recipient holds 24.5 LETH after 5 blocks.
  - **Wallets in both directions:** each version computes the balances of the other's wallets.
  - **The network**, in a namespace of its own (`unshare -rn`, loopback only): `sync` from a node of
    the other version takes the whole chain, and it replays to the same blocks, transfers and supply,
    in both directions. A miner of one version with a node of the other as its peer: the peer took
    every block, 210 from a miner of 0.8.0 and 214 from a miner of 0.7.0.
  - 63 lines in `results.tsv`, every command exit 0, none a mismatch. Commands: `bash
    docs/launch/compatibility-0.8.0/build.sh <release commit>`, then `bash
    docs/launch/compatibility-0.8.0/measure.sh`.
- **The way back to 0.5.0 is not measured again**: `lethenon export` and the chain database are those
  of 0.7.0 (`git diff --stat RELEASE-0.7.0 -- src/main/java/io/github/astrapi69/lethenon/ChainDatabase.java
  src/main/java/io/github/astrapi69/lethenon/ChainExport.java
  src/main/java/io/github/astrapi69/lethenon/cli/ExportCommand.java` is empty), so 0.7.0's round trip
  stands for it.

ADDED:

- the wallet as bytes (#258): `WalletFile.toBytes(Wallet, char[])` seals a wallet to the bytes of a
  wallet file, `WalletFile.read(byte[], char[])` opens them, with the same format and the same checks as
  the path API, which is now written in terms of them. A program that keeps a wallet elsewhere - the
  vault of mystic-crypt-ui keeps it as an attachment - needs no temporary file
- `SeedPhrase.isKnownWord(String)`: whether a word is in the BIP-39 English list, read as `parse` reads
  it. The backup check of mystic-crypt-ui names a misspelled word with its position from it, instead of
  reading the text of an exception

FIXED:

- guava 33.7.2 instead of 33.7.1 on the runtime classpath (#262, GHSA-xxph-c9ww-hj94): mystic-crypt 13.7
  to 13.9, crypt-data 13.0 to 13.2 and crypt-api 10.1 to 10.3, the releases that carry the fixed guava.
  lethenon deserializes no Java objects, so the advisory's path is not one this code takes; the jar
  shipped with the distribution all the same
- a node binds its port with SO_REUSEADDR, set rather than left to the platform (#247): the side of a
  TCP connection that closes first keeps it in TIME_WAIT for a minute, and a seed node restarted on its
  fixed port meets exactly that. Java sets the option on Linux by default, but `ServerSocket` leaves the
  initial value undefined. `ListenAgainTest` binds a port whose last connection is in TIME_WAIT, read
  from `/proc/net`; with the option off it fails with "Address already in use"
- `RedialTest` no longer fails rarely with "Address already in use" (#247), as it did in the publish
  run of `RELEASE-0.7.0`. Both of its tests let a port go and bound it again while the node under test
  dialled it, and a connection could be given that port as its local port meanwhile, which SO_REUSEADDR
  does not help against. The disconnect test now keeps its peer listening and drops only the
  connection; the test of an unreachable peer holds the port with a bound socket that does not listen.
  Measured over 1000 runs of each test: 0 failures; a socket without SO_REUSEADDR took a released port
  in 1000 of 1000 tries and a held one in none

CHANGED:

- an upload to the Central Portal leaves only from CI, a release only from its `RELEASE-*` tag (#254),
  and an upload refuses a signing key that is configured by halves (#256): a Central Portal task of a
  local build stops with a message instead of uploading. Publishing to the local Maven repository is
  unchanged
- CI submits the Gradle dependency graph of the runtime classpath to GitHub (#252), so Dependabot reads
  what the distribution ships; the guava alert of #262 came from it
- `docs/testnet.md` points at the published 0.7.0: its section 1 ran word for word against
  `RELEASE-0.7.0`. The crash gate of #202 ran on ARM64 against the published 0.7.0 as against 0.6.0 and
  0.6.1, 0 broken (`docs/measurements/0006-chain-database/README.md`)

KNOWN AND NOT FIXED:

- `node --mine` computes on one thread (#201)
- rarely, `OnionConnectTimeTest` fails after 10 s, and the run then hangs for most of an hour (#212)
- `PowerCutTest` failed once in CI without saying which assertion (#237)
- a node or command that migrates a chain file of 0.5.0 prints no line about it (#219)
- `ChainFile` cannot tell a caller beforehand whether reading a file would migrate it (#222)
- every process that is killed leaves a 1.1 MB copy of sqlite-jdbc's native library in
  `java.io.tmpdir` (#241)
- a host that loads lethenon in a class loader of its own finds no SQLite driver (#223)

Version 0.7.0
-------------

**0.7.0 brings a way back to 0.5.0** (#224): `lethenon export` writes the chain database as a chain
file of 0.5.0, so a chain that 0.6.x migrated can be read by 0.5.0 again. Nothing changes in what is
written: 0.6.1 and 0.7.0 read each other's chains, wallets and blocks, and talk to each other. Also in
this release: a chain file of 0.5.0 whose blocks do not fit together is refused before the migration
(#216), a security policy (#228), and crash tests that no longer raise a false alarm (#240).

SECURITY:

- **0.6.1 already closed the hole; 0.7.0 keeps the corrected libraries.** 0.6.0 and 0.5.0 ship
  jackson-databind and jackson-core 2.16.0-rc1 and commons-beanutils 1.9.4 in their command line
  distribution, versions with published vulnerabilities (#231). 0.6.1, released on 2026-10-21, replaced
  them with jackson 2.22.4 and commons-beanutils 1.11.0; its entry lists the advisories. 0.7.0 ships
  the same corrected versions, and `RuntimeDependenciesTest` fails a build whose runtime class path
  would carry lower ones. Whoever still runs 0.6.0 or 0.5.0 moves to 0.6.1 or to this release.
  Measured on the release's archives (`tar tzf`, `unzip -l`): `lib/` holds `jackson-databind-2.22.4.jar`,
  `jackson-core-2.22.4.jar`, `jackson-annotations-2.22.jar`, `commons-beanutils-1.11.0.jar` and
  `mystic-crypt-13.7.jar`.

FORMAT:

- **Nothing changes in what is written.** The chain database (ADR 0006), the wallet file, the block
  encoding, HELLO and the peer list are those of 0.6.1.
- **Measured on the release, against the published 0.6.1, in both directions**
  (`docs/launch/compatibility-0.7.0/`):
  - 0.6.1 is the tar.gz of the GitHub release, its `.sha256` and its signature by the release key's
    signing subkey checked; this one was built from the release commit with the full gate
    (`./gradlew clean build`: 89 classes, 849 tests, 0 failures).
  - Each version wrote a test chain of four blocks: an Ed25519 transfer of 12.5 LETH, 20 LETH to a
    published address and its sweep, and 100 LETH to the holder's ML-DSA-65 account with 5 LETH from
    it. Both compute the recipient's 17.5 LETH and the address owner's 20 LETH.
  - **Each version on a chain the other wrote:** the same balances and the same supply, and reading
    leaves the file as it was. A transfer of 7 LETH left waiting by one version is mined by the other,
    and the first reads the block back: the recipient holds 24.5 LETH after 5 blocks.
  - **Wallets in both directions:** each version computes the balances of the other's wallets.
  - **The network**, in a namespace of its own (`unshare -rn`, loopback only): `sync` from a node of
    the other version takes the whole chain, and it replays to the same blocks, transfers and supply,
    in both directions. A miner of one version with a node of the other as its peer: the peer took
    every block, 210 from a miner of 0.7.0 and 206 from a miner of 0.6.1.
  - 63 lines in `results.tsv`, none a mismatch. Commands: `bash docs/launch/compatibility-0.7.0/build.sh
    <release commit>`, then `bash docs/launch/compatibility-0.7.0/measure.sh`.
- **The way back, measured on the release as a round trip** (`roundtrip.sh` in the same directory): a
  chain database of the published 0.6.1, exported by 0.7.0 into a chain file of 0.5.0, read by the
  published 0.5.0, migrated by 0.7.0 into a database again, and read by 0.6.1 once more. 0.5.0 is the
  tar.gz of its GitHub release, checked as 0.6.1 is. 82 lines in `results-roundtrip.tsv`, 0 failures:

  | chain | blocks / transfers / waiting | export byte for byte | 0.5.0 reads it | second database row for row | balances, nonces, supply in 4 stages | pool |
  |---|---|---|---|---|---|---|
  | the test network's chain, copied from the running home node of 0.6.1 | 1954 / 0 / 0, 4 accounts | yes | exit 0, file unchanged | yes | the same | empty in every stage |
  | the test network's chain as 0.5.0 wrote it (733 blocks), migrated by 0.6.1 | 733 / 0 / 0, 4 accounts | yes, and the file 0.5.0 wrote | exit 0, file unchanged | yes | the same, and as 0.5.0 on its own file | empty |
  | written by 0.6.1: Ed25519, ML-DSA-65, a published address and its sweep | 4 / 5 / 0, 7 accounts | yes | exit 0, file unchanged | yes | the same | empty |
  | the same with three transfers waiting | 4 / 5 / 3, 7 accounts | yes, `.pending` too | exit 0, both files unchanged | yes | the same | all 3 in every stage, `.pending.legacy` byte for byte |

  "Byte for byte" is against what the published 0.5.0's own chain writer writes for the same blocks
  and waiting transfers, read out of the first database. The four stages are 0.6.1 on the first
  database, 0.5.0 on the export, and 0.7.0 and 0.6.1 on the second database. The export changed
  nothing in the first database. Command: `bash docs/launch/compatibility-0.7.0/roundtrip.sh
  [<a running chain database of 0.6.1> [<a chain file 0.5.0 wrote>]]`.
- **The crash gate**, a thousand runs per test
  (`./gradlew test --tests '*ChainCrashTest' --tests '*PowerCutTest' -PcrashRuns=1000`), with the
  harness of #240:

  | test | Linux x86_64 | ARM64 |
  |---|---|---|
  | kill -9 while blocks are written | 1000 runs, 986 inside a write, 0 broken | 1000 runs, 975 inside a write, 0 broken |
  | kill -9 while a fork is rolled back | 1000 runs, 991 inside a write, 0 broken | 1000 runs, 987 inside a write, 0 broken |
  | power cut while blocks are written | 5000 disks, 4930 inside a write, 0 broken | 5000 disks, 4910 inside a write, 0 broken |
  | power cut while a fork is rolled back | 5000 disks, 4960 inside a write, 0 broken | 5000 disks, 4945 inside a write, 0 broken |

  No run had its output cut short. x86_64 ran alone, with `java.io.tmpdir` on a disk, on `b609085`,
  whose code is the release's (`git diff --stat b609085 <release commit> -- src build.gradle
  settings.gradle gradle` is empty). ARM64 ran on the release commit on a GitHub-hosted
  `ubuntu-24.04-arm` runner (aarch64, 4 cores, `CPU part 0xd49`, Temurin 25.0.4.1), and the whole build
  on the same machine: 89 classes, 849 tests, 0 failures.

ADDED:

- a way back to 0.5.0 (#224): `lethenon export --chain <database> --to <file>` writes the chain as it is
  now as a chain file of 0.5.0, and its waiting transfers as `<file>.pending`. The `.legacy` copy the
  migration leaves is the chain only as it was then. The export needs no wallet and overwrites nothing.
  It refuses a chain file of 0.5.0 given by mistake and leaves it as it is, where reading it would have
  migrated it. It reads back what it wrote and compares it block by block and transfer by transfer,
  as the migration does, and removes what it wrote when that differs. Tested as the round trip that
  was the condition for mystic-crypt-ui 8.10, against two chain files the published 0.5.0 wrote:
  the test network's chain as 0.5.0 left it (733 blocks), and a chain with ML-DSA-65, a published
  address and three transfers waiting. Each is migrated, exported, and migrated again:
  - the file exported is the one 0.5.0 wrote, byte for byte, pending file included;
  - the second database holds the first one's blocks and waiting transfers;
  - every account the chain names has the same balance and next nonce, and the supply is the same,
    in all four stages.

  The reading of the pending file of 0.5.0 moved into one class that the migration and the export
  share.
- a security policy (#228): `SECURITY.md` says which versions get fixes and how to report a
  vulnerability privately, through GitHub's private vulnerability reporting

FIXED:

- the crash tests no longer call a whole chain broken (#240). They killed the writer with
  `Process.destroyForcibly()`, which in JDK 25 also closes its output, so the writer's last lines
  could be lost under load and the test compared the database with a step the writer had already
  left behind; the databases of every such run were whole. The kill now goes through the process
  handle, and a run whose output was cut short fails the test instead of being judged. The writers
  unpack sqlite-jdbc's native library into the test's temporary directory instead of leaving a copy
  in `java.io.tmpdir` for every kill. Measured after the change with `-PcrashRuns=3000`: 3,000 kills
  while growing and 3,000 while rolling back, 15,000 disks of each power cut test, 0 runs with the
  output cut short, 0 broken, and no copy of the library left in `java.io.tmpdir`

- as in 0.6.1, the command line distribution no longer ships jackson 2.16.0-rc1 and commons-beanutils
  1.9.4, which Dependabot flags (#231). Neither is used here: mystic-crypt brings them through randomizer and
  jobj-copy, and through file-worker and jobj-compare. Those libraries moved, and lethenon depends on
  mystic-crypt 13.7 now, which brings jackson 2.22.4 and commons-beanutils 1.11.0 (randomizer 10.6 and
  jobj-copy 4.3, file-worker 19.1 and jobj-compare 12); the dependency constraint that raised them in
  the meantime is gone, and `RuntimeDependenciesTest` holds the floor

- a chain file of 0.5.0 whose blocks do not fit together is refused before the migration (#216): as
  `ChainRejected`, naming the person's file and the block, "block 3 names ... as the previous hash, and
  the block before it hashes to ...", and saying that the file is left as it was and was not migrated.
  0.6.0 copied it first, refused the copy as an `IOException` naming `<chain>.migrating`, and left that
  copy behind. Whether the chain follows the consensus rules is still the replay's question, after the
  migration, as on every read

CHANGED:

- `docs/testnet.md` points at the published 0.6.1, the release that replaces 0.6.0 (#231): its section
  1 ran word for word against `RELEASE-0.6.1`. The crash gate of #202 ran on ARM64 against the
  published 0.6.1 as it did against 0.6.0, 0 broken
  (`docs/measurements/0006-chain-database/README.md`)
- `docs/testnet.md` points at the published 0.6.0: its section 1 ran word for word against the GitHub
  release `RELEASE-0.6.0`, and a short section says what happens to a chain file of 0.5.0 on the first
  start of 0.6.0, that 0.5.0 cannot read the chain after that, and how to keep a way back
- the crash gate of #202 ran on ARM64 against the published 0.6.0 itself, not a build: the test
  classes compiled at `RELEASE-0.6.0`, the classes under test from the signed distribution on the
  GitHub release. A thousand runs per test, 0 broken (`docs/measurements/0006-chain-database/README.md`).
  The note in the Raspberry Pi section of `docs/testnet.md` that this was being checked is gone, and
  the section names the result

KNOWN AND NOT FIXED:

- `node --mine` computes on one thread (#201)
- rarely, `OnionConnectTimeTest` fails after 10 s, and the run then hangs for most of an hour; a wait
  that runs out now names the wall clock and every thread, not reproduced since (#212)
- `PowerCutTest` failed once in CI without saying which assertion (#237); a failed test now says why,
  and a run whose output was cut short, the false alarm of #240, now names itself
- a node or command that migrates a chain file of 0.5.0 prints no line about it (#219)
- every process that is killed leaves a 1.1 MB copy of sqlite-jdbc's native library in
  `java.io.tmpdir` (#241)
- a host that loads lethenon in a class loader of its own finds no SQLite driver (#223)

Version 0.6.1
-------------

SECURITY:

- **Replace 0.6.0 and 0.5.0 with this release.** The command line distribution of both, the first two
  releases that carried one, ships in `lib/` versions with published vulnerabilities (#231):
  jackson-databind and jackson-core 2.16.0-rc1, a release candidate, and commons-beanutils 1.9.4. For
  these the GitHub Advisory Database and OSV list, as of 2026-10-21:
  - jackson-databind 2.16.0-rc1: twelve, among them CVE-2026-91777, CVE-2026-91776 and CVE-2026-68497
    (high);
  - jackson-core 2.16.0-rc1: CVE-2026-89425 and CVE-2026-68494 (high), CVE-2026-18401;
  - commons-beanutils 1.9.4: CVE-2025-48734 (high).

  lethenon does not call either library itself. They come with mystic-crypt, through randomizer and
  jobj-copy, and through file-worker and jobj-compare, and they are on the class path of every node and
  every command; whether a path through lethenon reaches the vulnerable code was not examined. 0.6.1 is
  0.6.0 with this alone changed: it depends on mystic-crypt 13.7 and ships jackson 2.22.4 and
  commons-beanutils 1.11.0, for which neither database lists an advisory. Measured on the published
  archives (their `.sha256` checked, and the signatures of 0.6.0's): `lethenon-0.6.0.zip`,
  `lethenon-0.6.0.tar.gz` and `lethenon-0.5.0.tar.gz` all carry the three versions above.

FORMAT:

- **Nothing changes in what is written.** No source file of lethenon changed since 0.6.0
  (`git diff --stat RELEASE-0.6.0 RELEASE-0.6.1 -- src/main` is empty); the chain database, the wallet
  file, the block encoding, HELLO and the peer list are those of 0.6.0.
- **Measured on the release, against the published 0.6.0, in both directions.** 0.6.0 is the tar.gz of
  the GitHub release, its `.sha256` checked and its signature a valid one by the signing subkey; 0.6.1
  was built from the release commit with the full gate.
  - Each version wrote a test chain of four blocks: an Ed25519 transfer of 12.5 LETH, 20 LETH to a
    published address and its sweep, and 100 LETH to the holder's ML-DSA-65 account with 5 LETH from
    it. Each reads the other's chain to the same 17.5 LETH and 20 LETH and the same supply, and leaves
    the file unchanged by reading.
  - Each mines a transfer the other left waiting, into block 4, and the other reads the recipient's
    24.5 LETH back from it. Each reads the other's wallets.
  - In a network namespace of its own (`unshare -rn`): `sync` from a node of the other version takes
    the whole chain in both directions, and replays to the same blocks, transfers and supply. A node of
    one version, peer of a miner of the other, took every block the miner mined: 207 blocks from a
    miner of 0.6.1, 210 from a miner of 0.6.0.
  - 63 lines in `results.tsv`, none a mismatch. The scripts and their output are in the release pull
    request.
- **The consumer**, mystic-crypt-ui's develop with lethenon 0.6.1 from the release commit
  (`make bump-check`): its unit suite and all 14 internal plugins green, the lethenon plugin among them
  with 28 classes and 244 tests.
- **The full gate** on the release commit (`./gradlew clean build`): 85 classes, 835 tests, 0 failures.
  The archive's `lib/` holds `jackson-databind-2.22.4.jar`, `jackson-core-2.22.4.jar`,
  `jackson-annotations-2.22.jar`, `commons-beanutils-1.11.0.jar` and `mystic-crypt-13.7.jar`.
- **The crash gate**, a thousand runs per test on the release commit
  (`./gradlew test --tests '*ChainCrashTest' --tests '*PowerCutTest' -PcrashRuns=1000`):

  | test | Linux x86_64 | ARM64 |
  |---|---|---|
  | kill -9 while blocks are written | 1000 runs, 984 inside a write, 0 broken | 1000 runs, 972 inside a write, 0 broken |
  | kill -9 while a fork is rolled back | 1000 runs, 990 inside a write, 0 broken | 1000 runs, 977 inside a write, 0 broken |
  | power cut while blocks are written | 5000 disks, 4940 inside a write, 0 broken | 5000 disks, 4925 inside a write, 0 broken |
  | power cut while a fork is rolled back | 5000 disks, 4960 inside a write, 0 broken | 5000 disks, 4940 inside a write, 0 broken |

  x86_64 ran alone, with `java.io.tmpdir` on a disk with room: the harness of these tests can call a
  whole chain broken when a run under heavy load loses the writer's last lines (#240), and it leaves one
  copy of sqlite-jdbc's native library per killed writer behind (#241). ARM64 ran on a GitHub-hosted
  `ubuntu-24.04-arm` runner (aarch64, 4 cores, `CPU part 0xd49`, Temurin 25.0.4.1), as for 0.6.0, and the
  whole build on the same machine: 85 classes, 835 tests, 0 failures.

CHANGED:

- mystic-crypt 13.5 -> 13.7 (#231): through randomizer 10.6 and jobj-copy 4.3, and file-worker 19.1 and
  jobj-compare 12, it now brings jackson 2.22.4 and commons-beanutils 1.11.0.
  `RuntimeDependenciesTest` fails when the archive would ship a version below those.

Version 0.6.0
-------------

**0.6.0 keeps the chain in an SQLite database** (#202, ADR 0006). Every change is one transaction,
synced to the disk, and every read is verified. A node or command of 0.6.0 migrates a chain file of
0.5.0 or earlier the first time it uses it, and keeps the old file beside it as `<chain>.legacy`.
**After that, 0.5.0 cannot read the chain any more**; it says "this build reads block encoding version
2 and the bytes carry version 83". The wallet file, the block encoding and the network protocol do not
change: nodes of 0.5.0 and 0.6.0 sync and mine with each other. Also in this release: a seed node no
longer dials itself again and again (#205), and `--version` prints the build's version (#193).

FORMAT:

- **The chain file is an SQLite database** (#202, [ADR 0006](docs/adr/0006-chain-database.md)). A new
  block, a rollback over a fork of any depth, and the transfers waiting beside them are written in one
  transaction, synced to the disk (`journal_mode=WAL`, `synchronous=FULL`, `fullfsync=ON`). Nothing
  about the chain's bytes changes: every block is stored in its canonical encoding, under its hash.
- **Every read verifies.** SQLite's integrity check, heights from zero without a gap, every stored hash
  against its block, every block against the one below; a node then replays the chain as before. A
  database that fails is refused with what failed and where, and left as it is.
- **A chain file of 0.5.0 or earlier is migrated on first use**: copied into a new database in one
  transaction, compared block by block and transfer by transfer, and only then put in place. The old
  file stays beside it as `<chain>.legacy`, and `<chain>.pending` as `<chain>.pending.legacy`. A chain
  written by 0.6.0 cannot be read by 0.5.0; the `.legacy` copy can, as it was when it was migrated.
  0.5.0 says only "this build reads block encoding version 2 and the bytes carry version 83" (83 is
  the `S` of the SQLite header) and leaves the database unchanged. Measured on a chain synced from seed
  node 1: 625 blocks migrated and compared block by block, identical. The crash gate, a thousand runs
  per test, passed on Linux x86_64 and on ARM64 (aarch64), 0 broken in either
  (`docs/measurements/0006-chain-database/README.md`)
- **Measured** (`docs/measurements/0006-chain-database/`): `kill -9` at random moments of a block
  write and of a rollback, and a simulated power cut at the same moments, leave the change whole or
  not at all in every run: 1,000 runs of each `kill -9` test and 5,000 disks of each power-cut test, 0
  broken (`-PcrashRuns=1000`, Linux x86_64); the counter-runs without the transaction, and without
  the sync, fail. The
  same 300 blocks wrote 99,623,517 bytes with no sync in 0.5.0 and write 7,411,060 bytes with 1,207
  syncs now. A 301-block chain with 2,990 transfers migrated block for block identical.
- **Measured on the release, against 0.5.0, in both directions.**
  - The command line of 0.5.0 was built from its tag, with its lethenon jar replaced by the one on
    Maven Central and checked against Central's `.sha1` (`6cf3809bf240...`). This one was built from
    the release commit with the full gate (`./gradlew clean build`: 84 classes, 831 tests, 0 failures).
  - Each version wrote a test chain of four blocks: an Ed25519 transfer of 12.5 LETH, 20 LETH to a
    published address and its sweep, and 100 LETH to the holder's ML-DSA-65 account with 5 LETH from
    it. Both compute the recipient's 17.5 LETH and the address owner's 20 LETH on their own chains.
  - **0.6.0 on a chain of 0.5.0**, with a transfer of 7 LETH still waiting in 0.5.0's pool:
    - The first `balance` migrates it: the same 17.5 and 20 LETH, now in an SQLite database.
    - `.legacy` and `.pending.legacy` are byte for byte the 0.5.0 files, and 0.5.0 reads the `.legacy`
      copy (17.5 LETH).
    - The next `mine` of 0.6.0 takes the waiting transfer into block 4, and the recipient holds 7 LETH.
  - **0.5.0 on a chain of 0.6.0:** `balance` and `mine` exit 1 with the message above, and the file
    does not change.
  - **Wallets in both directions:** 0.6.0 computes the balances of 0.5.0's wallets, and 0.5.0 opens a
    wallet of 0.6.0.
  - **The test network's chain** of 0.5.0, 681 blocks, migrates and replays, and its `.legacy` copy is
    the old file.
  - **The network**, in a namespace of its own (`unshare -rn`, loopback only):
    - `sync` from a node of the other version takes the whole chain, and each version replays its
      file to the same blocks, transfers and supply, in both directions.
    - A miner of one version with a node of the other as its peer: the peer took every block, 214
      blocks in each direction.
  - Commands: `bash docs/launch/compatibility-0.6.0/build.sh <release commit>`, then
    `bash docs/launch/compatibility-0.6.0/measure.sh [<copy of a lethenon-test-2 chain of 0.5.0>]`,
    which writes one line per command to `results.tsv`.

ADDED:

- `sqlite-jdbc` 3.53.4.0 (Apache-2.0, with SQLite in the public domain) as a runtime dependency, the
  first that is not of this family; `NOTICE` carries its notices and ships in the distribution with
  `LICENSE`. The start scripts pass `--enable-native-access=ALL-UNNAMED`, which JDK 25 asks for before
  a library loads native code.

CHANGED:

- `docs/testnet.md` points at the published 0.5.0: its download and check, section 1, ran word for
  word against the GitHub release `RELEASE-0.5.0`, logged out, in an empty directory and keyring, and
  the page says so. To build it yourself, it names the release tag to check out. It also says that gpg
  answers in the system's language, "Korrekte Signatur" on a German system, and that the fingerprints
  are what count
- `docs/testnet.md` has a section 6, a test chain of your own: started by `mine --testnet` one block
  at a time, or by `node --mine --no-default-peers` on an empty file, which mines its own genesis
  block instead of taking the test network's from a seed node. Both ran word for word, and a second
  node joined such a chain with `--peer` and `--no-default-peers`

FIXED:

- a seed node started without `--peer` no longer dials itself again and again (#205). Since 0.5.0 a
  node given no peer dials the test network's seed nodes, and a seed node is one of them: its
  handshake recognised itself and said so, but a configured peer was dialled again after its pause,
  so the refusals counted "is this node itself" without end (measured on seed node 1: ten in the first
  minute). A configured peer that turns out to be the node itself now leaves the redials, as an
  address learnt from a peer already left discovery. Measured in `RedialTest`: one attempt, seen from
  both ends of its connection, over five rounds of the pauses; with the change undone, the count grows
- `lethenon --version` prints the version of the build, `lethenon 0.6.0`, instead of `lethenon 0.1`
  whatever the build was (#193). The build writes `projectVersion` into a resource beside the command
  line, which picocli's version provider reads. Measured in `LethenonCliTest`, red before the change
  with `expected: <lethenon 0.6.0-SNAPSHOT> but was: <lethenon 0.1>`, and on the installed
  distribution: `lethenon 0.6.0-SNAPSHOT`, and `lethenon 0.6.0` with `-PprojectVersion=0.6.0`

KNOWN AND NOT FIXED:

- `node --mine` computes on one thread (#201)
- rarely, `OnionConnectTimeTest` fails after 10 s, and the run then hangs for most of an hour; not
  reproduced (#212)
- a chain file of 0.5.0 whose blocks do not fit together is refused at the migration with an
  `IOException` that names `<chain>.migrating` rather than the file, and leaves that `.migrating`
  database behind; the file itself stays unchanged. Callers that caught `ChainRejected` for such a
  chain see an `IOException` instead (#216)

Version 0.5.0
-------------

**0.5.0 is the release somebody else can run.** The command line comes as a download on the GitHub
release, signed by the signing subkey and with its checksums (#196). The test network's seed nodes are
in the code, so a node finds the network without being given an address (#197). `docs/testnet.md` takes
a newcomer from the download to a running node, with a section for the Raspberry Pi 4 and 5, and has
been run through once on ARM64 (#198). Three fixes in the network come with it:
- a configured peer is dialled again (#128);
- discovery keeps an address that only this node's own limit refused (#126);
- no node learns or passes on a loopback or private address (#194).

A running node prints a status line (#149). The main chain still starts only with 1.0.0 (ADR 0005).

FORMAT:

- **No format changes.** The chain encoding, the wallet file, `HELLO` and the peer list are the code of
  0.4.0, and both speak protocol version 3. What 0.5.0 writes, 0.4.0 reads, and the other way round.
- **Measured on the release, in both directions, on chains carrying real transfers.**
  - The command line of 0.4.0 was built from its tag, with its lethenon jar replaced by the one on
    Maven Central and checked against Central's `.sha1` (`7e5a6139c349...`). This one was built from
    the release commit with the full gate (`./gradlew clean build`: 82 classes, 808 tests, 0
    failures).
  - Each version wrote a test chain of four blocks: an Ed25519 transfer of 12.5 LETH, 20 LETH to a
    published address and its sweep, and 100 LETH to the holder's ML-DSA-65 account with 5 LETH from
    it. Both versions compute the recipient's 17.5 LETH and the address owner's 20 LETH on both chains,
    each with the other version's wallets.
  - Reading leaves the files unchanged. Each version then signed a transfer from the other version's
    wallet onto a copy of the other's chain and mined block 4, and the writer replayed the result: 5
    blocks, 6 transfers, the new 7 LETH where they were sent.
  - 0.4.0 replays the test network's chain, which 0.5.0 development builds wrote since 2026-10-15:
    424 blocks, the same result as 0.5.0.
  - In a network namespace of their own (`unshare -rn`, loopback only), `sync` from a node of the
    other version takes the whole chain into a file that is byte for byte the served one, in both
    directions. A miner of one version with a node of the other as its peer: the peer took every
    block, 216 blocks from a 0.5.0 miner into 0.4.0, 211 from a 0.4.0 miner into 0.5.0.
- Commands: `bash docs/launch/compatibility-0.5.0/build.sh <release commit>`, then
  `bash docs/launch/compatibility-0.5.0/measure.sh [<copy of a lethenon-test-2 chain>]`, which writes
  one line per command to `results.tsv`.
- **A behaviour that changed:** `node --mine` on an empty chain file with peers, given or default, takes
  the genesis block from a peer instead of mining a new one (#197). A test chain of one's own is
  started with `--no-default-peers --mine`, or with `mine --testnet`.

CHANGED:

- `docs/launch/infrastructure.md`, section 6: after every change to the SSH configuration, the values
  in effect are read with `sshd -T`, not only checked with `sshd -t` (#191). On the first seed node
  a hardening drop-in was valid and reloaded and still not read, because the provider's image has no
  `Include` line for `sshd_config.d`

- `docs/launch/infrastructure.md` says where the seed nodes stand (#188): three at three providers in
  three countries under three legal orders - 1984 Hosting in Iceland, the maintainer's favourite,
  Exoscale in Switzerland and TransIP in the Netherlands - plus the maintainer's node at home,
  reachable only through Tor. A table of providers in Iceland, Switzerland, the Netherlands, Finland
  and Germany gives for each the legal order, what its own terms say about a node that mines nothing,
  about mining and about Tor, and the price of the smallest plan that fits the measured minimum, each
  quoted from the provider's pages of 2026-10-13. Left out, by name and with the quote, are providers
  that advertise ignoring or evading lawful orders, anonymous customers without an identity check,
  "offshore" as protection from the law, or immunity to takedown requests; data minimisation alone
  is no reason. 1984 Hosting's support, asked in writing before an order, answered that a VPS has no
  restriction beyond spam, its terms and Icelandic law, that an onion service is "fine by us", that a
  billing address outside Iceland pays no VAT, that IPv4 is included and that it can be paid monthly

- the documents say what lethenon hides and what it does not, wherever they speak of privacy or
  surveillance (#167). The README's opening, the specification's first section and the messaging
  guide now name what lethenon refuses - no balance asked of anybody, a hidden recipient for a
  payment to a published address, Tor on the test network - next to what it shows: the sender and
  the amount of every transfer, the recipient of a transfer to an account and of a block's reward.
  Sentences that implied more were rephrased: "the chain is private", "the opposite of a permanent
  record", "unlinkability" as a milestone without saying whose, and "harvest now, decrypt later",
  which a signature does not answer. The number 1984 is explained: George Orwell's novel
  *Nineteen Eighty-Four*, why the supply is 1,984 times a million, why the reward is a millionth of
  the pool, and why the derivation path `m/1984'` never changes (specification, section 2). The
  messaging guide also says how lethenon and its maintainer's books may refer to each other

ADDED:

- `docs/testnet.md`, "Join the testnet" (#198), linked from the README: requirements and Java 25,
  downloading the distribution and checking its signature and checksum, the first start with an empty
  chain file, which takes the chain from the seed nodes in the code (#197), optionally Tor and mining
  with a test wallet, a systemd service as on seed node 1, and a section for the Raspberry Pi 4 and 5
  with a 64-bit operating system and an SSD instead of the SD card for a node that runs all the time.
  Run through once on a GitHub ARM64 runner in Debian 13 with the page's commands, every step green;
  the page says what that covered and that it was not run on a Raspberry Pi itself
- the test network's seed nodes are in the code (#197). A node started without `--peer` dials them:
  seed node 1's IP address, or with `--proxy` its onion address, so that a node behind Tor stays
  inside Tor. `TestNetworkSeeds` names them with the genesis hash of the chain they serve, and a node
  dials them only for an empty chain file or for that chain; a node on a test chain of its own does
  not. `--no-default-peers` turns them off. With peers, given or default, `node --mine` on an empty
  chain file takes the genesis from a peer instead of mining a new one, so that a newcomer joins the
  test network rather than starting a chain the seed would refuse; a test chain of one's own is
  started with `--no-default-peers --mine`. The start line says where the peers came from. Measured
  in `TestNetworkSeedsTest`, `DefaultPeersTest` and `TestNetworkSeedsOnTheCommandLineTest`, which
  reach a seed only through the test SOCKS5 server; a watcher on `ss` saw no connection to the real
  seed during the whole suite
- the command line distribution is a release artifact (#196). `./gradlew releaseDistribution` builds
  what `installDist` builds as `lethenon-X.Y.Z.zip` and, compressed now, `lethenon-X.Y.Z.tar.gz`. Next
  to each it writes a SHA-256 and a SHA-512 file in the format `sha256sum -c` reads, the family's
  convention, and an ASCII-armoured signature by the key that signs the Maven publication, which in CI
  is the signing subkey. A release version without a signing key is refused before anything is built;
  a plain `./gradlew build` signs nothing. The new workflow `distribution.yml` runs it on a
  `RELEASE-*` tag. It verifies every signature against the key fetched by its fingerprint from a
  keyserver, and every checksum, and attaches the eight files to the tag's GitHub release, created as
  a draft when there is none yet. Run by hand, it is the rehearsal and keeps the files as a workflow
  artifact. Measured locally without a key: the four checksum files pass `sha256sum -c` and
  `sha512sum -c`, and `-PprojectVersion=0.5.0` ends with "Refusing to build the release distribution
  of 0.5.0 unsigned"
- a running node prints a status line, once a minute by default (#149): its height, the hash of its
  tip, the connected peers with the outgoing and incoming connections it holds, the anonymity
  zone's peers where there is a zone, the waiting transfers, the blocks it mined, and how many
  connections were refused since the last line. A seed node runs for months without stopping, and
  until now said how it stood only in its stop line. The refusals are counted, not listed: a remote
  address is personal data, and a line repeated every minute would leave the journal's retention to
  decide how long it is kept; the stop report still names them, once. `--status-every <seconds>`
  sets the interval, 0 turns the line off. `Node.outgoingConnections()` and
  `Node.incomingConnections()` give the two counts to a library caller. Measured in
  `NodeStatusLineTest`, with a timeout, because a wait that comes out as 0 milliseconds would let a
  node's `--for` run forever

FIXED:

- a node neither learns nor passes on loopback and private addresses, whatever its configuration
  (#194), after Monero's `sanitize_peerlist` and `is_host_allowed`. A seed node whose onion service
  forwards to its ordinary port sees every connection through Tor arrive from 127.0.0.1; it confirmed
  `127.0.0.1:<port>` as the peer's address and passed it on in answer to `GET_PEERS`. The node behind
  Tor dialled its own address back through Tor, and every other node that asked would have dialled a
  port on its own machine. The address book now refuses, whether heard of or confirmed, IP literals
  in the loopback, unspecified, private (10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, fc00::/7) and
  link-local ranges, and the name `localhost`. A host name is never looked up, because the lookup
  would leave the node outside Tor. A peer given with `--peer` is still dialled. Unlike Monero's
  `--allow-local-ip` there is no option: only the tests, which run several nodes on 127.0.0.1, keep
  local addresses, through a package-private switch. Measured in `LocalAddressesTest` and
  `PeerExchangeTest`; with the filter switched off, the 21 local cases and the two node tests fail
  and the 16 reachable ones pass
- the README called proof of pun "CPU-friendly on purpose" and gave it Monero's reasoning for RandomX,
  "designed to make the use of mining-specific hardware unfeasible" (#186). Proof of pun is SHA-256
  proof of work with the pun and a counter in place of a nonce; SHA-256 is not memory-hard and resists
  neither GPUs nor mining-specific hardware, which RandomX does by design. The comparison is gone, and
  the row says what the work function is. The same sentence said the "memo hash" had to carry a prefix;
  it is the hash of the whole block, with a number of leading zero bits, as the specification says
- a node keeps the most recent 100 refusals instead of every one (#183). The list grew with every
  refused connection, without a bound, and kept every refused remote address - personal data - for
  the node's whole run; a seed node runs for months. A running count is kept beside it,
  `Node.refusalCount()`, which the status line of #149 now counts with, so that it does not stop
  counting at the hundredth refusal. `Node.refusals()` returns the kept ones, oldest first, and the
  stop report adds how many earlier ones were not kept. Measured in `RefusalsTest`
- the library no longer names a command line option in its refusals (#135). An onion address
  reached without a proxy was refused with "give its SOCKS proxy with --proxy", which a caller of
  the library - mystic-crypt-ui's plugin, through `Sync.once`, `Handover.send` or
  `Bootstrap.genesisFrom` - has no option for. The library now says that the address is reached
  only through Tor's SOCKS proxy and the connection has none; `sync` and `node` refuse an onion
  `--peer` without a proxy themselves, before anything is dialled, and name their options:
  `--proxy`, and for `node` also `--tx-proxy`. A node used to start and then fail to dial such a
  peer; it now refuses to start. Measured in `ProxyTest` and `ProxyOnTheCommandLineTest`
- a configured peer is dialled again (#128). A peer given with `--peer` that could not be reached,
  or whose connection ended, used to be gone for the rest of the run; with `--no-discovery`, or in
  the anonymity zone before an onion address was learnt, that could be every peer a node had. It is
  now dialled again while it is not connected, clearnet and zone alike, as Monero keeps
  reconnecting to its configured peers: after 5 s, then after a pause that doubles with every
  failed attempt, up to 5 minutes. The first failure is recorded among the refusals, once, not on
  every attempt; a connection that ends after its handshake is dialled again after 5 s. The first
  round still dials in the order given, so a full limit refuses the same peers as before
- a node stopped with Ctrl-C or SIGTERM prints its stop line and its refusals, as a stop through
  `--for` does (#129). Both end the JVM through its shutdown sequence, which skipped the report: the
  stop line, which peers were reached and what waits, and why a peer was not connected. A shutdown
  hook now ends the node's wait and holds the JVM's exit, at most 5 s, until the report is printed;
  it is printed once, whichever stop comes first. Measured in `NodeShutdownTest`: a node in a JVM of
  its own, `Process.destroy()` (SIGTERM), then the stop line on standard output and the refusal of
  its unreachable `--peer` on standard error
- peer exchange keeps an address that this node did not dial only because it was full (#126). When
  its own limit was reached between the check for room and the dial - 12 outgoing connections, or
  the anonymity zone's maximum - the refusal was taken for a failure of the address, which was
  forgotten. The limit refusals now have a type of their own, `NoRoom`, a kind of `IOException`
  with the same message, and peer exchange keeps such an address in its book to dial when there is
  room; it records the refusal. An address that cannot be reached is still forgotten. Measured in
  `DiscoveryTest` (the address kept for both limits, forgotten when unreachable), `LimitsTest` and
  `AnonymityZoneTest` (each limit throws `NoRoom`)
- a configured peer keeps its pause when only this node was full (#177). An attempt this node
  refused for its own limit counted as a failed attempt of the peer, so its pause doubled, up to 5
  minutes, and after a slot freed up the next attempt could be minutes away. A `NoRoom` now leaves
  the pause as it was, and the peer is dialled again on the next round of the redial loop; the
  refusal is recorded once, saying "its pause unchanged". Real unreachability doubles the pause as
  before. Measured in `RedialTest`, where the pauses before each next attempt are read from the
  redial loop's own view: unreachable three times gives 100, 200 and 400 ms; unreachable twice,
  then full, then unreachable gives 100, 200, the next round, and 400 ms
- the wipes of a wallet's secret are asserted (#43). `WalletFile` overwrites the entropy and the
  content it holds while writing, and the content it decrypts while reading, but no test noticed
  when those wipes went: with the three `SecretBuffers.wipe` calls commented out, the whole suite
  stayed green. Four tests now hold the very buffers, through a package-visible seam, and assert
  that each held a secret when it was handed out and is zero-filled after the call returns: for
  writing, for reading both file layouts, and for content refused as not a wallet. The same
  counter-run now fails exactly those four


KNOWN AND NOT FIXED:

- `lethenon --version` prints "lethenon 0.1" (#193); the version is in the name of the archive and its
  `lib/lethenon-X.Y.Z.jar`
- the chain file is written anew, whole, after every block, without `fsync` (#202). A killed process
  leaves the old file or the new one, never half of one: in #202, 300 runs killed with SIGKILL or
  SIGTERM while writing all left a readable file. A power cut without `fsync` is not covered. The
  writes grow with the chain; `docs/testnet.md` advises an SSD for a node that runs all the time
- `node --mine` computes on one thread (#201)

Version 0.4.0
-------------

**0.4.0 cannot start a main chain.** It carries the main chain's rules - the identifier
`lethenon-2`, the declining reward with its tail, the burn account for every genesis reward - but
no genesis block for it: `mine` refuses to start one, and the replay refuses every chain under
`lethenon-2`, however its genesis block was mined (#161). The main chain starts with lethenon 1.0.0
(ADR 0005). Until then everything runs on the test chain `lethenon-test-2`, and every chain an
earlier version wrote is refused.

FORMAT:

- **One consensus break**: the emission with its tail (#133), the new chain identifiers (#137) and
  the burn account for every genesis reward (#148) are collected on the integration branch
  `consensus/lethenon-2` (#138) and released together.
- The emission (#133): every chain replays under a declining reward, so a chain of 0.3.0 would come
  out with other balances; it is refused by its identifier instead (below).
- Chain identifiers (#137): the main chain is `lethenon-2` and the test chain `lethenon-test-2`, the
  identifiers of the rules from 0.4.0 on. A chain under `lethenon-1` or `lethenon-test-1` - every
  chain an earlier version wrote - is refused by the replay, by mining and by a node, with the
  reason that it was started under the rules before 0.4.0 and the identifier that took its place:
  "block 0: chain 'lethenon-1' was started under the rules before lethenon 0.4.0; under the rules
  from 0.4.0 on the main chain is 'lethenon-2'". #137 decided "before the rules of 0.3.0", when the
  break was to carry only the identifiers; with the tail emission (#133) in the same break, a chain
  that 0.3.0 started is under old rules as well, so the reason says 0.4.0.
- **Compatibility with 0.1.0, 0.2.0 and 0.3.0, measured in both directions on chains with real
  transfers, on the release.** The command lines of 0.1.0, 0.2.0 and 0.3.0 were built from their
  release tags, each with its lethenon jar replaced by the one on Maven Central and checked against
  Central's `.sha1` (`b5037a632fc0...`, `64a6bfb94fae...`, `09f2b96a6884...`); this one from the
  release commit with the full gate (`./gradlew clean build`: 74 classes, 712 tests, 0 failures).
  Every chain a version writes with its own command line carries an Ed25519 transfer of 12.5 LETH, a
  payment of 20 LETH to a published address and its sweep, 100 LETH to the holder's ML-DSA-65
  account and a transfer of 5 LETH from it, in four blocks; the 0.4.0 test chain also a faucet
  payment of 1,000 LETH in a fifth. Every version computes the same balances on its own chains: the
  recipient 17.5 LETH, the address owner 20 LETH after the sweep, in all six chains.
  - The earlier versions on the chains of 0.4.0, a `lethenon-test-2` chain written with `mine
    --testnet` and a `lethenon-2` chain whose block 0 was mined with `Genesis.candidate`, as the start
    day will (block 0 only: 0.4.0 does not extend it either, below): `balance`, `mine` and `send`
    exit 1 in all 18 runs, and neither file changes. 0.1.0
    says "block 0 belongs to chain 'lethenon-2'" (or 'lethenon-test-2'); 0.2.0 and 0.3.0 add "which
    is neither 'lethenon-1' nor 'lethenon-test-1'". No earlier version computes a balance on a chain
    of 0.4.0, or appends to one.
  - 0.4.0 on the chains of the earlier versions, main chains of 0.1.0, 0.2.0 and 0.3.0 and test
    chains of 0.2.0 and 0.3.0 (0.1.0 has no test chain): `balance`, `mine` and `send` exit 1 in all
    15 runs, "block 0: chain 'lethenon-1' was started under the rules before lethenon 0.4.0; under
    the rules from 0.4.0 on the main chain is 'lethenon-2'" and the same for `lethenon-test-1`, and
    no file changes.
  - 0.4.0 on the `lethenon-2` chain from `Genesis.candidate`: `balance`, `mine` and `send` exit 1,
    "block 0: the main chain 'lethenon-2' starts only from the genesis block fixed in the code, and
    this build has none" (#161), and the file does not change.
  - `mine` without `--testnet` on a new file exits 1 with the message below and writes nothing.

  Commands: `bash docs/launch/compatibility-0.4.0/build.sh <release commit>`, then
  `bash docs/launch/compatibility-0.4.0/measure.sh`, which writes one line per command to
  `results.tsv`. The same measurement on the integration branch at `c4546d0`, before #161, had the
  same results, except that 0.4.0 wrote four blocks onto the `lethenon-2` chain.
- Wallets: unchanged. 0.4.0 opens the wallets of 0.1.0 (`MCRYPT`), 0.2.0 and 0.3.0 (`LETHWF`);
  0.2.0 and 0.3.0 open those of 0.4.0, and 0.1.0 does not, as since 0.2.0.
- Network: the protocol version stays 3, and nodes of 0.3.0 and 0.4.0 refuse each other by their
  chain. `sync` of 0.3.0 against a node of 0.4.0 exits 1, "the peer at ... is on chain
  'lethenon-test-2', and a node runs only on 'lethenon-test-1'", and `sync` of 0.4.0 against a node
  of 0.3.0 the same the other way round; neither writes a file. (Wallets and network measured with
  a script of their own, in a network namespace, on the same command lines.)
- Every genesis block pays its reward to the burn account `Genesis.NOBODY`, on both chains (#148,
  ADR 0005): a chain whose block 0 pays anybody else is refused, and so is every transfer from that
  account. The burned 1,984 LETH count in every balance sum. Block 1 pays the first wallet that
  mines, so nobody holds anything before then.
- **No main chain yet, by any path** (#161): the replay refuses a chain under `lethenon-2` while the
  rules carry no anchor for it, with the reason below, so a main chain whose genesis block was mined
  through the library or by another program is neither replayed nor mined on. Measured before the
  fix on the release candidate: such a chain replayed, and `mine` added block 2 to it.
- 0.4.0 carries the anchor mechanism of #104 but no anchor for `lethenon-2`:
  `mine` without `--testnet` on a new chain exits 1, "the main chain 'lethenon-2' starts only from
  the genesis block fixed in the code, and this build has none: the main chain starts with lethenon
  1.0.0 (ADR 0005)". The main chain's genesis block is mined on its start day from a headline of
  that day and released as 1.0.0 (`docs/launch/launch-checklist.md`, "The start day").

CHANGED:

- the block reward declines, and never falls below a tail of 66 LETH (#133). A block pays a
  millionth of the mining pool, so the genesis block pays exactly 1,984 LETH; half the pool is paid
  out after about 2.6 years. Where the pool's share falls below 66 LETH, from block 3,403,214, after
  about 12.9 years of two-minute blocks, the difference is minted. 66 LETH a block is 0.8748 % of the
  genesis supply a year (365.25-day years), against Monero's 0.8702 % at the start of its tail by its
  own formula; the calculation and its script are in #133. The supply is the genesis supply of
  1,984,000,000 LETH plus what was minted, and the invariant after every block says exactly that
- fees still go into the pool, and now reach the miners a share at a time. The flat reward of 0.3.0
  paid nothing once the pool held less than one reward, until fees had filled it up again, and then
  everything at once; that lottery is gone
- the command line's help names the test chain through the constant: `genesis --testnet`,
  `mine --testnet` and `node` say `lethenon-test-2` (#137)
- `mine --testnet` mines block 0 for the burn account and says so; the next `mine` mines block 1
  for the wallet
- the faucet pays from the wallet that mined block 1, and hands out 1,000 LETH instead of 1,984:
  block 1 pays 1,983.998016 LETH under the declining reward, so 1,984 would need two mined blocks
- `lethenon genesis` takes `--headline`, a headline of the day the block is mined, and no longer
  `--wallet`: the reward goes to the burn account. It mines the main chain's candidate too, and
  writes nothing
- **API**: `Genesis.start(chainIdentifier, pun, now)` loses its holder parameter and refuses the
  main chain without an anchor; `Genesis.candidate` mines a genesis block regardless
- **API**: `Emission.TOTAL_SUPPLY` is `GENESIS_SUPPLY`; `BLOCK_REWARD` and `BLOCKS_WITH_A_REWARD`
  are gone, replaced by `FIRST_REWARD`, `TAIL_REWARD`, `EMISSION_DIVISOR` and `rewardFor`.
  `ConsensusRules` carries an `EmissionSchedule`; `ChainState` has `minted()` and `supply()`

ADDED:

- `EmissionSchedule` and `BlockReward`: the reward as a share of the pool plus the minted part
- `Genesis.NOBODY`, the burn account every genesis block pays, and `NobodyIsNoKeyTest`, which
  checks for every signature suite that the bytes decode as no key and no signature counts for
  them; a suite added later has to pass it (ADR 0005)
- ADR 0005, the genesis block of the main chain, accepted (#148)

FIXED:

- a mining node slowed down with every transfer it carried, until it found no block at all (#151).
  `Blocks.mine` computed the block's Merkle root again for every pun it tried, although only the
  pun changes, so a block of 40 transfers mined at 12,004 attempts a second against 351,952 for an
  empty one (lethenon 0.3.0 on 4 hardware threads). On a test network where transfers arrive every
  two minutes, every slower block left more transfers waiting for the next; in a three-hour run of
  the seed node measurement (#150) the miner found no block for its last 79 minutes. The root is
  now computed once per candidate: 578,054 attempts a second empty and 723,775 with 40 transfers,
  measured the same way. The block hash is unchanged, so nothing about the chain changes

KNOWN AND NOT FIXED:

- a configured peer is dialled once: a node whose one dial fails - through Tor that happens - stays
  without that peer until it is started again, and with `--no-discovery` that may be all its peers
  (#128)
- a node stopped with Ctrl-C or SIGTERM prints neither its stop line nor its refusals; with `--for`
  it does (#129)
- discovery forgets an address when only the node's own connection limit refused the dial (#126)

Version 0.3.0
-------------

FORMAT:

- Chains (#111): lethenon 0.3.0 reads the chain files of 0.1.0 and 0.2.0 - the encoding is the
  same, and every block replays - but under the new genesis rule, so with different balances.
  Measured on chains each version wrote with its own command line - two blocks mined, then an
  Ed25519 transfer, a payment to a published address, a transfer from an ML-DSA-65 account, a sweep
  of the one-time payment, and two more blocks - on the main chain and on the test chain:
  - a chain on which the genesis holder spent no more than its block rewards keeps opening, and
    0.3.0 mines on it; the genesis holder holds 9,808 LETH where 0.1.0 and 0.2.0 compute
    992,007,824 LETH, and every other account holds the same in all three versions (the recipient
    15 LETH);
  - a chain with a transfer of 1,000,000 LETH from the genesis holder is refused as a whole, its
    balances and mining alike: "a transfer of 1000000.00000000 from an account holding
    3856.00000000". Start a new chain with `mine`.
- **In the other direction, 0.1.0 and 0.2.0 read a chain 0.3.0 wrote without an error, and compute
  the genesis holder's balance the old way** - 992,007,824 LETH where 0.3.0 says 9,808. An older
  version can therefore sign and mine a transfer from the genesis holder that 0.3.0 refuses. Do not
  use 0.1.0 or 0.2.0 on a chain of 0.3.0.
- Test chains: 0.1.0 refuses them at the genesis block, as before ("block 0 belongs to chain
  'lethenon-test-1'"); between 0.2.0 and 0.3.0 they behave as the main chain above.
- Main chains with a block larger than 300,000 bytes, which 0.2.0 could mine, are refused by
  0.3.0 (#109, below).
- Waiting transfers: a transfer `send` left waiting next to a chain is mined by the other version -
  measured from 0.2.0 to 0.3.0, from 0.3.0 to 0.2.0 and from 0.1.0 to 0.3.0.
- Wallets: unchanged since 0.2.0. 0.3.0 opens the wallets of 0.1.0 (`MCRYPT`) and 0.2.0
  (`LETHWF`), 0.2.0 opens those of 0.3.0, and 0.1.0 opens neither 0.2.0's nor 0.3.0's.
- The network is new in 0.3.0; 0.1.0 and 0.2.0 have no node.

CHANGED:

- the genesis block allocates nothing outside the mining pool (#111). The whole supply,
  1,984,000,000 LETH, goes into the pool, and the genesis block is paid the ordinary block reward
  of 1,984 LETH out of it, like every other block. Before, half the supply went to the genesis
  block's beneficiary and the genesis block paid no reward. The same rule holds on `lethenon-1`
  and `lethenon-test-1`, so the test chain tests what the main chain does. The pool now lasts
  exactly 1,000,000 rewarded blocks, the genesis block the first of them, about 3.8 years at
  two-minute blocks (`python3 -c "print(1_984_000_000 // 1_984, 1_000_000 * 2 / (365.25 * 24 * 60))"`).
  This is a consensus change, and **every existing chain, test chain or main chain, is invalid
  under it**: the blocks still replay, but the genesis holder's balance is 1,984 LETH instead of
  992,000,000, so the first transfer that spends more than that from the genesis holder is
  refused, and the balances of every chain differ from what lethenon 0.2.0 computed. Start a new
  chain with `mine`. The faucet still hands out 1,984 LETH from the genesis holder's account, so it
  can pay once after the genesis block and then as often as that account mines
- the main chain, `lethenon-1`, runs the same block limits as the test chain, from height 0 (#109):
  a block's timestamp at most two hours after the verifying node's clock, a block at most 300,000
  bytes. This is a consensus change. The timestamp bound rejects no chain that verified before,
  since the clock only moves on. The size limit rejects a main chain with a block over 300,000
  bytes, which lethenon 0.2.0 could mine: 56 or more ML-DSA-65 transfers, or 1,515 or more
  Ed25519 transfers, in one block paying an Ed25519 miner. Mining on the main chain now carries the
  longest prefix of the waiting transfers that fits, and the rest keeps waiting
- for a caller of the library, `CanonicalEncoding.readChain`, `readSignedTransaction` and
  `readTransaction` refuse bytes that end early with an `IllegalArgumentException` that gives the
  reason ("the bytes end before the structure they encode does", "a field announces 182 bytes and
  96 are left"), where 0.2.0 let a `BufferUnderflowException` out of the buffer, without a message.
  A caller that caught `BufferUnderflowException` catches `IllegalArgumentException` now. The
  consumer check of this release found one: mystic-crypt-ui's lethenon plugin (#80,
  mystic-crypt-ui#532)
- ADR 0001, three rules for what the privacy block may take in: code under a licence compatible
  with MIT, Apache-2.0 included when a NOTICE file carries its notices; copyleft code only as a
  separate program across a process boundary; code without a licence never; and no scheme with a
  known patent valid in the EU, or an unclear patent position, before the maintainer has clarified
  it (#58, #65)
- ADR 0002, how a scheme written in C is integrated: every scheme in pure Java, the authors' C code
  only in the tests, through the Foreign Function and Memory API, as the reference for difference
  tests, beside forgery tests and PIT on the verification logic; parameters only from the paper or
  the reference code (#65)
- `docs/research/pq-privacy-literature.md`, the phase A literature on hiding sender and amount, now
  also checked against the full texts of six general results on Fiat-Shamir in the quantum random
  oracle model. No candidate's proof-model level changes: none of them reaches a quantum random
  oracle proof through a general result (#54, #70)
- ADR 0001 rule 8: ML-KEM and ML-DSA only with the parameters of their standard, from the JDK or
  Bouncy Castle, on the basis of NIST's licence summary; modified parameters and predecessor
  versions such as Kyber round 3 are excluded, and Jintai Ding's 2022 statement on US 9,246,675 is
  recorded as a known, unresolved residual risk (#72)
- a post-quantum hidden recipient is postponed: the one-time destinations stay Ed25519 with an
  X25519 view key. Maram and Xagawa's QROM anonymity result is for Kyber round 3, not ML-KEM, and
  gives no one-time ML-DSA key only the recipient can spend; SPIRIT, which does, is proven in the
  classical random oracle model only, changes Dilithium's parameters and has code without a
  licence. Recorded in the README and in section 15 of the literature (#72)
- hidden amounts are postponed and the account model stays: no published amount scheme meets ADR 0001
  and fits an account model, and a combination of our own over LNP22/LaZer is not built without a
  cryptographer's security argument. README, ADR 0002 and section 16 of the literature now say what
  lethenon is: post-quantum in its authenticity, classical in its hidden recipient, open about
  sender and amount (#74)

FIXED:

- through Tor, a node gave up on an onion peer after five seconds: every connection had the time a
  direct one gets, and for an onion service Tor answers the CONNECT only after it has built a
  rendezvous circuit. In the first run against a real Tor, node B never reached node A's zone
  (`Connect timed out`), and of eight first connections from a fresh Tor client to that onion service,
  four took between 5.5 and 6.8 s. A connection through a SOCKS proxy now has 45 s to open, Monero's
  `P2P_DEFAULT_SOCKS_CONNECT_TIMEOUT`, and a direct one keeps its five; the HELLO keeps five seconds
  either way. This applies to `node`, `sync`, `send --node` and the genesis bootstrap (#127)
- a node left an outgoing slot empty when a connection to a learnt address ended late: it filled
  slots only when a PEERS answer arrived, so a handshake that timed out after the last answer
  left the node below its twelve outgoing connections for good. It showed as a red CI run of
  `PeerExchangeTest` on a slow runner. Now a slot is filled again when an outgoing connection
  ends or a learnt address cannot be dialled, and an address that opened a connection but never
  completed a handshake is forgotten, as one that could not be dialled is (#121)
- two nodes could hold two connections to each other: a node did not notice that a peer was a
  node it was already connected to, so two nodes that dialled each other kept both connections,
  relayed everything twice and used two of their slots for one neighbour. It showed as a red CI
  run of `PeerExchangeTest` on a slow runner. Now a second connection to a node identity that is
  already a peer is closed, and both ends close the same one: the connection kept is the one
  dialled by the node with the smaller identity, decided from each connection's own direction.
  Behind it was a gap in peer exchange as well: an address left the list of addresses being
  dialled once its socket was open, before its handshake ended, and could be dialled again in
  between. It now counts as busy until the handshake ends (#117)
- a connection that ended because a frame could not be written, or because a peer let its queue of
  1,024 frames fill up, ended without a reason on either side. The node's refusals now name the
  peer and the cause (#101)
- a block the node's own miner built could be too large to fetch: the miner capped blocks at 500
  transfers by count, and 500 ML-DSA-65 transfers make 2,692,122 bytes, so two such blocks did not
  fit in a 4 MiB BLOCKS frame and a node behind never caught up. Blocks are now bounded in bytes,
  and a node answers GET_BLOCKS with as many blocks as fit in one frame (#98)
- admitting a transfer to the pool re-applied every waiting transfer of the same sender, signature
  check included, so filling the pool with 5,000 transfers from one sender did not finish within
  60 s. Admission now keeps per sender what is waiting and checks each signature once (#92)
- a node that was fetching from a peer asked it again for its chain whenever that peer relayed a
  block the node could not place yet, the second answer overtook the first, and the node
  disconnected an honest peer (`BLOCKS with 20 blocks for a request of 4`). Now one
  synchronisation runs per peer, an unknown parent during it asks once more when it ends, and a
  CHAIN nobody asked for disconnects (#85)
- decoding a block, chain or transfer no longer trusts a length prefix: a negative length, or one
  larger than the bytes left, is refused before anything is allocated, and bytes that end early are
  refused as such instead of escaping as BufferUnderflowException. Before, one crafted field asked
  for up to 2 GiB - which matters once the bytes come from a peer (#80)

ADDED:

- `docs/tor.md`, the runbook for the first run of the Tor transport against a real Tor: one Tor
  daemon, two onion services per node (the zone's, and one for the chain, since the zone carries
  none), an onion node that mines and a second node in its zone, an own transfer that travels only
  through the zone, and what to record. It ran against Tor 0.4.9.11 on 2026-10-08, recorded in
  #112, and found #127 on the way (#124, #112)
- Tor, step 3 of ADR 0004 (#120): `node --anonymous-inbound <onion>:<port>,127.0.0.1:<port>[,max]`
  listens on loopback for the node's onion service, where Tor's `HiddenServicePort` forwards, and
  every peer accepted there belongs to the anonymity zone; it needs `--tx-proxy`. HELLO protocol
  version 3 carries the onion address, only inside the zone; version-2 nodes are refused, and a
  clearnet HELLO that carries an onion address is refused. Zone peers pass onion addresses on
  among themselves, and nothing crosses between the zone's lists and the clearnet's. A zone slot
  that frees up is filled again, as on the clearnet. In the library: `Node.listenAnonymously`,
  `Node.anonymouslyListeningOn` and `Hello.onionHost`
- Tor, step 2 of ADR 0004 (#116): `node --tx-proxy tor,host:port[,max]` turns on an anonymity zone.
  Onion peers given with `--peer` are reached through Tor and carry transfers only, and a transfer
  that originates on the node - submitted on it, or handed over by a command such as
  `send --node` - goes only to them, or waits for one, and is never sent in the clear. The zone has
  its own node identity, announces no listening port and names only the genesis block, carries no
  chain sync, and passes over blocks a zone peer relays. Transfers from other nodes are relayed as
  before. In the library: `Node.anonymityZone(Outbound, int)` and `Node.anonymousPeers()`. Known
  limits, in the ADR: a node that mines can reveal its own transfers in its own block, and every
  zone peer sees all own transfers
- Tor, step 1 of ADR 0004 (#114): `node --proxy host:port` and `sync --proxy host:port` send every
  outgoing connection through a SOCKS5 proxy such as a Tor daemon, with the peer's host handed over
  unresolved, so nothing about a peer reaches the local DNS. Peers learnt by peer exchange go the
  same way, and so does the genesis bootstrap. Nothing is dialled around a proxy that is given. A
  node with a proxy listens on 127.0.0.1 unless `--bind` says otherwise. v3 onion addresses (56
  base32 characters and `.onion`) are recognised, other names ending in `.onion` are refused, and
  an onion address without a proxy is refused before anything touches the network. In the library:
  `Outbound`, `Node.dialingThrough`, `Node.listen(InetAddress, int)` and overloads of `Sync.once`,
  `Handover.send` and `Bootstrap.genesisFrom` that take the route. Tested against a SOCKS5 server in
  the test sources; a run against a real Tor is ahead (#112)
- a sync that stops (#107): `Sync.once` and `lethenon sync --chain FILE --peer HOST:PORT` bring a
  chain file up to one node's tip, verify every block with the replay a node uses, write the file
  once and only when the chain grew, and stop. A failed sync - an unreachable peer, a refused
  handshake, a peer that breaks off, the time running out - writes nothing and names the peer, the
  height it announced and the height reached. It reads no wallet and asks for nothing but the
  chain. For wallets, scripts and the desktop plugin (astrapi69/mystic-crypt-ui#530)
- a genesis block fixed in the code, the mechanism without the block, the fourth prerequisite for a
  main chain (#104): `ConsensusRules` carries per chain at most one anchor, the block's canonical
  bytes, checked when the table is built; `Replay` rejects a chain that starts elsewhere;
  `Genesis.start` gives the anchor instead of mining one, and `mine` and `node` start chains
  through it; `lethenon genesis` prints a candidate's hash and bytes and writes nothing. No chain
  has an anchor yet: the main chain's block, and the allocation it carries, is the maintainer's
  decision
- peer exchange, the third prerequisite for a main chain (#102): HELLO carries the listening port
  and a random node identity (protocol version 2), after Monero's `my_port` and `peer_id`. A node
  asks listening peers with GET_PEERS, passes on at most 250 addresses of nodes it has itself been
  connected to, keeps Monero's confirmed and heard-of lists (1,000 and 5,000), and dials learnt
  addresses while it has room for outgoing connections. A caller that does not listen is never
  passed on; a connection to the node itself is recognised and that address never dialled again.
  `node --no-discovery` stays with the given peers
- a consensus limit on block size, the second prerequisite for a main chain (#99): on
  `lethenon-test-1` a block larger than 300,000 bytes does not verify, Monero's full reward zone
  taken as a hard limit; `CanonicalEncoding.blockSize` counts it. Mining carries the longest
  prefix of the waiting transfers that fits, and `mine` keeps the rest waiting instead of dropping
  it. The main chain has the same limit since #109
- a consensus bound on timestamps in the future, the first prerequisite for a main chain (#96):
  on `lethenon-test-1` a block whose timestamp lies more than two hours after the verifying
  node's clock does not verify, Monero's `CRYPTONOTE_BLOCK_FUTURE_TIME_LIMIT`. The limit sits in
  `ConsensusRules` as the chain's `BlockLimits`; the main chain has the same bound since #109
- a network for the test chain, seventh building block (#76, #94, ADR 0003): `lethenon node
  --chain <file> --listen <port> [--peer host:port ...] [--mine --wallet <file>] [--for <seconds>]`.
  It serves the chain file, relays and synchronises; with `--mine` it mines on its pool, at most
  500 transfers per block, and starts a test chain on an empty file; without it, an empty file
  takes the genesis block from the first peer that answers, checked against that peer's HELLO, and
  then synchronises block by block. The README shows two nodes, a send through one and a balance
  from the other's copy
- a network for the test chain, sixth building block (#76, #92, ADR 0003): limits. A node opens at
  most 12 connections and accepts at most 16, refusing above that with the reason recorded; a peer
  that does not answer a GET_CHAIN or GET_BLOCKS within 120 s is disconnected, while one with
  nothing asked of it may stay quiet; the pool holds at most 5,000 transfers. ADR 0003 called the
  120 s an idle timeout, which with no keepalive message would have disconnected every honest peer
  on a quiet network; it is the answer timeout Monero's value is
- a network for the test chain, fifth building block (#76, #90, ADR 0003): the shared pool. A node
  serving a chain file writes every chain it adopts and every change of its pool to `<chain>` and
  `<chain>.pending`, and at start offers each waiting transfer again, so a double spend in the file
  is dropped and the file rewritten. `send` and `faucet` take `--node host:port`: the transfer is
  handed to the node over a handshake and one TRANSFER frame, and the command fails unless the
  node's pool file then carries it
- a network for the test chain, fourth building block (#76, #88, ADR 0003): a node follows a fork.
  A peer's chain that leaves the node's below its tip is fetched from the fork point; the node
  switches when the candidate's cumulative work is strictly greater and it verifies whole, and keeps
  its chain on equal work. The transfers of the dropped blocks go back into the pool ahead of the
  waiting ones if they still fit. A fork is followed only if it overtakes within one CHAIN answer,
  500 blocks after the fork point; a deeper one is recorded and not followed, which ADR 0003 now
  states as a reorganisation depth limit
- a network for the test chain, third building block (#76, #84, ADR 0003): a node whose peer
  announces more cumulative work in its HELLO asks for that peer's chain right after the handshake,
  instead of waiting for the next block, and fetches it like any other, each extended chain checked
  whole. A peer with equal or less work is not asked; one that claims more work than it has costs a
  fetch and changes nothing
- a network for the test chain, second building block (#76, #82, ADR 0003): `TransactionPool`
  admits a transfer only if the next block could carry it - chain and schemes admitted, signature,
  nonce exactly the sender's next counting its waiting transfers, balance after them - refuses a
  second transfer with the same sender and nonce as a double spend, keeps the first one seen, and
  re-checks itself on every new tip. Nodes relay blocks and transfers they accept to every peer but
  the sender; a block with an unknown parent makes a node ask for the peer's chain with a locator
  built as Monero's and fetch the missing blocks in batches of at most 20, each extended chain
  checked whole with `Replay.verify`. A peer sending bytes that do not decode, a message out of
  place or a block that does not verify is disconnected. Frames to a peer go through a queue of at
  most 1,024 with a writer thread of its own. A fork below the tip is recorded and not yet followed
- a network for the test chain, first building block (#76, #78, ADR 0003): the package
  `lethenon.transport` speaks TCP in frames of a 4-byte length, a type byte and a payload, at most
  4 MiB, checked before anything is allocated. Nodes connect to a fixed list of peers and shake
  hands with HELLO (magic, protocol version, chain identifier, genesis hash, tip, cumulative work),
  and refuse within 5 seconds anything that is not this protocol version on `lethenon-test-1` with
  the same genesis block. A node does not run on the main chain. `ChainWork` sums 2^difficulty
  over a chain
- the privacy block's architecture (phase B, ADR 0002): a transfer has three building blocks a
  scheme can replace - authorization, recipient, amount - and every scheme carries a permanent,
  versioned identifier. A consensus rule admits each scheme per chain from a block height on, and
  optionally until a later one, so a broken scheme can be switched off without a new chain. Today's
  rule admits exactly what both chains accepted before: ed25519, ml-dsa-65, direct, stealth-v2 and
  plain amounts from height 0; no behaviour changes. No scheme that hides sender or amount exists
  yet (#60)

KNOWN AND NOT FIXED:

- a configured peer is dialled once: a node whose one dial fails - through Tor that happens, the
  first run measured one first circuit in eight that Tor gave up on - stays without that peer until
  it is started again, and with `--no-discovery` that may be all its peers (#128)
- a node stopped with Ctrl-C or SIGTERM prints neither its stop line nor its refusals; with `--for`
  it does (#129)
- discovery forgets an address when only the node's own connection limit refused the dial (#126)

Version 0.2.0
-------------

FORMAT:

- Wallets: a wallet file created or restored with 0.2.0 is sealed in the envelope `LETHWF`, and 0.1.0
  cannot open it - it refuses the file as "not a wallet file: it is not sealed with a password the
  way a wallet file is". A wallet file written by 0.1.0 keeps opening and is never rewritten:
  lethenon writes a wallet file only when one is created or restored, and never over an existing
  one (#45)
- Chains: a chain started with `mine --testnet` carries the identifier `lethenon-test-1`, which 0.1.0
  does not know. 0.1.0 refuses such a chain at its genesis block - `balance` and `mine` end with
  "block 0 belongs to chain 'lethenon-test-1'" and exit 1 - and leaves the chain file as it was.
  Main chains (`lethenon-1`) are unchanged in both directions: 0.1.0 replays a main chain 0.2.0
  wrote and mines on it, 0.2.0 replays the result, and a chain written by 0.1.0 is a main chain
  (#50)

ADDED:

- a test chain, `lethenon-test-1`, beside the main chain `lethenon-1`: `mine --testnet` writes its
  genesis block, and from then on the genesis block decides - every block, transfer and sweep
  carries its identifier, the replay refuses a block or a transfer of the other chain and a genesis
  block naming neither, and `--testnet` on a main chain is an error. `Mining.nextBlock` takes the
  identifier for a new chain; without one it follows the genesis block. Chains written by 0.1.0 are
  main chains and replay unchanged (#50)

CHANGED:

- the rule "this project does not write new cryptography" is replaced, not removed, by ADR 0001:
  a new cryptographic construction only after a peer-reviewed publication with its proof, checked
  against the authors' test vectors or a reference implementation, on the test chain first and on
  the main chain only after an external cryptographic review, and no invented primitives. Sender
  ambiguity and amount confidentiality are described as not built rather than ruled out. Nothing
  in the code changes (#49). A fifth rule: every scheme names the model its proof holds in (#55)
- the wallet file is sealed with mystic-crypt's PassphraseEnvelope under the marker LETHWF - the
  envelope of mystic-crypt-ui's vault, byte for byte - instead of PassphraseCryptor's MCRYPT layout,
  which is still read. A wallet file 0.1.0 wrote is a fixed test vector and opens, its bytes on disk
  unchanged afterwards. mystic-crypt 13.3 to 13.5: 13.5's envelope declares
  GeneralSecurityException, so the calls into it are plain calls again (#45, #47)
- the commands that read a password - wallet create, wallet restore, and every command that opens a
  wallet - overwrite it once the file is written or opened, on success and on failure, and that is
  now asserted on the array's content rather than assumed (#45)

Version 0.1.0
-------------

The first release of the library. The CHAIN is not published and never will be: nobody can buy the
coin, there is no pool, no listing, no promotion (#2). What is on Maven Central is the library the
desktop application and the command line are built from.

ADDED:

- the chain: an account model with a nonce per account, transfers with a signed memo, a canonical
  encoding with a version byte in every persisted structure, and proof of pun - a block is mined
  when its hash carries the required leading zero bits. `Replay.verify` checks every signature,
  every state transition, every block hash and the supply invariant from the genesis block on, and
  says what it checked (#2, milestone 1)
- two signature suites in one chain, the identifier inside the signed bytes: Ed25519 by default and
  ML-DSA-65 (FIPS 204) per transaction, with known-answer tests from RFC 8032 and the ML-DSA
  vectors. An unknown suite identifier is refused rather than ignored (milestone 2)
- a fixed supply of 1,984,000,000 LETH in eight decimals, the block reward of 1,984 LETH paid from
  a pre-minted pool of 992,000,000 - exactly 500,000 blocks, then fees only. Integer arithmetic
  throughout, and the sum of all balances equals the supply after every block, as an assertion
- the difficulty as a rule rather than a block's own claim: minimum 8 bits, a 120 second target,
  adjusted every 30 blocks by at most 2 bits, and a timestamp that must lie past the median of the
  last 11 (#24)
- one-time destinations: the sender derives `P = S + H(s)*B` from the recipient's published
  address, so two payments to the same address land on keys with nothing visibly in common, the
  recipient recognises both with its view key alone, and only the holder of the spend key can move
  them. The additive construction comes from mystic-crypt's `Ed25519KeyBlinding`; this project
  writes no curve arithmetic (#21)
- a balance that is computed, never requested: `WalletScan` replays the chain locally, and
  `NoBalanceQueryTest` keeps the chain package unable to name a networking type at all, so the
  property holds for every run rather than for one captured one
- a wallet that can be recovered: BIP-39 words, SLIP-0010 hierarchical derivation through
  mystic-crypt's `SeedDerivation`, Shamir shares of the seed through its `SecretSharing`, and a
  wallet file with its own password sealed the way the desktop application's vault is (#34)
- a picocli command line: `wallet create`/`restore`, `mine`, `faucet`, `send` - to an account key
  or to a published address - `sweep` for what arrived at one-time destinations, and `balance`
  (#32, #37)

Pre-history: the versions this file named before this entry belonged to the 2021 java-library
template this repository started from. That template did not build against a current JDK and was
replaced wholesale; nothing of it is in this release, so its entries are not kept here.

Notable links:
[keep a changelog](http://keepachangelog.com/en/1.0.0/) Don’t let your friends dump git logs into changelogs
