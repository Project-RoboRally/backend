package dk.dtu.roborally.engine.services;

import dk.dtu.roborally.api.dto.CreateLobbyDTO;
import dk.dtu.roborally.engine.GameClock;
import dk.dtu.roborally.engine.publishers.GameEventPublisher;
import dk.dtu.roborally.enums.ChoiceType;
import dk.dtu.roborally.enums.CommandInstruction;
import dk.dtu.roborally.enums.GameStatus;
import dk.dtu.roborally.enums.Phase;
import dk.dtu.roborally.enums.UpgradeType;
import dk.dtu.roborally.models.User;
import dk.dtu.roborally.models.cards.ProgrammingCard;
import dk.dtu.roborally.models.game.AnimationCue;
import dk.dtu.roborally.models.game.DecisionDeadline;
import dk.dtu.roborally.models.game.Game;
import dk.dtu.roborally.models.game.PlaybackTiming;
import dk.dtu.roborally.models.game.RoundResult;
import dk.dtu.roborally.models.game.RoundResult.PlayedCard;
import dk.dtu.roborally.models.game.RoundResult.RegisterReveal;
import dk.dtu.roborally.models.lobby.GameLobby;
import dk.dtu.roborally.models.player.Player;
import dk.dtu.roborally.repository.inmemory.InMemoryGameRepository;
import dk.dtu.roborally.repository.inmemory.InMemoryLobbyRepository;
import dk.dtu.roborally.repository.inmemory.InMemoryUserRepository;
import dk.dtu.roborally.repository.sql.GameStateCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Exercises timed decisions, legal defaults, stale callbacks, and restart
 * recovery.
 *
 * @author Matthias
 */
class DecisionTimeoutTest {
	private static final Instant START = Instant.parse("2026-11-05T12:00:00Z");
	private final TestClock clock = new TestClock();
	private GameService games;
	private GameLobby lobby;
	private Game game;

	@BeforeEach
	void startMatch() {
		startMatchWith("Bob");
	}

	private void startMatchWith(String... players) {
		var users = new InMemoryUserRepository();
		users.add(new User("Alice"));
		games = new GameService(new InMemoryGameRepository(),
				mock(GameEventPublisher.class), clock);
		var lobbies = new LobbyService(new InMemoryLobbyRepository(), users,
				games);
		lobby = lobbies.createLobby(new CreateLobbyDTO("Lobby", "Alice"));
		for (String player : players) {
			users.add(new User(player));
			lobbies.joinLobby(lobby.getLobbyId(), player);
			lobbies.setReady(lobby.getLobbyId(), player, true);
		}
		lobbies.startGame(lobby.getLobbyId(), "Alice");
		game = games.getGame(lobby.getGameId());
	}

	@Test
	void leavingDuringProgrammingLetsTheSubmittedPlayersContinue() {
		startMatchWith("Bob", "Carol");
		beginProgramming();
		submitTurns("Bob", CommandInstruction.RIGHT_TURN);
		submitTurns("Carol", CommandInstruction.RIGHT_TURN);
		String id = game.getGameID();

		games.leaveGame(id, "Alice");
		games.leaveGame(id, "Alice");

		assertEquals(List.of("Bob", "Carol"),
				games.activePlayerNames(id).stream().sorted().toList());
		assertEquals(GameStatus.IN_PROGRESS, game.getGameStatus());
		assertEquals(Phase.UPGRADE, game.getCurrentRound().getCurrentPhase());
	}

	@Test
	void leavingWhileAChoiceIsPendingSurvivesRestart() {
		beginProgramming();
		submitTurns("Alice", 1, CommandInstruction.WEASEL_ROUTINE);
		submitTurns("Bob", CommandInstruction.RIGHT_TURN);
		var before = deadline();
		String id = game.getGameID();

		games.leaveGame(id, "Alice");

		assertEquals(before.startsAt(), deadline().endsAt());
		assertEquals(List.of("Bob"), games.activePlayerNames(id));
		var codec = new GameStateCodec();
		Game restored = codec.toGame(codec.toJson(game), lobby.getLevel(),
				lobby);
		var repository = new InMemoryGameRepository();
		repository.add(restored);
		var restartedClock = new TestClock();
		var restarted = new GameService(repository,
				mock(GameEventPublisher.class), restartedClock);
		restarted.resumeTimers(List.of(lobby));

		assertEquals(List.of("Bob"), restarted.activePlayerNames(id));
		assertEquals(restartedClock.now,
				restored.getCurrentRound().getDecisionDeadline().endsAt());
		restartedClock.runLatest();

		assertEquals(GameStatus.FINISHED, restored.getGameStatus());
		assertEquals("Bob", restored.getWinner().getUser().getUsername());
		assertEquals(1, restored.getPlayersInGame().size());
	}

