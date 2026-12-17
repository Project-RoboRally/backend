package dk.dtu.roborally.engine.services;

import dk.dtu.roborally.engine.GameClock;
import dk.dtu.roborally.engine.SystemGameClock;
import dk.dtu.roborally.engine.activation.Priority;
import dk.dtu.roborally.engine.activation.RoundActivator;
import dk.dtu.roborally.engine.publishers.GameEventPublisher;
import dk.dtu.roborally.engine.upgrades.ProgrammingUpgrades;
import dk.dtu.roborally.enums.GameStatus;
import dk.dtu.roborally.enums.Phase;
import dk.dtu.roborally.enums.UpgradeType;
import dk.dtu.roborally.exceptions.game.GameNotFoundException;
import dk.dtu.roborally.models.cards.ProgrammableCard;
import dk.dtu.roborally.models.cards.ProgrammingCard;
import dk.dtu.roborally.models.game.DecisionDeadline;
import dk.dtu.roborally.models.game.Game;
import dk.dtu.roborally.models.game.PendingChoice;
import dk.dtu.roborally.models.game.PlaybackTiming;
import dk.dtu.roborally.models.game.ProgrammingTimer;
import dk.dtu.roborally.models.game.Round;
import dk.dtu.roborally.models.game.RoundResult;
import dk.dtu.roborally.models.lobby.GameLobby;
import dk.dtu.roborally.models.player.Player;
import dk.dtu.roborally.models.player.PlayerMat;
import dk.dtu.roborally.repository.GameRepository;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Service for logic about a game. Everything that changes a game is
 * synchronized, so two players acting at once, or the programming timer running
 * out, can not change a game at the same time.
 *
 * @author Elias, Nicoleta, Matthias, Sebastian, Victor
 */
public class GameService {

	private static final Duration UPGRADE_LIMIT = Duration.ofSeconds(15);
	private static final Duration CHOICE_LIMIT = Duration.ofSeconds(10);

	private final GameRepository gameRepository;
	private final GameEventPublisher gameEventPublisher;
	private final RoundActivator roundActivator;
	private final GameClock clock;

	public GameService(GameRepository gameRepository,
			GameEventPublisher gameEventPublisher) {
		this(gameRepository, gameEventPublisher, new SystemGameClock());
	}

	public GameService(GameRepository gameRepository,
			GameEventPublisher gameEventPublisher, GameClock clock) {
		this.gameRepository = gameRepository;
		this.gameEventPublisher = gameEventPublisher;
		this.roundActivator = new RoundActivator(gameEventPublisher);
		this.clock = clock;
	}

	public Game getGame(String gameId) {
		return gameRepository.getById(gameId)
				.orElseThrow(() -> new GameNotFoundException(gameId));
	}

	public GameStatus getStatus(String gameId) {
		return getGame(gameId).getGameStatus();
	}

	public synchronized List<String> activePlayerNames(String gameId) {
		Game game = getGame(gameId);
		return game.getPlayersInGame().stream()
				.filter(player -> !game.isPendingRemoval(player.getId()))
				.map(player -> player.getUser().getUsername()).toList();
	}

	/**
	 * Changes the status of a game and notifies subscribers. Does nothing if
	 * the game already has the given status.
	 */
	public synchronized Game updateStatus(String gameId, GameStatus newStatus) {
		Game game = getGame(gameId);

		if (game.getGameStatus() == newStatus) {
			return game;
		}

		game.setGameStatus(newStatus);
		if (newStatus == GameStatus.FINISHED) {
			game.getCurrentRound().setDecisionDeadline(null);
		}
		gameRepository.update(game);
		gameEventPublisher.publishStatus(game);
		return game;
	}

	public Game finishGame(String gameId) {
		return updateStatus(gameId, GameStatus.FINISHED);
	}

	/**
	 * Registers a game that a lobby has just created and notifies the game's
	 * subscribers. The board message includes each robot on its starting space.
	 * Validation already happened in GameLobby.startGame().
	 */
	public synchronized void startGame(Game game) {
		startUpgradePhase(game, clock.now());
		gameRepository.add(game);
		scheduleDecision(game);
		gameEventPublisher.publishBoard(game);
		gameEventPublisher.publishGameStarted(game);
	}

