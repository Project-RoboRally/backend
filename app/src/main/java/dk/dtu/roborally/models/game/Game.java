package dk.dtu.roborally.models.game;

import dk.dtu.roborally.enums.GameStatus;
import dk.dtu.roborally.models.board.Board;
import dk.dtu.roborally.models.player.Player;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Represents an active or pending Robo Rally game. Holds the players, board,
 * shared game cards (like damage cards) and current game status
 *
 * @author Elias, Matthias, August, Sebastian
 */
public class Game {

	@Getter
	private final String gameID;
	@Getter
	private final Set<Player> playersInGame;
	@Getter
	@Setter
	private GameStatus gameStatus = GameStatus.IN_PROGRESS;
	@Getter
	@Setter
	private Player winner;
	@Getter
	private final Board board;
	@Getter
	private Round currentRound = new Round();
	@Getter
	private final UpgradeShop upgradeShop = new UpgradeShop();
	@Getter
	private final DamagePiles damagePiles = new DamagePiles();
	private final Deque<Player> upgradeOrder = new ArrayDeque<>();
	private final List<Player> pendingKicks = new ArrayList<>();

	public Game(String gameID, Board board, Set<Player> players) {
		this.gameID = gameID;
		this.board = board;
		this.playersInGame = players;
	}

	/** Sets who gets to buy an upgrade this round, first buyer first. */
	public void setUpgradeOrder(List<Player> players) {
		upgradeOrder.clear();
		upgradeOrder.addAll(players);
	}

	/** Buyers still waiting, current buyer first. */
	public List<Player> getUpgradeOrder() {
		return List.copyOf(upgradeOrder);
	}

	/** The player whose turn it is to buy, if the upgrade phase is running. */
	public Optional<Player> getCurrentBuyer() {
		return Optional.ofNullable(upgradeOrder.peekFirst());
	}

	public void endUpgradeTurn() {
		upgradeOrder.pollFirst();
	}

	public void removeFromUpgradeOrder(Player player) {
		upgradeOrder.removeIf(buyer -> buyer.getId().equals(player.getId()));
	}

	/**
	 * Remember to take this robot off after the current activation finishes, so
	 * the round can run with the usual player list.
	 */
	public void queueKick(Player player) {
		if (!pendingKicks.contains(player)) {
			pendingKicks.add(player);
		}
	}

	public List<Player> getPendingKicks() {
		return List.copyOf(pendingKicks);
	}

	public boolean isPendingRemoval(String playerId) {
		return pendingKicks.stream()
				.anyMatch(player -> player.getId().equals(playerId));
	}

	/** Takes queued robots out of the game. Returns how many were removed. */
	public int applyPendingKicks() {
		int removed = pendingKicks.size();
		for (Player player : List.copyOf(pendingKicks)) {
			removePlayer(player);
		}
		pendingKicks.clear();
		return removed;
	}

	/** Takes the player and their robot out of the game. */
	public void removePlayer(Player player) {
		playersInGame.remove(player);
		pendingKicks.remove(player);
		removeFromUpgradeOrder(player);
	}

	/** True if the game can not go on until the given player acts. */
	public boolean isWaitingOn(Player player) {
		if (gameStatus != GameStatus.IN_PROGRESS) {
			return false;
		}
		boolean mustChoose = currentRound.getPendingChoice()
				.map(choice -> choice.playerId().equals(player.getId()))
				.orElse(false);
		if (mustChoose) {
			return true;
		}
		return switch (currentRound.getCurrentPhase()) {
			case UPGRADE -> getCurrentBuyer()
					.map(buyer -> buyer.getId().equals(player.getId()))
					.orElse(false);
			case PROGRAMMING -> !player.getPlayerMat().isSubmitted();
			default -> false;
		};
	}
}
