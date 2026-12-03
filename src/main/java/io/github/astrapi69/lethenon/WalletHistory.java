package io.github.astrapi69.lethenon;

import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Everything that moved money into or out of a wallet, worked out from the chain it holds and the
 * transfers waiting next to it, and asked of nobody (#266).
 * <p>
 * The same promise as {@link WalletScan}: a wallet that asks a server for its history tells that
 * server which keys belong to one person, so the history is computed from the blocks the caller
 * already holds. A chain that does not replay has no history at all - {@link Replay} throws and
 * this method does not catch it.
 * <p>
 * The spending keys are not parameters. The accounts are named by their public keys, and the
 * payments to the wallet's one-time destinations are recognised with the view private key alone, so
 * a history can be worked out where the keys that move money never go.
 * <p>
 * The movements in blocks add up to what the wallet holds: {@link #balance()} equals what the
 * replayed state holds on the wallet's accounts and on its recognised one-time destinations. A
 * waiting movement is not counted, because no block has accepted it yet.
 *
 * @param movements
 *            the wallet's movements, in the order the chain carries them, a block's reward after
 *            its transfers, then the waiting ones in the order they were given
 * @param blocksRead
 *            how many blocks were replayed and read
 * @param transactionsRead
 *            how many transfers in blocks were looked at, the wallet's and everybody else's
 * @param waitingRead
 *            how many waiting transfers were looked at
 */
public record WalletHistory(List<Movement> movements, long blocksRead, long transactionsRead,
	long waitingRead) {

	/** The height and the time of a movement that no block holds yet */
	public static final long WAITING = -1L;

	/**
	 * Whether money came to the wallet, left it, or moved between two of its own keys
	 */
	public enum Direction
	{
		/** Money came to one of the wallet's keys from a key that is not the wallet's */
		IN,
		/** Money left one of the wallet's keys for a key that is not the wallet's */
		OUT,
		/**
		 * Money moved from one of the wallet's keys to another of its keys: a sweep, or a transfer
		 * between its accounts. Only the fee leaves the wallet
		 */
		WITHIN
	}

	/**
	 * What kind of movement it was
	 */
	public enum Kind
	{
		/** A transfer to an account, a direct destination */
		TRANSFER,
		/** A payment to a one-time destination, made for somebody's published address */
		ONE_TIME_PAYMENT,
		/** What was paid to one of the wallet's one-time destinations, moved onto its account */
		SWEEP,
		/** The reward of a block that names one of the wallet's keys as its beneficiary */
		BLOCK_REWARD
	}

	/**
	 * One movement of the wallet's money
	 *
	 * @param height
	 *            the block it is in, or {@link WalletHistory#WAITING} while no block holds it
	 * @param timestamp
	 *            when that block was made, milliseconds since the epoch, or
	 *            {@link WalletHistory#WAITING}
	 * @param direction
	 *            whether the money came in, went out, or moved within the wallet
	 * @param kind
	 *            the kind of movement
	 * @param amount
	 *            what the transfer carried, or what the block paid as its reward
	 * @param fee
	 *            what the wallet paid for it: the transfer's fee when the wallet sent it, zero for
	 *            money that came in
	 * @param counterparty
	 *            the other side: the sending key of money that came in, the recipient's key of
	 *            money that went out (for a one-time destination its key, since the published
	 *            address behind it is not in the chain), the key the money went to within the
	 *            wallet, and {@link ChainState#POOL} for a block reward, which is paid out of it
	 * @param memo
	 *            the memo signed with the transfer, empty for a block reward
	 */
	public record Movement(long height, long timestamp, Direction direction, Kind kind,
		Amount amount, Amount fee, Bytes counterparty, String memo) {

		/**
		 * A movement's parts, checked before the movement exists
		 *
		 * @throws IllegalArgumentException
		 *             for a height below {@link WalletHistory#WAITING}, or a time given for a
		 *             waiting movement or missing for one in a block
		 */
		public Movement {
			if (height < WAITING)
			{
				throw new IllegalArgumentException(
					"a movement is in a block of height 0 or more, or waiting, unlike " + height);
			}
			if ((height == WAITING) != (timestamp == WAITING))
			{
				throw new IllegalArgumentException("a movement in block " + height
					+ " has the time of its block, and a waiting one has none, unlike "
					+ timestamp);
			}
		}

		/**
		 * Whether no block holds this movement yet
		 *
		 * @return true for a transfer that waits for a block
		 */
		public boolean waiting()
		{
			return height == WAITING;
		}

		/**
		 * What this movement took from the wallet: amount and fee for money that went out, the fee
		 * for money that moved within the wallet, nothing for money that came in
		 *
		 * @return what left the wallet with this movement
		 */
		public Amount taken()
		{
			return switch (direction)
			{
				case IN -> Amount.ZERO;
				case OUT -> amount.plus(fee);
				case WITHIN -> fee;
			};
		}

		/**
		 * What this movement gave the wallet: the amount of money that came in, nothing otherwise
		 *
		 * @return what came to the wallet with this movement
		 */
		public Amount given()
		{
			return direction == Direction.IN ? amount : Amount.ZERO;
		}
	}

	/**
	 * Keeps the movements as an unmodifiable copy, so a history cannot be changed after it was made
	 */
	public WalletHistory {
		movements = List.copyOf(movements);
	}

	/**
	 * Replays the chain and collects every movement of one wallet, then the waiting transfers that
	 * concern it
	 *
	 * @param chain
	 *            the blocks, genesis first
	 * @param waiting
	 *            the transfers signed and not yet in a block, as {@link ChainFile#readPending()}
	 *            reads them; one whose signature does not verify is left out
	 * @param accounts
	 *            the wallet's account keys, as {@link Wallet#spendKey(SignatureSuite)} gives them
	 * @param address
	 *            the wallet's published address, which its one-time destinations were made for
	 * @param viewPrivateKey
	 *            the private half of the wallet's view key, and nothing more
	 * @return the wallet's movements, and what was read to find them
	 * @throws ChainRejected
	 *             when the chain does not verify, in which case there is no history to report
	 */
	public static WalletHistory of(final List<BlockBody> chain,
		final List<SignedTransaction> waiting, final Collection<Bytes> accounts,
		final PublishedAddress address, final PrivateKey viewPrivateKey)
	{
		return of(chain, waiting, accounts, address, viewPrivateKey, ConsensusRules.LETHENON);
	}

	/**
	 * Works out a wallet's history under a given consensus rule; the public entry runs
	 * {@link ConsensusRules#LETHENON}, and this one exists so that a test can reach the tail of an
	 * emission that gets there in a few blocks, where a reward is partly minted
	 *
	 * @param chain
	 *            the blocks, genesis first
	 * @param waiting
	 *            the transfers signed and not yet in a block
	 * @param accounts
	 *            the wallet's account keys
	 * @param address
	 *            the wallet's published address
	 * @param viewPrivateKey
	 *            the private half of the wallet's view key
	 * @param rules
	 *            the rule the chain is replayed under
	 * @return the wallet's movements, and what was read to find them
	 * @throws ChainRejected
	 *             when the chain does not verify under the rule
	 */
	static WalletHistory of(final List<BlockBody> chain, final List<SignedTransaction> waiting,
		final Collection<Bytes> accounts, final PublishedAddress address,
		final PrivateKey viewPrivateKey, final ConsensusRules rules)
	{
		Replay.verify(chain, rules);
		Reader reader = new Reader(Set.copyOf(accounts), address, viewPrivateKey);
		ChainState state = new ChainState(rules);
		state.allocateGenesis(chain.getFirst());
		long transactions = 0L;
		for (BlockBody block : chain.subList(1, chain.size()))
		{
			Amount poolBefore = state.balanceOf(ChainState.POOL);
			Amount mintedBefore = state.minted();
			state.apply(block);
			for (SignedTransaction transaction : block.transactions())
			{
				transactions++;
				reader.read(transaction, block.height(), block.timestamp());
			}
			reader.reward(block, rewardOf(block, poolBefore, mintedBefore, state));
		}
		for (SignedTransaction transaction : waiting)
		{
			if (TransactionSigner.verify(transaction))
			{
				reader.read(transaction, WAITING, WAITING);
			}
		}
		return new WalletHistory(reader.movements, chain.size(), transactions, waiting.size());
	}

	/**
	 * What the movements in blocks gave the wallet
	 *
	 * @return the sum of the amounts that came in, block rewards included
	 */
	public Amount received()
	{
		Amount received = Amount.ZERO;
		for (Movement movement : movements)
		{
			if (!movement.waiting())
			{
				received = received.plus(movement.given());
			}
		}
		return received;
	}

	/**
	 * What the movements in blocks took from the wallet
	 *
	 * @return the sum of what went out, fees included, and of the fees paid within the wallet
	 */
	public Amount spent()
	{
		Amount spent = Amount.ZERO;
		for (Movement movement : movements)
		{
			if (!movement.waiting())
			{
				spent = spent.plus(movement.taken());
			}
		}
		return spent;
	}

	/**
	 * What the wallet holds by its history: what came in, less what left it
	 *
	 * @return the balance the movements in blocks add up to
	 */
	public Amount balance()
	{
		return received().minus(spent());
	}

	/**
	 * Says what was read as well as what was found, so a history that found nothing cannot be
	 * mistaken for a wallet nothing ever moved for
	 *
	 * @return the one-line report
	 */
	public String describe()
	{
		long inBlocks = movements.stream().filter(movement -> !movement.waiting()).count();
		return "read " + blocksRead + " blocks with " + transactionsRead + " transfers and "
			+ waitingRead + " waiting transfers, found " + inBlocks
			+ " movements of this wallet in blocks and " + (movements.size() - inBlocks)
			+ " waiting; received " + received() + " LETH, spent " + spent() + " LETH, holding "
			+ balance() + " LETH; nothing was asked of anybody";
	}

	/**
	 * What a block paid its beneficiary, read off the state rather than computed again: the pool
	 * paid out what it held before the block plus the block's fees less what it holds after, and
	 * the rest of the reward was minted
	 */
	private static Amount rewardOf(final BlockBody block, final Amount poolBefore,
		final Amount mintedBefore, final ChainState after)
	{
		Amount fees = Amount.ZERO;
		for (SignedTransaction transaction : block.transactions())
		{
			fees = fees.plus(transaction.body().fee());
		}
		Amount fromPool = poolBefore.plus(fees).minus(after.balanceOf(ChainState.POOL));
		return fromPool.plus(after.minted().minus(mintedBefore));
	}

	/**
	 * Reads transfers in order and keeps the movements of one wallet. It learns the wallet's
	 * one-time destinations as payments to them appear, which is the order in which a destination
	 * can first hold money and then send it
	 */
	private static final class Reader
	{

		private final Set<Bytes> accounts;

		private final PublishedAddress address;

		private final PrivateKey viewPrivateKey;

		private final Set<Bytes> destinations = new HashSet<>();

		private final List<Movement> movements = new ArrayList<>();

		private Reader(final Set<Bytes> accounts, final PublishedAddress address,
			final PrivateKey viewPrivateKey)
		{
			this.accounts = accounts;
			this.address = address;
			this.viewPrivateKey = viewPrivateKey;
		}

		private void read(final SignedTransaction transaction, final long height,
			final long timestamp)
		{
			TransactionBody body = transaction.body();
			boolean fromOwn = isOwn(body.sender());
			boolean fromDestination = destinations.contains(body.sender());
			boolean toOwn = isOwnRecipient(body.recipient());
			if (!fromOwn && !toOwn)
			{
				return;
			}
			Direction direction = fromOwn ? toOwn ? Direction.WITHIN : Direction.OUT : Direction.IN;
			Kind kind = kindOf(body.recipient(), fromDestination, toOwn);
			movements.add(new Movement(height, timestamp, direction, kind, body.amount(),
				direction == Direction.IN ? Amount.ZERO : body.fee(),
				direction == Direction.IN ? body.sender() : body.recipient().key(), body.memo()));
		}

		private void reward(final BlockBody block, final Amount reward)
		{
			if (isOwn(block.beneficiary()))
			{
				movements.add(new Movement(block.height(), block.timestamp(), Direction.IN,
					Kind.BLOCK_REWARD, reward, Amount.ZERO, ChainState.POOL, ""));
			}
		}

		private Kind kindOf(final Destination recipient, final boolean fromDestination,
			final boolean toOwn)
		{
			if (!AddressScheme.DIRECT.equals(recipient.scheme()))
			{
				return Kind.ONE_TIME_PAYMENT;
			}
			return fromDestination && toOwn && accounts.contains(recipient.key())
				? Kind.SWEEP
				: Kind.TRANSFER;
		}

		private boolean isOwn(final Bytes key)
		{
			return accounts.contains(key) || destinations.contains(key);
		}

		/**
		 * Whether a transfer pays the wallet; a one-time destination made for its address is
		 * remembered, so that what it later sends counts as the wallet's own
		 */
		private boolean isOwnRecipient(final Destination recipient)
		{
			if (isOwn(recipient.key()))
			{
				return true;
			}
			if (OneTimeAddresses.belongsTo(recipient, address, viewPrivateKey))
			{
				destinations.add(recipient.key());
				return true;
			}
			return false;
		}
	}
}