	/**
	 * Stores this player's five-card program, given as card names. When every
	 * player has submitted, activation starts, see {@link #continueActivation}.
	 * A finished game rejects further programs. Returns false while the round
	 * is still waiting for programs.
	 */
	public synchronized boolean submitProgram(String gameId, String username,
			List<String> registers) {
		Game game = getGame(gameId);
		if (game.getGameStatus() == GameStatus.FINISHED) {
			throw new IllegalStateException("The game has already finished.");
		}
		requirePhase(game, Phase.PROGRAMMING);
		findPlayer(game, username).getPlayerMat().programCards(registers);

		boolean everyoneSubmitted = game.getPlayersInGame().stream()
				.allMatch(player -> player.getPlayerMat().isSubmitted());
		if (!everyoneSubmitted) {
			startTimer(game);
			gameRepository.update(game);
			return false;
		}

		startActivation(game);
		return true;
	}

	/**
	 * Puts a card from the hand in a register while programming. It stays there
	 * if the timer runs out, and when the page is reloaded.
	 */
	public synchronized void placeCard(String gameId, String username,
			int register, String card) {
		Game game = getGame(gameId);
		requirePhase(game, Phase.PROGRAMMING);
		findPlayer(game, username).getPlayerMat().placeCard(register, card);
		gameRepository.update(game);
	}

	/** Takes a placed card back to the hand while programming. */
	public synchronized void removeCard(String gameId, String username,
			int register) {
		Game game = getGame(gameId);
		requirePhase(game, Phase.PROGRAMMING);
		findPlayer(game, username).getPlayerMat().removeCard(register);
		gameRepository.update(game);
	}

	/**
	 * Saves a draft as one operation relative to timer expiry and submission.
	 */
	public synchronized List<ProgrammableCard> saveProgramDraft(String gameId,
			String username, int roundNumber, List<String> registers) {
		Game game = getGame(gameId);
		requirePhase(game, Phase.PROGRAMMING);
		Round round = game.getCurrentRound();
		Instant now = clock.now();
		if (game.getGameStatus() == GameStatus.FINISHED
				|| round.getNumber() != roundNumber
				|| round.getTimer().getEndsAt().filter(end -> !end.isAfter(now))
						.isPresent()) {
			throw new IllegalStateException(
					"Programming for this round has ended");
		}
		PlayerMat mat = findPlayer(game, username).getPlayerMat();
		mat.saveDraft(registers);
		gameRepository.update(game);
		return List.copyOf(mat.getHand());
	}

	/**
	 * The first program in starts the 30 second timer for everyone else. When
	 * it runs out, see {@link #programmingTimeUp}.
	 */
	private void startTimer(Game game) {
		ProgrammingTimer timer = game.getCurrentRound().getTimer();
		if (!timer.start(clock.now())) {
			return;
		}
		Instant endsAt = timer.getEndsAt().orElseThrow();
		String gameId = game.getGameID();
		clock.schedule(endsAt, () -> programmingTimeUp(gameId, endsAt));
		gameEventPublisher.publishTimerStarted(game);
	}

	/**
	 * Programming time is up. Anyone still programming has their hand discarded
	 * and their registers filled from the top of their deck, then the round
	 * runs. Does nothing if this timer is not the running one anymore, like
	 * when everyone submitted in time.
	 */
	public synchronized void programmingTimeUp(String gameId, Instant endsAt) {
		Game game = getGame(gameId);
		Round round = game.getCurrentRound();
		if (round.getCurrentPhase() != Phase.PROGRAMMING
				|| !round.getTimer().getEndsAt().equals(Optional.of(endsAt))) {
			return;
		}
		for (Player player : game.getPlayersInGame()) {
			if (!player.getPlayerMat().isSubmitted()) {
				player.getPlayerMat().fillRegistersFromDeck();
			}
		}
		startActivation(game);
	}

