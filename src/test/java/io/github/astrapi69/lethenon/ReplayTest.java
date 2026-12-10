/*
 * The MIT License
 *
 * Copyright (C) 2015 Asterios Raptis
 *
 * Permission is hereby granted, free of charge, to any person obtaining
 * a copy of this software and associated documentation files (the
 * "Software"), to deal in the Software without restriction, including
 * without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to
 * the following conditions:
 *
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
 * LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
 * OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package io.github.astrapi69.lethenon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyPair;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The acceptance of milestone 1: a chain produced here is replayed from genesis by code that was
 * given nothing but the bytes, and every hash, signature and transfer is checked again.
 * <p>
 * And the other half, without which a verifier means nothing: a chain that was tampered with has to
 * be refused, with a reason that names what was wrong.
 */
class ReplayTest
{

	private static final int DIFFICULTY = 8;

	private final KeyPair holder = TransactionSigner.newKeyPair(SignatureSuite.ED25519);

	private final KeyPair miner = TransactionSigner.newKeyPair(SignatureSuite.ED25519);

	private Bytes holderKey()
	{
		return TransactionSigner.asBytes(holder.getPublic());
	}

	private Bytes minerKey()
	{
		return TransactionSigner.asBytes(miner.getPublic());
	}

	private SignedTransaction aTransferOf(final long nonce, final Amount amount)
	{
		TransactionBody body = new TransactionBody(Chain.TEST_IDENTIFIER, nonce, holderKey(),
			new Destination(AddressScheme.DIRECT, minerKey(), Bytes.of(new byte[0]), 0), amount,
			Amount.ofLethe(100L), "no permanent record about people");
		return TransactionSigner.sign(body, SignatureSuite.ED25519, holder.getPrivate());
	}

	/**
	 * The genesis block, which pays the burn account (#148), block 1 paying the holder, block 2
	 * carrying the transfers and paying the miner, and an empty block 3 on top, so that a change to
	 * block 2 is caught by the link to block 3 even in the one case in 256 where the changed block
	 * still happens to look mined
	 */
	private List<BlockBody> aChain(final List<SignedTransaction> transactions)
	{
		List<BlockBody> funded = TestChains.funding(Chain.TEST_IDENTIFIER, holderKey(),
			1_759_000_000_000L);
		BlockBody second = Blocks.mine(
			new BlockBody(Chain.TEST_IDENTIFIER, 2L, Blocks.hashOf(funded.getLast()), minerKey(),
				transactions, 1_759_000_120_000L, DIFFICULTY, "surveillance is not security"),
			1_000_000L).orElseThrow();
		BlockBody third = Blocks.mine(
			new BlockBody(Chain.TEST_IDENTIFIER, 3L, Blocks.hashOf(second), minerKey(),
				new ArrayList<>(), 1_759_000_180_000L, DIFFICULTY, "and nothing to hide"),
			1_000_000L).orElseThrow();
		return List.of(funded.get(0), funded.get(1), second, third);
	}

	private static BlockBody paying(final BlockBody block, final Bytes beneficiary)
	{
		return new BlockBody(block.chainIdentifier(), block.height(), block.previousHash(),
			beneficiary, block.transactions(), block.timestamp(), block.difficulty(), block.pun());
	}

	@Test
	@DisplayName("a chain written here is replayed from its bytes alone, and the counts are reported")
	void aChain_isReplayedFromItsBytes()
	{
		List<BlockBody> chain = aChain(List.of(aTransferOf(0L, Amount.ofLeth(5L))));

		// nothing but the bytes crosses to the verifier, the way a file would
		byte[] file = CanonicalEncoding.encodeChain(chain);
		List<BlockBody> readBack = CanonicalEncoding.readChain(file);

		Replay replay = Replay.verify(readBack);

		assertEquals(4L, replay.blocks());
		assertEquals(1L, replay.transactions());
		assertEquals(1L, replay.signatures());
		assertEquals(Emission.GENESIS_SUPPLY, replay.finalState().total(),
			"the sum of every balance is the supply, at every height - and before the tail nothing "
				+ "is minted");
		assertTrue(replay.describe().contains("replayed 4 blocks"), replay.describe());
	}

	@Test
	@DisplayName("the miner is paid out of the pool, and the pool is shorter by exactly that")
	void theReward_comesOutOfThePool()
	{
		Replay replay = Replay.verify(aChain(new ArrayList<>()));

		assertEquals(TestChains.rewardOfBlock(2).plus(TestChains.rewardOfBlock(3)),
			replay.finalState().balanceOf(minerKey()), "blocks 2 and 3, two rewards");
		assertEquals(
			Emission.MINING_POOL.minus(TestChains.rewardOfBlock(0))
				.minus(TestChains.rewardOfBlock(1)).minus(TestChains.rewardOfBlock(2))
				.minus(TestChains.rewardOfBlock(3)),
			replay.finalState().balanceOf(ChainState.POOL),
			"four blocks, the genesis block included, four rewards out of the pool");
	}