	@Test
	void upgradeTimeoutPassesWithoutSpendingEnergy() {
		Player buyer = game.getCurrentBuyer().orElseThrow();
		var first = deadline();
		assertEquals(START.plusSeconds(15), first.endsAt());
		clock.runLatest();

		assertEquals(5, buyer.getEnergy());
		assertTrue(buyer.getUpgrades().getAll().isEmpty());
		assertNotEquals(buyer, game.getCurrentBuyer().orElseThrow());
		assertEquals(START.plusSeconds(30), deadline().endsAt());
		assertThrows(IllegalStateException.class, () -> games.skipUpgrade(
				game.getGameID(),
				game.getCurrentBuyer().orElseThrow().getUser().getUsername(),
				first.id()));
		clock.runLatest();
		assertEquals(Phase.PROGRAMMING,
				game.getCurrentRound().getCurrentPhase());
	}

	@Test
	void activationTimeoutDeclinesAnOptionalUpgradeAndLeavesItInstalled() {
		beginProgramming();
		Player alice = player("Alice");
		alice.getUpgrades().install(UpgradeType.RECHARGE, null);
		submitTurns("Alice", CommandInstruction.RIGHT_TURN);
		submitTurns("Bob", CommandInstruction.RIGHT_TURN);

		var first = deadline();
		assertEquals(first.startsAt().plusSeconds(10), first.endsAt());
		assertEquals(ChoiceType.TURN_UPGRADE,
				game.getCurrentRound().getPendingChoice().orElseThrow().type());
		clock.runLatest();

		assertTrue(alice.getUpgrades().has(UpgradeType.RECHARGE));
		assertNotEquals(first.id(), deadline().id());
		assertThrows(IllegalStateException.class, () -> games
				.makeChoice(game.getGameID(), "Alice", "NONE", first.id()));
	}

	@Test
	void manualAnswerWinsAndTheEarlierCallbackDoesNothing() {
		beginProgramming();
		submitTurns("Alice", CommandInstruction.WEASEL_ROUTINE);
		submitTurns("Bob", CommandInstruction.RIGHT_TURN);
		var earlier = clock.tasks.getLast().action();
		clock.now = deadline().startsAt();
		games.makeChoice(game.getGameID(), "Alice", "LEFT_TURN",
				deadline().id());
		var next = deadline();

		earlier.run();

		assertEquals(next, deadline());
		assertEquals(List.of(CommandInstruction.LEFT_TURN),
				game.getCurrentRound()
						.getExecutedInstructions(player("Alice").getId(), 0));
	}

	@Test
	void restoredExpiredChoiceGetsAFullWindowBeforeSelectingALegalAction() {
		beginProgramming();
		submitTurns("Alice", CommandInstruction.WEASEL_ROUTINE);
		submitTurns("Bob", CommandInstruction.RIGHT_TURN);
		var saved = deadline();
		var options = game.getCurrentRound().getPendingChoice().orElseThrow()
				.options();
		var codec = new GameStateCodec();
		Game restored = codec.toGame(codec.toJson(game), lobby.getLevel(),
				lobby);
		var repository = new InMemoryGameRepository();
		repository.add(restored);
		var restartedClock = new TestClock();
		restartedClock.now = saved.endsAt().plusSeconds(3);
		var restarted = new GameService(repository,
				mock(GameEventPublisher.class), restartedClock);
		restarted.resumeTimers(List.of(lobby));

		var renewed = restored.getCurrentRound().getDecisionDeadline();
		assertNotEquals(saved.id(), renewed.id());
		assertEquals(restartedClock.now.plusSeconds(10), renewed.endsAt());
		assertEquals(renewed.endsAt(), restartedClock.tasks.getFirst().at());
		assertTrue(restored.getCurrentRound().getPendingChoice().isPresent());
		assertThrows(IllegalStateException.class,
				() -> restarted.makeChoice(game.getGameID(), "Alice",
						"LEFT_TURN", saved.id()));
		restartedClock.runLatest();

		var actions = restored.getCurrentRound()
				.getExecutedInstructions(player("Alice").getId(), 0);
		assertEquals(1, actions.size());
		assertTrue(options.contains(actions.getFirst().name()));
		assertNotEquals(renewed.id(),
				restored.getCurrentRound().getDecisionDeadline().id());
	}