	/**
	 * Restores programming timers and gives each pending decision a fresh
	 * response window. Players could not answer during server downtime.
	 */
	public synchronized void resumeTimers(List<GameLobby> lobbies) {
		for (GameLobby lobby : lobbies) {
			if (!lobby.isGameStarted()) {
				continue;
			}
			String gameId = lobby.getGameId();
			gameRepository.getById(gameId).ifPresent(this::resumeTimers);
		}
	}

	private void resumeTimers(Game game) {
		if (game.getGameStatus() != GameStatus.IN_PROGRESS) {
			return;
		}
		Round round = game.getCurrentRound();
		round.getTimer().getEndsAt().ifPresent(endsAt -> clock.schedule(endsAt,
				() -> programmingTimeUp(game.getGameID(), endsAt)));
		Duration limit = switch (round.getCurrentPhase()) {
			case UPGRADE ->
				game.getCurrentBuyer().isPresent() ? UPGRADE_LIMIT : null;
			case ACTIVATION ->
				round.getPendingChoice().isPresent() ? choiceLimit(game) : null;
			default -> null;
		};
		if (limit != null) {
			beginDecision(game, limit);
			gameRepository.update(game);
			scheduleDecision(game);
		}
	}

	private void beginDecision(Game game, Duration limit) {
		beginDecision(game, limit, clock.now());
	}

	private void beginDecision(Game game, Duration limit, Instant startsAt) {
		Instant start = startsAt.truncatedTo(ChronoUnit.MILLIS);
		game.getCurrentRound().setDecisionDeadline(
				new DecisionDeadline(start, start.plus(limit)));
	}

	private void scheduleDecision(Game game) {
		DecisionDeadline deadline = game.getCurrentRound()
				.getDecisionDeadline();
		clock.schedule(deadline.endsAt(),
				() -> decisionTimeUp(game.getGameID(), deadline));
	}

	private synchronized void decisionTimeUp(String gameId,
			DecisionDeadline deadline) {
		Game game = gameRepository.getById(gameId).orElse(null);
		if (game == null || game.getGameStatus() != GameStatus.IN_PROGRESS
				|| !deadline
						.equals(game.getCurrentRound().getDecisionDeadline())) {
			return;
		}
		switch (game.getCurrentRound().getCurrentPhase()) {
			case UPGRADE -> endUpgradeTurn(game);
			case ACTIVATION -> game.getCurrentRound().getPendingChoice()
					.ifPresent(choice -> answerChoice(game, choice.playerId(),
							defaultAnswer(choice)));
			default -> {
			}
		}
	}

	private String defaultAnswer(PendingChoice choice) {
		return switch (choice.type()) {
			case REGISTER_UPGRADE, TURN_UPGRADE, WEAPON_UPGRADE -> "NONE";
			case TELEPORT -> "NO";
			case SIDE_ARMS -> "FORWARD";
			case MOVE_ONE -> "MOVE_1";
			default -> {
				List<String> options = choice.options().stream()
						.filter(option -> !option.equals("NONE")).toList();
				yield options.isEmpty()
						? choice.options().getFirst()
						: options.get(ThreadLocalRandom.current()
								.nextInt(options.size()));
			}
		};
	}

	private Duration choiceLimit(Game game) {
		return game.getCurrentRound().getPendingChoice()
				.filter(choice -> game.isPendingRemoval(choice.playerId()))
				.isPresent() ? Duration.ZERO : CHOICE_LIMIT;
	}

	private void requireOpenDecision(Game game, String decisionId) {
		DecisionDeadline deadline = game.getCurrentRound()
				.getDecisionDeadline();
		boolean stale = decisionId != null
				&& (deadline == null || !decisionId.equals(deadline.id()));
		boolean outOfTime = deadline != null
				&& !clock.now().isBefore(deadline.endsAt());
		if (game.getGameStatus() != GameStatus.IN_PROGRESS || stale
				|| outOfTime) {
			throw new IllegalStateException("That decision has expired.");
		}
		if (deadline != null && clock.now().isBefore(deadline.startsAt())) {
			throw new IllegalStateException(
					"Wait for the current animation to finish.");
		}
	}