	@Test
	@DisplayName("the genesis reward is burned, and block 1 pays the first reward anybody holds")
	void theGenesisReward_isBurned_andBlockOnePaysTheHolder()
	{
		Replay replay = Replay.verify(aChain(new ArrayList<>()));

		assertEquals(Emission.FIRST_REWARD, replay.finalState().balanceOf(Genesis.NOBODY),
			"the genesis block pays the ordinary reward, to the burn account (#111, #148)");
		assertEquals(TestChains.rewardOfBlock(1), replay.finalState().balanceOf(holderKey()));
	}

	@Test
	@DisplayName("a block that pays somebody else is not the block that was mined")
	void aBlockPayingSomebodyElse_isRefused()
	{
		List<BlockBody> chain = new ArrayList<>(aChain(new ArrayList<>()));
		chain.set(2, paying(chain.get(2), Bytes.of("somebody else".getBytes())));

		ChainRejected refused = assertThrows(ChainRejected.class, () -> Replay.verify(chain));

		assertTrue(refused.getMessage().matches("block 2 is not mined.*|block 3 names .*"),
			refused.getMessage());
	}

	@Test
	@DisplayName("a genesis block that pays anybody but the burn account is refused")
	void aGenesisAllocatingToSomebodyElse_isRefused()
	{
		List<BlockBody> chain = new ArrayList<>(aChain(new ArrayList<>()));
		chain.set(0, paying(chain.get(0), minerKey()));

		ChainRejected refused = assertThrows(ChainRejected.class, () -> Replay.verify(chain));

		assertTrue(refused.getMessage().startsWith("block 0 pays its reward to " + minerKey()),
			refused.getMessage());
	}

	@Test
	@DisplayName("a tampered transfer is refused, and the reason names the signature")
	void aTamperedTransfer_isRefused()
	{
		SignedTransaction honest = aTransferOf(0L, Amount.ofLeth(5L));
		TransactionBody tampered = new TransactionBody(honest.body().chainIdentifier(),
			honest.body().nonce(), honest.body().sender(), honest.body().recipient(),
			Amount.ofLeth(500L), honest.body().fee(), honest.body().memo());
		List<BlockBody> chain = aChain(
			List.of(new SignedTransaction(tampered, honest.suite(), honest.signature())));

		ChainRejected refused = assertThrows(ChainRejected.class, () -> Replay.verify(chain));

		assertTrue(refused.getMessage().contains("signature"), refused.getMessage());
	}

	@Test
	@DisplayName("a block that was not mined is refused, with both numbers in the reason")
	void anUnminedBlock_isRefused()
	{
		BlockBody genesis = anUnminedGenesis();

		ChainRejected refused = assertThrows(ChainRejected.class,
			() -> Replay.verify(List.of(genesis)));

		assertTrue(refused.getMessage().contains("not mined"), refused.getMessage());
		assertTrue(refused.getMessage().contains("asks for " + DifficultyRule.MINIMUM),
			refused.getMessage());
	}

	@Test
	@DisplayName("a block of difficulty 0 is refused: the rule, not the miner, says how hard")
	void aBlockOfDifficultyZero_isRefused()
	{
		BlockBody genesis = Blocks
			.mine(new BlockBody(Chain.TEST_IDENTIFIER, 0L, Bytes.of(new byte[32]), Genesis.NOBODY,
				new ArrayList<>(), 1_759_000_000_000L, 0, "no work at all"), 1L)
			.orElseThrow();

		ChainRejected refused = assertThrows(ChainRejected.class,
			() -> Replay.verify(List.of(genesis)));

		assertTrue(refused.getMessage().contains("declares difficulty 0"), refused.getMessage());
		assertTrue(refused.getMessage().contains("requires 8"), refused.getMessage());
	}

	@Test
	@DisplayName("a timestamp that is not after the median of the ones before is refused")
	void aBackdatedBlock_isRefused()
	{
		BlockBody genesis = aChain(new ArrayList<>()).getFirst();
		BlockBody backdated = Blocks.mine(new BlockBody(Chain.TEST_IDENTIFIER, 1L,
			Blocks.hashOf(genesis), minerKey(), new ArrayList<>(), genesis.timestamp(),
			DifficultyRule.MINIMUM, "same time as genesis"), 1_000_000L).orElseThrow();

		ChainRejected refused = assertThrows(ChainRejected.class,
			() -> Replay.verify(List.of(genesis, backdated)));

		assertTrue(refused.getMessage().contains("median"), refused.getMessage());
	}

