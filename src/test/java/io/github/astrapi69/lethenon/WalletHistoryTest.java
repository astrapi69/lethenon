package io.github.astrapi69.lethenon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyPair;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.astrapi69.lethenon.WalletHistory.Direction;
import io.github.astrapi69.lethenon.WalletHistory.Kind;
import io.github.astrapi69.lethenon.WalletHistory.Movement;

/**
 * A wallet's history (#266): every movement of its money, worked out from the chain it holds and
 * the transfers waiting next to it, and asked of nobody.
 * <p>
 * The chain of {@link #history()} carries one of everything a wallet can see: a block reward to
 * each of its two accounts, a transfer out with a fee, a transfer in, a payment to its published
 * address, the sweep of that payment, a transfer between its two accounts, and a payment out signed
 * with the post-quantum suite to somebody else's published address.
 */
class WalletHistoryTest
{

	private static final long START = 1_759_000_000_000L;

	private final Wallet wallet = Wallet.create();

	private final Bytes ed25519 = wallet.spendKey(SignatureSuite.ED25519);

	private final Bytes mlDsa = wallet.spendKey(SignatureSuite.ML_DSA_65);

	private final KeyPair other = TransactionSigner.newKeyPair(SignatureSuite.ED25519);

	private final Bytes otherKey = TransactionSigner.asBytes(other.getPublic());

	private final Wallet somebodyElse = Wallet.create();

	@Test
	@DisplayName("every movement of the wallet is listed in the order of the chain, with its block, direction, kind, amount, fee, counterparty and memo")
	void everyMovement_isListedInTheOrderOfTheChain()
	{
		Fixture fixture = fixture();

		List<Movement> movements = history(fixture, List.of()).movements();

		assertEquals(List.of(
			new Movement(1L, timeOf(fixture.chain, 1), Direction.IN, Kind.BLOCK_REWARD,
				TestChains.rewardOfBlock(1), Amount.ZERO, ChainState.POOL, ""),
			new Movement(2L, timeOf(fixture.chain, 2), Direction.OUT, Kind.TRANSFER,
				Amount.ofLeth(10L), Amount.ofLeth(1L), otherKey, "rent"),
			new Movement(3L, timeOf(fixture.chain, 3), Direction.IN, Kind.TRANSFER,
				Amount.ofLeth(4L), Amount.ZERO, otherKey, "back"),
			new Movement(4L, timeOf(fixture.chain, 4), Direction.IN, Kind.ONE_TIME_PAYMENT,
				Amount.ofLeth(5L), Amount.ZERO, otherKey, "for your address"),
			new Movement(5L, timeOf(fixture.chain, 5), Direction.WITHIN, Kind.SWEEP,
				Amount.ofLeth(4L), Amount.ofLeth(1L), ed25519, "swept"),
			new Movement(6L, timeOf(fixture.chain, 6), Direction.WITHIN, Kind.TRANSFER,
				Amount.ofLeth(2L), Amount.ofLeth(1L), mlDsa, "to the other account"),
			new Movement(7L, timeOf(fixture.chain, 7), Direction.OUT, Kind.ONE_TIME_PAYMENT,
				Amount.ofLeth(1L), Amount.ofLeth(1L), fixture.paidOut.key(), "post-quantum"),
			new Movement(8L, timeOf(fixture.chain, 8), Direction.IN, Kind.BLOCK_REWARD,
				fixture.rewardOfBlock8, Amount.ZERO, ChainState.POOL, "")),
			movements);
	}

	@Test
	@DisplayName("the movements in blocks add up to what the replayed state holds on both accounts and on the recognised one-time destinations")
	void theHistory_addsUpToTheBalance()
	{
		Fixture fixture = fixture();
		ChainState state = Replay.verify(fixture.chain).finalState();
		WalletScan scan = WalletScan.over(fixture.chain, wallet.address(),
			wallet.viewKeyPair().getPrivate());
		Amount held = state.balanceOf(ed25519).plus(state.balanceOf(mlDsa)).plus(scan.balance());

		WalletHistory history = history(fixture, List.of());

		assertEquals(held, history.balance());
		assertEquals(history.received().minus(history.spent()), history.balance());
		assertEquals(Amount.ofLeth(10L + 1L + 1L + 1L + 1L + 1L), history.spent(),
			"out: 10 and its fee 1, 1 and its fee 1; within: the fees of the sweep and the "
				+ "transfer between the accounts");
	}