	@Test
	void aRestoredUpgradeTurnGetsAFullWindowWithTheSameBuyer() {
		var saved = deadline();
		Player buyer = game.getCurrentBuyer().orElseThrow();
		var codec = new GameStateCodec();
		Game restored = codec.toGame(codec.toJson(game), lobby.getLevel(),
				lobby);
		var repository = new InMemoryGameRepository();
		repository.add(restored);
		var restartedClock = new TestClock();
		restartedClock.now = saved.endsAt().plusSeconds(3);
		var restarted = new GameService(repository,
				mock(GameEventPublisher.class), restartedClock);

		restarted.resumeTimers(List.of(lobby));

		assertEquals(buyer.getId(),
				restored.getCurrentBuyer().orElseThrow().getId());
		assertEquals(restartedClock.now.plusSeconds(15),
				restartedClock.tasks.getFirst().at());
		assertEquals(5, restored.getCurrentBuyer().orElseThrow().getEnergy());
	}

	@Test
	void playbackFinishesBeforeChoicesAndTheNextUpgradeCountdown() {
		beginProgramming();
		submitTurns("Alice", 1, CommandInstruction.WEASEL_ROUTINE);
		submitTurns("Bob", CommandInstruction.RIGHT_TURN);
		var choice = deadline();
		assertTrue(choice.startsAt().isAfter(START));
		assertEquals(choice.startsAt().plusSeconds(10), choice.endsAt());
		assertThrows(IllegalStateException.class,
				() -> games.makeChoice(game.getGameID(), "Alice", "LEFT_TURN",
						choice.id()));
		clock.now = choice.startsAt();
		games.makeChoice(game.getGameID(), "Alice", "LEFT_TURN", choice.id());

		assertEquals(Phase.UPGRADE, game.getCurrentRound().getCurrentPhase());
		var upgrade = deadline();
		assertTrue(upgrade.startsAt().isAfter(clock.now));
		assertEquals(upgrade.startsAt().plusSeconds(15), upgrade.endsAt());
		String buyer = game.getCurrentBuyer().orElseThrow().getUser()
				.getUsername();
		assertThrows(IllegalStateException.class,
				() -> games.skipUpgrade(game.getGameID(), buyer, upgrade.id()));
		clock.now = upgrade.startsAt();
		games.skipUpgrade(game.getGameID(), buyer, upgrade.id());
	}

	@Test
	void playbackDelayIncludesTheTrailingLaserVolley() {
		var cards = new RegisterReveal(
				1, List.of(
						new PlayedCard("Alice",
								new ProgrammingCard(
										CommandInstruction.POWER_UP),
								0, 0, 0, 0),
						new PlayedCard("Alice",
								new ProgrammingCard(CommandInstruction.MOVE_2),
								0, 1, 0, 1)));
		var cues = List.of(
				new AnimationCue(AnimationCue.Type.TELEPORT, 1, 1, null,
						List.of("Alice")),
				new AnimationCue(AnimationCue.Type.BOARD_LASERS, 1, 1, null,
						List.of()),
				new AnimationCue(AnimationCue.Type.ROBOT_LASERS, 1, 1, null,
						List.of("Alice")));
		var result = new RoundResult(List.of(List.of()), List.of(),
				List.of(cards), cues);

		assertEquals(2900, PlaybackTiming.durationMillis(result));
	}

	private void beginProgramming() {
		while (game.getCurrentBuyer().isPresent()) {
			games.skipUpgrade(game.getGameID(), game.getCurrentBuyer()
					.orElseThrow().getUser().getUsername());
		}
	}

	private void submitTurns(String username, CommandInstruction first) {
		submitTurns(username, 0, first);
	}

	private void submitTurns(String username, int register,
			CommandInstruction instruction) {
		Player player = player(username);
		var hand = new ArrayList<>(Collections.nCopies(5,
				new ProgrammingCard(CommandInstruction.RIGHT_TURN)));
		hand.set(register, new ProgrammingCard(instruction));
		player.getPlayerMat().restore(List.of(), List.copyOf(hand), List.of(),
				Collections.nCopies(5, null), false);
		games.submitProgram(game.getGameID(), username,
				hand.stream().map(ProgrammingCard::getName).toList());
	}

	private Player player(String username) {
		return game.getPlayersInGame().stream().filter(
				player -> player.getUser().getUsername().equals(username))
				.findFirst().orElseThrow();
	}

	private DecisionDeadline deadline() {
		return game.getCurrentRound().getDecisionDeadline();
	}

	private record Task(Instant at, Runnable action) {
	}

	private static final class TestClock implements GameClock {
		private final List<Task> tasks = new ArrayList<>();
		private Instant now = START;

		@Override
		public Instant now() {
			return now;
		}

		@Override
		public void schedule(Instant at, Runnable task) {
			tasks.add(new Task(at, task));
		}

		void runLatest() {
			Task task = tasks.getLast();
			if (task.at().isAfter(now)) {
				now = task.at();
			}
			task.action().run();
		}
	}
}