	@Test
	@DisplayName("after thirty blocks at a second each, block 30 has to be two bits harder")
	void theRetarget_isEnforced()
	{
		List<BlockBody> fast = new ArrayList<>();
		for (int height = 0; height < DifficultyRule.INTERVAL; height++)
		{
			fast.add(mined(fast, height, DifficultyRule.MINIMUM));
		}
		List<BlockBody> unchanged = new ArrayList<>(fast);
		unchanged.add(mined(fast, DifficultyRule.INTERVAL, DifficultyRule.MINIMUM));
		List<BlockBody> retargeted = new ArrayList<>(fast);
		retargeted.add(mined(fast, DifficultyRule.INTERVAL, DifficultyRule.MINIMUM + 2));

		ChainRejected refused = assertThrows(ChainRejected.class, () -> Replay.verify(unchanged));
		Replay replay = Replay.verify(retargeted);

		assertTrue(refused.getMessage().contains("block 30 declares difficulty 8"),
			refused.getMessage());
		assertTrue(refused.getMessage().contains("requires 10"), refused.getMessage());
		assertEquals(31L, replay.blocks(), replay.describe());
	}

	@Test
	@DisplayName("a block that names the wrong predecessor is refused")
	void aBrokenLink_isRefused()
	{
		List<BlockBody> chain = aChain(new ArrayList<>());
		BlockBody second = chain.get(1);
		BlockBody detached = Blocks.mine(new BlockBody(second.chainIdentifier(), 1L,
			Bytes.of(new byte[32]), second.beneficiary(), second.transactions(), second.timestamp(),
			second.difficulty(), "a loose block"), 1_000_000L).orElseThrow();

		ChainRejected refused = assertThrows(ChainRejected.class,
			() -> Replay.verify(List.of(chain.get(0), detached)));

		assertTrue(refused.getMessage().contains("previous hash"), refused.getMessage());
	}

	@Test
	@DisplayName("a block that names its predecessor but claims a height past its place is refused, naming both")
	void aBlockClaimingAnotherHeight_isRefused()
	{
		List<BlockBody> chain = aChain(new ArrayList<>());
		BlockBody second = chain.get(1);
		BlockBody skipping = Blocks.mine(new BlockBody(second.chainIdentifier(), 2L,
			Blocks.hashOf(chain.get(0)), second.beneficiary(), second.transactions(),
			second.timestamp(), second.difficulty(), "a block that skips one"), 1_000_000L)
			.orElseThrow();

		ChainRejected refused = assertThrows(ChainRejected.class,
			() -> Replay.verify(List.of(chain.get(0), skipping)));

		assertTrue(refused.getMessage().contains("block 1 claims height 2"), refused.getMessage());
	}

	@Test
	@DisplayName("a transfer replayed under the next nonce is refused")
	void aReplayedTransfer_isRefused()
	{
		SignedTransaction once = aTransferOf(0L, Amount.ofLeth(5L));
		List<BlockBody> chain = aChain(List.of(once, once));

		ChainRejected refused = assertThrows(ChainRejected.class, () -> Replay.verify(chain));

		assertTrue(refused.getMessage().contains("nonce"), refused.getMessage());
	}

	@Test
	@DisplayName("a transfer of more than the account holds is refused")
	void anOverdraft_isRefused()
	{
		List<BlockBody> chain = aChain(List.of(aTransferOf(0L, Emission.GENESIS_SUPPLY)));

		ChainRejected refused = assertThrows(ChainRejected.class, () -> Replay.verify(chain));

		assertTrue(refused.getMessage().contains("holding"), refused.getMessage());
	}

	/** A genesis block of the right difficulty whose hash happens not to meet it */
	private BlockBody anUnminedGenesis()
	{
		for (int attempt = 0;; attempt++)
		{
			BlockBody candidate = new BlockBody(Chain.TEST_IDENTIFIER, 0L, Bytes.of(new byte[32]),
				Genesis.NOBODY, new ArrayList<>(), 1_759_000_000_000L, DifficultyRule.MINIMUM,
				"nobody looked for this one #" + attempt);
			if (!Blocks.isMined(candidate))
			{
				return candidate;
			}
		}
	}

	/** The next block of a chain, one second after the one before, mined at a difficulty */
	private BlockBody mined(final List<BlockBody> before, final int height, final int difficulty)
	{
		Bytes previous = before.isEmpty()
			? Bytes.of(new byte[32])
			: Blocks.hashOf(before.getLast());
		Bytes beneficiary = before.isEmpty() ? Genesis.NOBODY : minerKey();
		return Blocks
			.mine(
				new BlockBody(Chain.TEST_IDENTIFIER, height, previous, beneficiary,
					new ArrayList<>(), 1_759_000_000_000L + 1_000L * height, difficulty, "fast"),
				1_000_000L)
			.orElseThrow();
	}
}