	@Test
	@DisplayName("in the tail of the emission a block reward is partly minted, and the history counts the minted part too")
	void inTheTail_aRewardCountsItsMintedPart()
	{
		EmissionSchedule fast = new EmissionSchedule(2L, Amount.ofLeth(1L));
		ConsensusRules rules = new ConsensusRules(ConsensusRules.LETHENON.activations(), List.of(),
			List.of(), fast);
		List<BlockBody> chain = new ArrayList<>();
		for (int height = 0; height < 40; height++)
		{
			// block 0 pays the burn account whoever mines it (#148), every later one the wallet
			chain
				.add(
					Blocks
						.mine(Mining.nextBlock(Chain.TEST_IDENTIFIER, chain, ed25519, List.of(),
							"block " + height, START + 120_000L * height), 1_000_000L)
						.orElseThrow());
		}
		ChainState state = Replay.verify(chain, rules).finalState();
		assertTrue(state.minted().compareTo(Amount.ZERO) > 0,
			"the chain reaches the tail: " + state.minted() + " LETH minted");

		WalletHistory history = WalletHistory.of(chain, List.of(), List.of(ed25519, mlDsa),
			wallet.address(), wallet.viewKeyPair().getPrivate(), rules);

		assertEquals(39, history.movements().size(), "one reward per block after the genesis");
		assertEquals(state.balanceOf(ed25519), history.balance());
	}

	@Test
	@DisplayName("a waiting transfer of the wallet is listed as waiting and not counted; a foreign one and one whose signature does not verify are left out")
	void aWaitingTransfer_isListedButNotCounted()
	{
		Fixture fixture = fixture();
		WalletHistory before = history(fixture, List.of());
		SignedTransaction stillOnItsWay = wallet.sign(
			new TransactionBody(Chain.TEST_IDENTIFIER, 2L, ed25519, Destination.direct(otherKey),
				Amount.ofLeth(3L), Amount.ofLeth(1L), "still on its way"),
			SignatureSuite.ED25519);
		SignedTransaction foreign = TransactionSigner.sign(
			new TransactionBody(Chain.TEST_IDENTIFIER, 2L, otherKey,
				Destination.direct(TestChains.MINER), Amount.ofLeth(1L), Amount.ZERO, "not ours"),
			SignatureSuite.ED25519, other.getPrivate());
		SignedTransaction forged = new SignedTransaction(
			new TransactionBody(Chain.TEST_IDENTIFIER, 0L, otherKey, Destination.direct(ed25519),
				Amount.ofLeth(1_000L), Amount.ZERO, "a gift nobody signed"),
			SignatureSuite.ED25519, stillOnItsWay.signature());

		WalletHistory history = history(fixture, List.of(stillOnItsWay, foreign, forged));

		assertEquals(
			new Movement(WalletHistory.WAITING, WalletHistory.WAITING, Direction.OUT, Kind.TRANSFER,
				Amount.ofLeth(3L), Amount.ofLeth(1L), otherKey, "still on its way"),
			history.movements().getLast());
		assertEquals(before.movements().size() + 1, history.movements().size(),
			"the foreign and the forged transfer are not the wallet's");
		assertEquals(before.balance(), history.balance(),
			"no block has accepted the waiting transfer, so it is not counted");
		assertTrue(history.describe().contains("3 waiting transfers"), history.describe());
		assertTrue(history.describe().contains("and 1 waiting;"), history.describe());
	}

	@Test
	@DisplayName("a chain that moved nothing for the wallet has an empty history, and says what it read")
	void aChainWithNothingForTheWallet_hasNoMovements()
	{
		List<BlockBody> chain = new ArrayList<>(
			TestChains.funding(Chain.TEST_IDENTIFIER, otherKey, START));

		WalletHistory history = WalletHistory.of(chain, List.of(), List.of(ed25519, mlDsa),
			wallet.address(), wallet.viewKeyPair().getPrivate());

		assertEquals(List.of(), history.movements());
		assertEquals(Amount.ZERO, history.balance());
		assertEquals(
			"read 2 blocks with 0 transfers and 0 waiting transfers, found 0 movements of "
				+ "this wallet in blocks and 0 waiting; received 0.00000000 LETH, spent 0.00000000 "
				+ "LETH, holding 0.00000000 LETH; nothing was asked of anybody",
			history.describe());
	}

	@Test
	@DisplayName("a chain that does not verify has no history, as it has no balance")
	void aChainThatDoesNotVerify_hasNoHistory()
	{
		Fixture fixture = fixture();
		List<BlockBody> tampered = new ArrayList<>(fixture.chain);
		BlockBody last = tampered.removeLast();
		// a previous hash no block has: refused whatever the new hash looks like. Changing a field
		// the hash covers and keeping the block would not do, since at the lowest difficulty about
		// one new hash in 256 still carries the leading zero bits and the block stays mined
		tampered.add(new BlockBody(last.chainIdentifier(), last.height(), Bytes.of(new byte[32]),
			last.beneficiary(), last.transactions(), last.timestamp(), last.difficulty(),
			last.pun()));

		assertThrows(ChainRejected.class, () -> WalletHistory.of(tampered, List.of(),
			List.of(ed25519, mlDsa), wallet.address(), wallet.viewKeyPair().getPrivate()));
	}

	@ParameterizedTest(name = "height {0}, time {1}")
	@CsvSource({ "-2, -1", "-1, 0", "0, -1", "5, -1" })
	@DisplayName("a movement is in a block with that block's time, or waiting without a time")
	void aMovement_needsAHeightAndATimeThatFitTogether(final long height, final long timestamp)
	{
		assertThrows(IllegalArgumentException.class, () -> new Movement(height, timestamp,
			Direction.IN, Kind.TRANSFER, Amount.ofLeth(1L), Amount.ZERO, otherKey, ""));
	}