	private void startActivation(Game game) {
		game.getCurrentRound().getTimer().stop();
		game.getCurrentRound().setCurrentPhase(Phase.ACTIVATION);
		continueActivation(game);
	}

	/**
	 * Answers the choice activation is waiting on, then carries on with the
	 * round.
	 */
	public void makeChoice(String gameId, String username, String choice) {
		makeChoice(gameId, username, choice, null);
	}

	public synchronized void makeChoice(String gameId, String username,
			String choice, String decisionId) {
		Game game = getGame(gameId);
		requirePhase(game, Phase.ACTIVATION);
		requireOpenDecision(game, decisionId);
		answerChoice(game, findPlayer(game, username).getId(), choice);
	}

	private void answerChoice(Game game, String playerId, String choice) {
		game.getCurrentRound().answer(playerId, choice);
		game.getCurrentRound().setDecisionDeadline(null);
		continueActivation(game);
	}

	/**
	 * Runs activation until it is done or waits on a choice. Once the round is
	 * over the mats are cleared and the next round starts, unless someone won.
	 */
	private void continueActivation(Game game) {
		RoundResult result = activateRound(game);
		long playbackMillis = PlaybackTiming.durationMillis(result);
		Instant playbackEndsAt = clock.now().truncatedTo(ChronoUnit.MILLIS)
				.plusMillis(playbackMillis);
		if (playbackMillis > 0) {
			result = result.endingPlaybackAt(playbackEndsAt.toEpochMilli());
		}
		if (game.getCurrentRound().isActivating()) {
			beginDecision(game, choiceLimit(game), playbackEndsAt);
			gameRepository.update(game);
			scheduleDecision(game);
			// One message: keep revealed registers + steps, and the pending
			// choice
			gameEventPublisher.publishChoiceRequired(game, result);
			return;
		}

		int kicked = game.applyPendingKicks();
		if (kicked > 0 && game.getPlayersInGame().size() <= 1) {
			finishGame(game,
					game.getPlayersInGame().stream().findFirst().orElse(null),
					result);
			return;
		}

		for (Player player : game.getPlayersInGame()) {
			player.getPlayerMat().clearProgram();
		}
		gameEventPublisher.publishRound(game, result);
		if (game.getGameStatus() == GameStatus.FINISHED) {
			game.getCurrentRound().setCurrentPhase(Phase.ENDED);
			gameRepository.update(game);
			return;
		}
		startUpgradePhase(game, playbackEndsAt);
		gameRepository.update(game);
		scheduleDecision(game);
		gameEventPublisher.publishRoundStarted(game);
	}

	/**
	 * Same as {@link #buyUpgrade(String, String, UpgradeType, UpgradeType)}
	 * with a free slot.
	 */
	public void buyUpgrade(String gameId, String username, UpgradeType type) {
		buyUpgrade(gameId, username, type, null);
	}

	/**
	 * Buys an upgrade for the player whose turn it is. Routines go straight to
	 * the player's discard pile, anything else gets installed. With all three
	 * slots of that kind taken, replacing names the installed upgrade it
	 * replaces, which is gone after.
	 */
	public void buyUpgrade(String gameId, String username, UpgradeType type,
			UpgradeType replacing) {
		buyUpgrade(gameId, username, type, replacing, null);
	}

	public synchronized void buyUpgrade(String gameId, String username,
			UpgradeType type, UpgradeType replacing, String decisionId) {
		Game game = upgradeGame(gameId);
		requireOpenDecision(game, decisionId);
		Player player = currentBuyer(game, username);

		if (player.getEnergy() < type.getCost()) {
			throw new IllegalArgumentException("Not enough energy for " + type);
		}
		if (game.getUpgradeShop().getCards().stream()
				.noneMatch(card -> card.getType() == type)) {
			throw new IllegalArgumentException(
					"Upgrade is not in the shop: " + type);
		}
		if (type.isRoutine()) {
			player.getPlayerMat()
					.addToDiscardPile(new ProgrammingCard(type.getRoutine()));
		} else {
			player.getUpgrades().install(type, replacing);
		}
		game.getUpgradeShop().buy(type);
		player.spendEnergy(type.getCost());
		endUpgradeTurn(game);
	}