	@ParameterizedTest(name = "height {0}, time {1}")
	@CsvSource({ "-1, -1", "0, 0", "5, 1759000000000" })
	@DisplayName("a waiting movement and one in a block are accepted")
	void aMovement_inABlockOrWaiting_isAccepted(final long height, final long timestamp)
	{
		Movement movement = new Movement(height, timestamp, Direction.IN, Kind.TRANSFER,
			Amount.ofLeth(1L), Amount.ZERO, otherKey, "");

		assertEquals(height == WalletHistory.WAITING, movement.waiting());
	}

	private WalletHistory history(final Fixture fixture, final List<SignedTransaction> waiting)
	{
		return WalletHistory.of(fixture.chain, waiting, List.of(ed25519, mlDsa), wallet.address(),
			wallet.viewKeyPair().getPrivate());
	}

	/**
	 * The chain of this test, built block by block so that every transfer is signed against the
	 * state the blocks before it left
	 */
	private Fixture fixture()
	{
		List<BlockBody> chain = new ArrayList<>(
			TestChains.funding(Chain.TEST_IDENTIFIER, ed25519, START));
		chain
			.add(block(chain, otherKey,
				wallet.sign(new TransactionBody(Chain.TEST_IDENTIFIER, 0L, ed25519,
					Destination.direct(otherKey), Amount.ofLeth(10L), Amount.ofLeth(1L), "rent"),
					SignatureSuite.ED25519)));
		chain.add(block(chain, otherKey, byOther(0L, Destination.direct(mlDsa), 4L, "back")));
		Destination toTheWallet = OneTimeAddresses.destinationFor(wallet.address(),
			OneTimeAddresses.newEphemeralKeyPair());
		chain.add(block(chain, otherKey, byOther(1L, toTheWallet, 5L, "for your address")));
		List<SignedTransaction> sweep = Sweeps.prepare(wallet, chain, List.of(), Amount.ofLeth(1L),
			"swept");
		assertEquals(1, sweep.size(), "the payment to the address is swept");
		chain.add(block(chain, otherKey, sweep.getFirst()));
		chain.add(block(chain, otherKey,
			wallet.sign(
				new TransactionBody(Chain.TEST_IDENTIFIER, 1L, ed25519, Destination.direct(mlDsa),
					Amount.ofLeth(2L), Amount.ofLeth(1L), "to the other account"),
				SignatureSuite.ED25519)));
		Destination paidOut = OneTimeAddresses.destinationFor(somebodyElse.address(),
			OneTimeAddresses.newEphemeralKeyPair());
		chain
			.add(block(chain, otherKey,
				wallet.sign(
					new TransactionBody(Chain.TEST_IDENTIFIER, 0L, mlDsa, paidOut,
						Amount.ofLeth(1L), Amount.ofLeth(1L), "post-quantum"),
					SignatureSuite.ML_DSA_65)));
		Amount mlDsaBefore = Replay.verify(chain).finalState().balanceOf(mlDsa);
		chain.add(block(chain, mlDsa));
		Amount rewardOfBlock8 = Replay.verify(chain).finalState().balanceOf(mlDsa)
			.minus(mlDsaBefore);
		return new Fixture(List.copyOf(chain), paidOut, rewardOfBlock8);
	}

	private SignedTransaction byOther(final long nonce, final Destination recipient,
		final long leth, final String memo)
	{
		return TransactionSigner.sign(
			new TransactionBody(Chain.TEST_IDENTIFIER, nonce, otherKey, recipient,
				Amount.ofLeth(leth), Amount.ZERO, memo),
			SignatureSuite.ED25519, other.getPrivate());
	}

	private static BlockBody block(final List<BlockBody> chain, final Bytes beneficiary,
		final SignedTransaction... transfers)
	{
		BlockBody previous = chain.getLast();
		return Blocks.mine(
			new BlockBody(Chain.TEST_IDENTIFIER, previous.height() + 1L, Blocks.hashOf(previous),
				beneficiary, List.of(transfers), previous.timestamp() + 120_000L,
				DifficultyRule.MINIMUM, "block " + (previous.height() + 1L)),
			1_000_000L).orElseThrow();
	}

	private static long timeOf(final List<BlockBody> chain, final int height)
	{
		return chain.get(height).timestamp();
	}

	/**
	 * The chain of the test and two values only the building of it knows
	 *
	 * @param chain
	 *            the blocks, genesis first
	 * @param paidOut
	 *            the one-time destination block 7 pays, made for somebody else's address
	 * @param rewardOfBlock8
	 *            what block 8 paid the wallet's post-quantum account, read off the state
	 */
	private record Fixture(List<BlockBody> chain, Destination paidOut, Amount rewardOfBlock8) {
	}
}