	/**
	 * Uses one of the player's upgrades while they program. The player gets
	 * their changed hand back in an UPGRADE_USED message.
	 */
	public synchronized void useUpgrade(String gameId, String username,
			UpgradeType type, List<String> cards) {
		Game game = getGame(gameId);
		requirePhase(game, Phase.PROGRAMMING);
		Player player = findPlayer(game, username);
		if (player.getPlayerMat().isSubmitted()) {
			throw new IllegalStateException(
					"Program has already been submitted");
		}
		ProgrammingUpgrades.use(game, player, type,
				cards == null ? List.of() : cards);
		gameRepository.update(game);
		gameEventPublisher.publishUpgradeUsed(game);
	}

	/** The cards owed after a Memory Swap go back on top of the deck. */
	public synchronized void putBackCards(String gameId, String username,
			List<String> cards) {
		Game game = getGame(gameId);
		requirePhase(game, Phase.PROGRAMMING);
		Player player = findPlayer(game, username);
		if (player.getPlayerMat().getCardsToPutBack() == 0) {
			throw new IllegalStateException("No cards to put back");
		}
		player.getPlayerMat().putOnTopOfDeck(cards);
		gameRepository.update(game);
		gameEventPublisher.publishUpgradeUsed(game);
	}

	/** Passes on buying an upgrade this round. */
	public void skipUpgrade(String gameId, String username) {
		skipUpgrade(gameId, username, null);
	}

	public synchronized void skipUpgrade(String gameId, String username,
			String decisionId) {
		Game game = upgradeGame(gameId);
		requireOpenDecision(game, decisionId);
		currentBuyer(game, username);
		endUpgradeTurn(game);
	}

	private Game upgradeGame(String gameId) {
		Game game = getGame(gameId);
		requirePhase(game, Phase.UPGRADE);
		return game;
	}

	private Player currentBuyer(Game game, String username) {
		Player player = findPlayer(game, username);
		if (game.getCurrentBuyer().orElse(null) != player) {
			throw new IllegalStateException(
					"It is not your turn to buy: " + username);
		}
		return player;
	}

	private void endUpgradeTurn(Game game) {
		game.endUpgradeTurn();
		if (game.getCurrentBuyer().isPresent()) {
			beginDecision(game, UPGRADE_LIMIT);
			gameRepository.update(game);
			scheduleDecision(game);
			gameEventPublisher.publishUpgradeTurn(game);
			return;
		}
		startProgrammingPhase(game);
		gameRepository.update(game);
		gameEventPublisher.publishProgrammingStarted(game);
	}

	/**
	 * Refills the shop and lets players buy in priority antenna order.
	 */
	private void startUpgradePhase(Game game, Instant startsAt) {
		List<Player> order = Priority.order(game);

		game.getCurrentRound().beginNext();
		game.getCurrentRound().setCurrentPhase(Phase.UPGRADE);
		game.getPlayersInGame()
				.forEach(player -> player.getUpgrades().newRound());
		game.getUpgradeShop().refill(order.size());
		game.setUpgradeOrder(order);
		beginDecision(game, UPGRADE_LIMIT, startsAt);
	}

	private void startProgrammingPhase(Game game) {
		game.getCurrentRound().setDecisionDeadline(null);
		game.getCurrentRound().setCurrentPhase(Phase.PROGRAMMING);
		for (Player player : game.getPlayersInGame()) {
			player.getPlayerMat()
					.drawHand(ProgrammingUpgrades.handSize(player));
		}
	}

	private void requirePhase(Game game, Phase phase) {
		if (game.getCurrentRound().getCurrentPhase() != phase) {
			throw new IllegalStateException(
					"The game is not in the " + phase + " phase.");
		}
	}

	/** Runs the activation phase of the round. */
	RoundResult activateRound(Game game) {
		return roundActivator.activate(game);
	}

	/**
	 * Votes an offline player out. During activation the robot stays until the
	 * round is over, so the rest of the round can run as usual. If only one
	 * player is left afterwards, they win.
	 */
	public synchronized void kickPlayer(String gameId, String username) {
		Game game = getGame(gameId);
		if (game.getGameStatus() == GameStatus.FINISHED) {
			throw new IllegalStateException("The game has already finished.");
		}
		removePlayer(game, findPlayer(game, username));
	}

	/** Leaves the match for the authenticated player. Safe to retry. */
	public synchronized void leaveGame(String gameId, String username) {
		Game game = getGame(gameId);
		if (game.getGameStatus() != GameStatus.IN_PROGRESS) {
			return;
		}
		game.getPlayersInGame().stream()
				.filter(player -> player.getUser().getUsername()
						.equals(username))
				.filter(player -> !game.isPendingRemoval(player.getId()))
				.findFirst().ifPresent(player -> removePlayer(game, player));
	}

	private void removePlayer(Game game, Player player) {
		if (game.getCurrentRound().getCurrentPhase() == Phase.ACTIVATION
				&& game.getCurrentRound().isActivating()) {
			game.queueKick(player);
			Round round = game.getCurrentRound();
			boolean needsChoice = round.getPendingChoice()
					.filter(choice -> choice.playerId().equals(player.getId()))
					.isPresent();
			if (needsChoice) {
				DecisionDeadline previous = round.getDecisionDeadline();
				Instant now = clock.now();
				Instant startsAt = previous != null
						&& previous.startsAt().isAfter(now)
								? previous.startsAt()
								: now;
				beginDecision(game, Duration.ZERO, startsAt);
			}
			gameRepository.update(game);
			if (needsChoice) {
				scheduleDecision(game);
			}
			return;
		}
		boolean kickedBuyer = game.getCurrentBuyer().orElse(null) == player;
		game.removePlayer(player);
		afterKick(game, kickedBuyer);
	}

	private void afterKick(Game game, boolean kickedBuyer) {
		List<Player> remaining = List.copyOf(game.getPlayersInGame());
		if (remaining.size() <= 1) {
			finishGame(game, remaining.stream().findFirst().orElse(null),
					RoundResult.NONE);
			return;
		}
		Round round = game.getCurrentRound();
		switch (round.getCurrentPhase()) {
			case PROGRAMMING -> {
				boolean everyoneSubmitted = remaining.stream()
						.allMatch(left -> left.getPlayerMat().isSubmitted());
				if (everyoneSubmitted) {
					startActivation(game);
				} else {
					gameRepository.update(game);
					gameEventPublisher.publishProgrammingStarted(game);
				}
			}
			case UPGRADE -> {
				if (game.getCurrentBuyer().isEmpty()) {
					startProgrammingPhase(game);
					gameRepository.update(game);
					gameEventPublisher.publishProgrammingStarted(game);
				} else {
					if (kickedBuyer) {
						DecisionDeadline previous = round.getDecisionDeadline();
						Instant now = clock.now();
						beginDecision(game, UPGRADE_LIMIT,
								previous != null
										&& previous.startsAt().isAfter(now)
												? previous.startsAt()
												: now);
					}
					gameRepository.update(game);
					if (kickedBuyer) {
						scheduleDecision(game);
					}
					gameEventPublisher.publishUpgradeTurn(game);
				}
			}
			default -> {
				gameRepository.update(game);
				gameEventPublisher.publishBoard(game);
			}
		}
	}

	private void finishGame(Game game, Player winner, RoundResult result) {
		game.setWinner(winner);
		game.setGameStatus(GameStatus.FINISHED);
		game.getCurrentRound().setDecisionDeadline(null);
		game.getCurrentRound().setCurrentPhase(Phase.ENDED);
		gameRepository.update(game);
		gameEventPublisher.publishStatus(game);
		gameEventPublisher.publishRound(game, result);
	}

	private Player findPlayer(Game game, String username) {
		for (Player player : game.getPlayersInGame()) {
			if (player.getUser().getUsername().equals(username)
					&& !game.isPendingRemoval(player.getId())) {
				return player;
			}
		}
		throw new IllegalArgumentException(
				"Player is not in this game: " + username);
	}

}
