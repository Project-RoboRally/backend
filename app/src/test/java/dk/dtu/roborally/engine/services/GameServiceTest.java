package dk.dtu.roborally.engine.services;

/**
 * @author Elias, Nicoleta, Sebastian, Victor, Matthias
 */

import dk.dtu.roborally.api.dto.CreateLobbyDTO;
import dk.dtu.roborally.engine.GameClock;
import dk.dtu.roborally.engine.activation.Priority;
import dk.dtu.roborally.engine.publishers.GameEventPublisher;
import dk.dtu.roborally.enums.CommandInstruction;
import dk.dtu.roborally.enums.Direction;
import dk.dtu.roborally.enums.GameStatus;
import dk.dtu.roborally.enums.Phase;
import dk.dtu.roborally.enums.PlayerColor;
import dk.dtu.roborally.enums.RotationDirection;
import dk.dtu.roborally.enums.UpgradeKind;
import dk.dtu.roborally.enums.UpgradeType;
import dk.dtu.roborally.exceptions.game.GameNotFoundException;
import dk.dtu.roborally.models.User;
import dk.dtu.roborally.models.board.Board;
import dk.dtu.roborally.models.board.Space;
import dk.dtu.roborally.models.board.Vector2D;
import dk.dtu.roborally.models.board.elements.BoardElement;
import dk.dtu.roborally.models.board.elements.Gear;
import dk.dtu.roborally.models.board.elements.PriorityAntenna;
import dk.dtu.roborally.models.board.elements.Wall;
import dk.dtu.roborally.models.cards.ProgrammableCard;
import dk.dtu.roborally.models.cards.ProgrammingCard;
import dk.dtu.roborally.models.game.Game;
import dk.dtu.roborally.models.game.RoundResult;
import dk.dtu.roborally.models.game.RoundResult.PlayedCard;
import dk.dtu.roborally.models.game.RoundResult.RegisterReveal;
import dk.dtu.roborally.models.lobby.GameLobby;
import dk.dtu.roborally.models.player.Player;
import dk.dtu.roborally.models.player.Register;
import dk.dtu.roborally.models.player.Robot;
import dk.dtu.roborally.models.player.RobotView;
import dk.dtu.roborally.repository.inmemory.InMemoryGameRepository;
import dk.dtu.roborally.repository.inmemory.InMemoryLobbyRepository;
import dk.dtu.roborally.repository.inmemory.InMemoryUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GameServiceTest {
	private final List<Game> published = new ArrayList<>();
	private final List<Game> startedPublished = new ArrayList<>();
	private final List<String> startedGameIds = new ArrayList<>();
	private final List<String> boardGameIds = new ArrayList<>();
	private final List<String> roundStartedGameIds = new ArrayList<>();
	private final List<String> upgradeTurns = new ArrayList<>();
	private final List<String> programmingStartedGameIds = new ArrayList<>();
	private final List<String> choiceGameIds = new ArrayList<>();
	private final List<String> timerGameIds = new ArrayList<>();
	private GameService gameService;
	private Game game;
	private Instant now = Instant.parse("2026-11-05T12:00:00Z");

	@BeforeEach
	void setUp() {
		InMemoryGameRepository repository = new InMemoryGameRepository();
		GameEventPublisher publisher = new GameEventPublisher() {
			@Override
			public void publishStatus(Game game) {
				published.add(game);
			}

			@Test
			void registerActivatesBoardElementsAfterProgrammingCards() {
				Player mover = player("ada", 0, 0, Direction.NORTH,
						PlayerColor.RED);
				Space gearSpace = space(0, 0, new Gear(new Vector2D(0, 0),
						RotationDirection.CLOCKWISE));
				Game round = game(board(gearSpace), mover);
				load(mover, five(CommandInstruction.POWER_UP));

				gameService.activateRound(round);

				assertEquals(Direction.EAST, mover.getRobot().getOrientation());
			}

			@Override
			public void publishBoard(Game game) {
				boardGameIds.add(game.getGameID());
			}

			@Override
			public void publishRoundStarted(Game game) {
				roundStartedGameIds.add(game.getGameID());
			}

			@Override
			public void publishUpgradeTurn(Game game) {
				upgradeTurns.add(game.getGameID());
			}

			@Override
			public void publishProgrammingStarted(Game game) {
				programmingStartedGameIds.add(game.getGameID());
			}

			@Override
			public void publishUpgradeUsed(Game game) {
			}

			@Override
			public void publishTimerStarted(Game game) {
				timerGameIds.add(game.getGameID());
			}

			@Override
			public void publishChoiceRequired(Game game, RoundResult result) {
				choiceGameIds.add(game.getGameID());
			}

			@Override
			public void publishGameStarted(Game game) {
				startedGameIds.add(game.getGameID());
				startedPublished.add(game);
			}
		};
		GameClock clock = mock(GameClock.class);
		when(clock.now()).thenAnswer(invocation -> now);
		gameService = new GameService(repository, publisher, clock);

		game = new Game("game-1", null, Set.of());
		repository.add(game);
	}

	@Test
	void newGameIsInProgress() {
		assertEquals(GameStatus.IN_PROGRESS, gameService.getStatus("game-1"));
	}

	@Test
	void updatingStatusChangesGameAndPublishesOnce() {
		gameService.updateStatus("game-1", GameStatus.FINISHED);

		assertEquals(GameStatus.FINISHED, game.getGameStatus());
		assertEquals(List.of(game), published);
	}

	@Test
	void updatingToSameStatusDoesNotPublish() {
		gameService.updateStatus("game-1", GameStatus.IN_PROGRESS);

		assertTrue(published.isEmpty());
	}

	@Test
	void finishGameSetsStatusToFinished() {
		gameService.finishGame("game-1");

		assertEquals(GameStatus.FINISHED, gameService.getStatus("game-1"));
	}

	@Test
	void startingGamePublishesGameStartedOnce() {
		Game newGame = new Game("game-2", board(), Set.of());

		gameService.startGame(newGame);

		assertEquals(List.of(newGame), startedPublished);
		assertEquals(List.of("game-2"), startedGameIds);
		assertEquals(List.of("game-2"), boardGameIds);
	}

	@Test
	void unknownGameThrows() {
		assertThrows(GameNotFoundException.class,
				() -> gameService.updateStatus("missing", GameStatus.FINISHED));
		assertTrue(published.isEmpty());
	}

	@Test
	void wallOnTheCrossedEdgeBlocksTheStep() {
		Player leaving = player("ada", 0, 0, Direction.EAST, PlayerColor.RED);
		run(game(
				board(space(0, 0, new Wall(new Vector2D(0, 0), Direction.EAST)),
						space(1, 0)),
				leaving), five(CommandInstruction.MOVE_1));
		assertEquals(new Vector2D(0, 0), leaving.getRobot().getCurrentSpace());

		Player entering = player("bea", 0, 0, Direction.EAST, PlayerColor.BLUE);
		run(game(
				board(space(0, 0),
						space(1, 0,
								new Wall(new Vector2D(1, 0), Direction.WEST))),
				entering), five(CommandInstruction.MOVE_1));
		assertEquals(new Vector2D(0, 0), entering.getRobot().getCurrentSpace());
	}

	@Test
	void blockedMove2StopsAfterTheFirstStep() {
		Player mover = player("ada", 0, 0, Direction.EAST, PlayerColor.RED);
		run(game(
				board(space(0, 0), space(1, 0),
						space(2, 0,
								new Wall(new Vector2D(2, 0), Direction.WEST))),
				mover), five(CommandInstruction.MOVE_2));

		assertEquals(new Vector2D(1, 0), mover.getRobot().getCurrentSpace());
		assertEquals(Direction.EAST, mover.getRobot().getOrientation());
	}

	@Test
	void leftTurnRotatesWithoutLeavingTheSpace() {
		Player mover = player("ada", 1, 1, Direction.NORTH, PlayerColor.RED);
		run(game(board(space(1, 1)), mover),
				five(CommandInstruction.LEFT_TURN));

		Direction facing = Direction.NORTH;
		for (int i = 0; i < 5; i++) {
			facing = facing.turnLeft();
		}
		assertEquals(facing, mover.getRobot().getOrientation());
		assertEquals(new Vector2D(1, 1), mover.getRobot().getCurrentSpace());
	}

	@Test
	void activationRecordsTurnsStepsFallsAndReboots() {
		Player mover = player("ada", 0, 0, Direction.EAST, PlayerColor.RED);
		Game round = game(
				board(space(0, 0), space(1, 0), space(2, 0), space(2, -1)),
				mover);
		load(mover,
				List.of(CommandInstruction.MOVE_2, CommandInstruction.LEFT_TURN,
						CommandInstruction.MOVE_1, CommandInstruction.MOVE_1,
						CommandInstruction.MOVE_1));

		List<List<RobotView>> frames = gameService.activateRound(round).steps();

		assertEquals(6, frames.size());
		assertEquals(1, frames.get(0).get(0).x());
		assertEquals(2, frames.get(1).get(0).x());
		assertEquals(Direction.NORTH, frames.get(2).get(0).orientation());
		assertEquals(-1, frames.get(3).get(0).y());
		assertEquals(-2, frames.get(4).get(0).y());
		assertEquals(0, frames.get(5).get(0).x());
		assertEquals(0, frames.get(5).get(0).y());
	}

	@Test
	void rightTurnRotatesWithoutLeavingTheSpace() {
		Player mover = player("ada", 1, 1, Direction.NORTH, PlayerColor.RED);
		run(game(board(space(1, 1)), mover),
				five(CommandInstruction.RIGHT_TURN));

		Direction facing = Direction.NORTH;
		for (int i = 0; i < 5; i++) {
			facing = facing.turnRight();
		}
		assertEquals(facing, mover.getRobot().getOrientation());
		assertEquals(new Vector2D(1, 1), mover.getRobot().getCurrentSpace());
	}

	@Test
	void closestRobotToTheAntennaMovesFirst() {
		Player near = player("zzz", 1, 0, Direction.EAST, PlayerColor.RED);
		Player far = player("aaa", 3, 0, Direction.WEST, PlayerColor.BLUE);
		List<CommandInstruction> registers = List.of(CommandInstruction.MOVE_1,
				CommandInstruction.RIGHT_TURN, CommandInstruction.RIGHT_TURN,
				CommandInstruction.RIGHT_TURN, CommandInstruction.RIGHT_TURN);
		Game round = game(board(space(0, 0, new PriorityAntenna()), space(1, 0),
				space(2, 0), space(3, 0)), near, far);

		load(near, registers);
		load(far, registers);
		gameService.activateRound(round);

		// near moves to 2 first, then far moves in and pushes it back to 1
		assertEquals(new Vector2D(1, 0), near.getRobot().getCurrentSpace());
		assertEquals(new Vector2D(2, 0), far.getRobot().getCurrentSpace());
	}

	@Test
	void robotsJustAsCloseGoClockwiseFromTheDish() {
		Player alice = player("alice", 0, 1, Direction.EAST, PlayerColor.RED);
		Player carol = player("carol", 1, 0, Direction.SOUTH, PlayerColor.BLUE);
		List<CommandInstruction> registers = List.of(CommandInstruction.MOVE_1,
				CommandInstruction.RIGHT_TURN, CommandInstruction.RIGHT_TURN,
				CommandInstruction.RIGHT_TURN, CommandInstruction.RIGHT_TURN);
		Game round = game(board(space(0, 0, new PriorityAntenna()), space(0, 1),
				space(1, 0), space(1, 1)), alice, carol);

		load(alice, registers);
		load(carol, registers);
		gameService.activateRound(round);

		// The dish points north, so carol to the east comes before alice to
		// the south. Carol moves to 1,1, then alice pushes her off the board
		// and carol reboots back where she started
		assertEquals(new Vector2D(1, 1), alice.getRobot().getCurrentSpace());
		assertEquals(new Vector2D(1, 0), carol.getRobot().getCurrentSpace());
		assertTrue(carol.getRobot().isRebootedThisRound());
	}

	@Test
	void usernameDecidesWithoutAnAntenna() {
		Player bob = player("bob", 0, 0, Direction.EAST, PlayerColor.RED);
		Player ada = player("ada", 1, 1, Direction.NORTH, PlayerColor.BLUE);
		Game round = game(board(space(0, 0), space(1, 0), space(1, 1)), bob,
				ada);

		assertEquals(List.of(ada, bob), Priority.order(round));
	}

	@Test
	void againInRegisterOneIsSwappedForTheTopCard() {
		Player mover = player("ada", 0, 1, Direction.NORTH, PlayerColor.RED);
		Game round = game(board(space(0, 0), space(0, 1)), mover);
		List<ProgrammableCard> registers = new ArrayList<>();
		registers.add(new ProgrammingCard(CommandInstruction.AGAIN));
		for (int i = 1; i < 5; i++) {
			registers.add(null);
		}
		mover.getPlayerMat().restore(
				List.of(new ProgrammingCard(CommandInstruction.POWER_UP)),
				List.of(), List.of(), registers, true);

		gameService.activateRound(round);

		assertTrue(mover.getPlayerMat().getDiscardPile().stream()
				.anyMatch(card -> card.getName().equals("AGAIN")));
		assertEquals("POWER_UP",
				mover.getPlayerMat().getRegisters().get(0).getCard().getName());
	}

	@Test
	void uTurnRotatesWithoutLeavingTheSpace() {
		Player mover = player("ada", 1, 1, Direction.NORTH, PlayerColor.RED);
		run(game(board(space(1, 1)), mover),
				List.of(CommandInstruction.U_TURN, CommandInstruction.U_TURN,
						CommandInstruction.U_TURN, CommandInstruction.POWER_UP,
						CommandInstruction.POWER_UP));

		assertEquals(Direction.SOUTH, mover.getRobot().getOrientation());
		assertEquals(new Vector2D(1, 1), mover.getRobot().getCurrentSpace());
	}

	@Test
	void moveBackStepsBehindWithoutTurning() {
		Player mover = player("ada", 2, 0, Direction.EAST, PlayerColor.RED);
		run(game(board(space(0, 0), space(1, 0), space(2, 0)), mover), List.of(
				CommandInstruction.MOVE_BACK, CommandInstruction.MOVE_BACK,
				CommandInstruction.POWER_UP, CommandInstruction.POWER_UP,
				CommandInstruction.POWER_UP));

		assertEquals(new Vector2D(0, 0), mover.getRobot().getCurrentSpace());
		assertEquals(Direction.EAST, mover.getRobot().getOrientation());
	}

	@Test
	void wallBehindTheRobotBlocksMoveBack() {
		Player mover = player("ada", 1, 0, Direction.EAST, PlayerColor.RED);
		run(game(
				board(space(0, 0),
						space(1, 0,
								new Wall(new Vector2D(1, 0), Direction.WEST))),
				mover), five(CommandInstruction.MOVE_BACK));

		assertEquals(new Vector2D(1, 0), mover.getRobot().getCurrentSpace());
	}

	@Test
	void powerUpGivesOneEnergyAndNoFrame() {
		Player mover = player("ada", 0, 0, Direction.NORTH, PlayerColor.RED);
		assertEquals(5, mover.getEnergy());

		Game round = game(board(space(0, 0)), mover);
		load(mover, five(CommandInstruction.POWER_UP));

		assertTrue(gameService.activateRound(round).steps().isEmpty());
		assertEquals(10, mover.getEnergy());
	}

	@Test
	void againRepeatsThePreviousRegister() {
		Player mover = player("ada", 0, 0, Direction.EAST, PlayerColor.RED);
		run(game(board(space(0, 0), space(1, 0), space(2, 0), space(3, 0)),
				mover),
				List.of(CommandInstruction.MOVE_1, CommandInstruction.AGAIN,
						CommandInstruction.POWER_UP, CommandInstruction.AGAIN,
						CommandInstruction.POWER_UP));

		assertEquals(new Vector2D(2, 0), mover.getRobot().getCurrentSpace());
		assertEquals(8, mover.getEnergy());
	}

	@Test
	void chainedAgainRepeatsTheLastRealInstruction() {
		Player mover = player("ada", 0, 0, Direction.EAST, PlayerColor.RED);
		run(game(board(space(0, 0), space(1, 0), space(2, 0), space(3, 0)),
				mover),
				List.of(CommandInstruction.MOVE_1, CommandInstruction.AGAIN,
						CommandInstruction.AGAIN, CommandInstruction.POWER_UP,
						CommandInstruction.POWER_UP));

		assertEquals(new Vector2D(3, 0), mover.getRobot().getCurrentSpace());
	}

	@Test
	void speedRoutineMovesThreeSpaces() {
		Player mover = player("ada", 0, 0, Direction.EAST, PlayerColor.RED);
		run(game(board(space(0, 0), space(1, 0), space(2, 0), space(3, 0)),
				mover),
				List.of(CommandInstruction.SPEED_ROUTINE,
						CommandInstruction.POWER_UP,
						CommandInstruction.POWER_UP,
						CommandInstruction.POWER_UP,
						CommandInstruction.POWER_UP));

		assertEquals(new Vector2D(3, 0), mover.getRobot().getCurrentSpace());
	}

	@Test
	void energyRoutineGivesOneEnergy() {
		Player mover = player("ada", 0, 0, Direction.NORTH, PlayerColor.RED);
		run(game(board(space(0, 0)), mover),
				five(CommandInstruction.ENERGY_ROUTINE));

		assertEquals(10, mover.getEnergy());
	}

	@Test
	void repeatRoutineWorksLikeAgain() {
		Player mover = player("ada", 0, 0, Direction.EAST, PlayerColor.RED);
		run(game(board(space(0, 0), space(1, 0), space(2, 0)), mover), List.of(
				CommandInstruction.MOVE_1, CommandInstruction.REPEAT_ROUTINE,
				CommandInstruction.POWER_UP, CommandInstruction.POWER_UP,
				CommandInstruction.POWER_UP));

		assertEquals(new Vector2D(2, 0), mover.getRobot().getCurrentSpace());
	}

	@Test
	void roundRecordsWhoPlayedWhatInActivationOrder() {
		Player near = player("zzz", 1, 0, Direction.EAST, PlayerColor.RED);
		Player far = player("aaa", 3, 0, Direction.EAST, PlayerColor.BLUE);
		Game round = game(board(space(0, 0, new PriorityAntenna()), space(1, 0),
				space(2, 0), space(3, 0), space(4, 0), space(5, 0), space(6, 0),
				space(7, 0)), near, far);
		load(near, List.of(CommandInstruction.POWER_UP,
				CommandInstruction.AGAIN, CommandInstruction.POWER_UP,
				CommandInstruction.POWER_UP, CommandInstruction.POWER_UP));
		load(far, List.of(CommandInstruction.MOVE_2, CommandInstruction.AGAIN,
				CommandInstruction.POWER_UP, CommandInstruction.POWER_UP,
				CommandInstruction.POWER_UP));

		RoundResult result = gameService.activateRound(round);

		assertEquals(5, result.registers().size());
		RegisterReveal first = result.registers().get(0);
		assertEquals(0, first.register());
		assertEquals(List.of("zzz", "aaa"),
				first.cards().stream().map(PlayedCard::username).toList());

		PlayedCard powerUp = first.cards().get(0);
		assertEquals(0, powerUp.stepCount());
		PlayedCard move = first.cards().get(1);
		assertEquals(CommandInstruction.MOVE_2,
				((ProgrammingCard) move.card()).getInstruction());
		assertEquals(0, move.firstStep());
		assertEquals(2, move.stepCount());

		// Again shows as Again, but its frames come from the repeated card
		PlayedCard again = result.registers().get(1).cards().get(1);
		assertEquals(CommandInstruction.AGAIN,
				((ProgrammingCard) again.card()).getInstruction());
		assertEquals(2, again.firstStep());
		assertEquals(2, again.stepCount());
	}

	@Test
	void roundWaitsUntilEveryPlayerSubmitsThenRepublishesTheBoard() {
		InMemoryUserRepository users = new InMemoryUserRepository();
		users.add(new User("August"));
		users.add(new User("Alice"));
		LobbyService lobbies = new LobbyService(new InMemoryLobbyRepository(),
				users, gameService);
		GameLobby lobby = lobbies
				.createLobby(new CreateLobbyDTO("Lobby", "August"));
		lobbies.joinLobby(lobby.getLobbyId(), "Alice");
		lobbies.setReady(lobby.getLobbyId(), "Alice", true);
		lobbies.startGame(lobby.getLobbyId(), "August");

		Game started = gameService.getGame(lobby.getGameId());
		skipUpgrades(lobby, started);
		Map<String, Direction> before = facings(started);
		int boardsBefore = boardGameIds.size();
		// Turns only, so nobody can fall off the board and stop the round
		List<CommandInstruction> august = fromHand(
				turnsOnly(named(started, "August")));
		List<CommandInstruction> alice = fromHand(
				turnsOnly(named(started, "Alice")));

		assertFalse(gameService.submitProgram(lobby.getGameId(), "August",
				names(august)));
		assertEquals(before, facings(started));
		assertEquals(boardsBefore, boardGameIds.size());
		assertTrue(roundStartedGameIds.isEmpty());
		assertTrue(named(started, "August").getPlayerMat().isSubmitted());
		assertThrows(IllegalStateException.class, () -> gameService
				.submitProgram(lobby.getGameId(), "August", names(august)));

		assertTrue(gameService.submitProgram(lobby.getGameId(), "Alice",
				names(alice)));
		assertEquals(boardsBefore + 1, boardGameIds.size());
		assertEquals(lobby.getGameId(),
				boardGameIds.get(boardGameIds.size() - 1));

		assertEquals(List.of(lobby.getGameId()), roundStartedGameIds);
		assertEquals(Phase.UPGRADE,
				started.getCurrentRound().getCurrentPhase());
		assertEquals(2, started.getCurrentRound().getNumber());
		skipUpgrades(lobby, started);
		for (Player player : started.getPlayersInGame()) {
			assertFalse(player.getPlayerMat().isSubmitted());
			assertEquals(9, player.getPlayerMat().getHand().size());
			// Robots in the same row can shoot each other once they turn,
			// so leave out any SPAM that adds
			assertEquals(9, player.getPlayerMat().getDiscardPile().stream()
					.filter(card -> !card.getName().equals("SPAM")).count());
			for (Register register : player.getPlayerMat().getRegisters()) {
				assertNull(register.getCard());
			}
		}

		assertFalse(gameService.submitProgram(lobby.getGameId(), "August",
				names(fromHand(named(started, "August")))));
	}

	@Test
	void programsAreRejectedDuringTheUpgradePhase() {
		GameLobby lobby = startedLobby();
		Game started = gameService.getGame(lobby.getGameId());

		assertEquals(Phase.UPGRADE,
				started.getCurrentRound().getCurrentPhase());
		assertEquals(1, started.getCurrentRound().getNumber());
		assertEquals(2, started.getUpgradeShop().getCards().size());
		assertThrows(IllegalStateException.class,
				() -> gameService.submitProgram(lobby.getGameId(), "August",
						names(five(CommandInstruction.MOVE_1))));
	}

	@Test
	void playersBuyOneAtATimeThenEveryoneDrawsTheirHand() {
		GameLobby lobby = startedLobby();
		Game started = gameService.getGame(lobby.getGameId());
		Player first = started.getCurrentBuyer().orElseThrow();
		String firstName = first.getUser().getUsername();
		String secondName = firstName.equals("August") ? "Alice" : "August";
		started.getUpgradeShop().restore(List.of(),
				List.of(UpgradeType.SPEED_ROUTINE, UpgradeType.BRAKES));
		UpgradeType type = UpgradeType.SPEED_ROUTINE;

		assertThrows(IllegalStateException.class,
				() -> gameService.skipUpgrade(lobby.getGameId(), secondName));

		gameService.buyUpgrade(lobby.getGameId(), firstName, type);

		assertEquals(5 - type.getCost(), first.getEnergy());
		assertEquals(1, first.getPlayerMat().getDiscardPile().size());
		assertEquals(type.getRoutine(),
				((ProgrammingCard) first.getPlayerMat().getDiscardPile().get(0))
						.getInstruction());
		assertEquals(1, started.getUpgradeShop().getCards().size());
		assertEquals(List.of(lobby.getGameId()), upgradeTurns);
		assertTrue(first.getPlayerMat().getHand().isEmpty());
		assertThrows(IllegalStateException.class,
				() -> gameService.skipUpgrade(lobby.getGameId(), firstName));

		gameService.skipUpgrade(lobby.getGameId(), secondName);

		assertEquals(Phase.PROGRAMMING,
				started.getCurrentRound().getCurrentPhase());
		assertEquals(List.of(lobby.getGameId()), programmingStartedGameIds);
		for (Player player : started.getPlayersInGame()) {
			assertEquals(9, player.getPlayerMat().getHand().size());
		}
	}

	@Test
	void upgradeCannotBeBoughtWithoutEnoughEnergy() {
		GameLobby lobby = startedLobby();
		Game started = gameService.getGame(lobby.getGameId());
		Player buyer = started.getCurrentBuyer().orElseThrow();
		started.getUpgradeShop().restore(List.of(),
				List.of(UpgradeType.BRAKES, UpgradeType.ZOOP));
		UpgradeType type = UpgradeType.BRAKES;
		buyer.spendEnergy(buyer.getEnergy() - type.getCost() + 1);

		assertThrows(IllegalArgumentException.class,
				() -> gameService.buyUpgrade(lobby.getGameId(),
						buyer.getUser().getUsername(), type));

		assertEquals(type.getCost() - 1, buyer.getEnergy());
		assertEquals(2, started.getUpgradeShop().getCards().size());
		assertTrue(buyer.getPlayerMat().getDiscardPile().isEmpty());
		assertEquals(buyer, started.getCurrentBuyer().orElseThrow());
	}

	@Test
	void boughtPermanentUpgradesAreInstalled() {
		GameLobby lobby = startedLobby();
		Game started = gameService.getGame(lobby.getGameId());
		Player buyer = started.getCurrentBuyer().orElseThrow();
		started.getUpgradeShop().restore(List.of(),
				List.of(UpgradeType.BRAKES, UpgradeType.ZOOP));

		gameService.buyUpgrade(lobby.getGameId(), buyer.getUser().getUsername(),
				UpgradeType.BRAKES);

		assertEquals(List.of(UpgradeType.BRAKES), buyer.getUpgrades().getAll());
		assertTrue(buyer.getPlayerMat().getDiscardPile().isEmpty());
	}

	@Test
	void buyingWithFullSlotsReplacesTheChosenUpgrade() {
		GameLobby lobby = startedLobby();
		Game started = gameService.getGame(lobby.getGameId());
		Player buyer = started.getCurrentBuyer().orElseThrow();
		fillPermanentSlots(buyer);
		started.getUpgradeShop().restore(List.of(),
				List.of(UpgradeType.HOVER_UNIT, UpgradeType.ZOOP));

		gameService.buyUpgrade(lobby.getGameId(), buyer.getUser().getUsername(),
				UpgradeType.HOVER_UNIT, UpgradeType.FIREWALL);

		assertEquals(
				List.of(UpgradeType.DEFLECTOR_SHIELD, UpgradeType.MEMORY_STICK,
						UpgradeType.HOVER_UNIT),
				buyer.getUpgrades().of(UpgradeKind.PERMANENT));
		assertEquals(5 - UpgradeType.HOVER_UNIT.getCost(), buyer.getEnergy());
		assertEquals(1, started.getUpgradeShop().getCards().size());
	}

	@Test
	void buyingWithFullSlotsAndNothingToReplaceCostsNothing() {
		GameLobby lobby = startedLobby();
		Game started = gameService.getGame(lobby.getGameId());
		Player buyer = started.getCurrentBuyer().orElseThrow();
		fillPermanentSlots(buyer);
		started.getUpgradeShop().restore(List.of(),
				List.of(UpgradeType.HOVER_UNIT, UpgradeType.ZOOP));
		List<UpgradeType> before = buyer.getUpgrades().getAll();

		assertThrows(IllegalArgumentException.class,
				() -> gameService.buyUpgrade(lobby.getGameId(),
						buyer.getUser().getUsername(), UpgradeType.HOVER_UNIT));
		assertThrows(IllegalArgumentException.class,
				() -> gameService.buyUpgrade(lobby.getGameId(),
						buyer.getUser().getUsername(), UpgradeType.HOVER_UNIT,
						UpgradeType.ZOOP));

		assertEquals(before, buyer.getUpgrades().getAll());
		assertEquals(5, buyer.getEnergy());
		assertEquals(2, started.getUpgradeShop().getCards().size());
		assertEquals(buyer, started.getCurrentBuyer().orElseThrow());
	}

	@Test
	void upgradeNotInTheShopIsNotInstalled() {
		GameLobby lobby = startedLobby();
		Game started = gameService.getGame(lobby.getGameId());
		Player buyer = started.getCurrentBuyer().orElseThrow();
		started.getUpgradeShop().restore(List.of(),
				List.of(UpgradeType.BRAKES, UpgradeType.ZOOP));

		assertThrows(IllegalArgumentException.class,
				() -> gameService.buyUpgrade(lobby.getGameId(),
						buyer.getUser().getUsername(), UpgradeType.HOVER_UNIT));

		assertTrue(buyer.getUpgrades().getAll().isEmpty());
		assertEquals(5, buyer.getEnergy());
	}

	private void fillPermanentSlots(Player player) {
		player.getUpgrades().install(UpgradeType.DEFLECTOR_SHIELD, null);
		player.getUpgrades().install(UpgradeType.FIREWALL, null);
		player.getUpgrades().install(UpgradeType.MEMORY_STICK, null);
	}

	@Test
	void choosingOutsideActivationIsRejected() {
		GameLobby lobby = startedLobby();

		IllegalStateException error = assertThrows(IllegalStateException.class,
				() -> gameService.makeChoice(lobby.getGameId(), "August",
						"LEFT_TURN"));

		assertEquals("The game is not in the ACTIVATION phase.",
				error.getMessage());
	}

	private GameLobby startedLobby() {
		InMemoryUserRepository users = new InMemoryUserRepository();
		users.add(new User("August"));
		users.add(new User("Alice"));
		LobbyService lobbies = new LobbyService(new InMemoryLobbyRepository(),
				users, gameService);
		GameLobby lobby = lobbies
				.createLobby(new CreateLobbyDTO("Lobby", "August"));
		lobbies.joinLobby(lobby.getLobbyId(), "Alice");
		lobbies.setReady(lobby.getLobbyId(), "Alice", true);
		lobbies.startGame(lobby.getLobbyId(), "August");
		return lobby;
	}

	private void skipUpgrades(GameLobby lobby, Game round) {
		while (round.getCurrentBuyer().isPresent()) {
			now = round.getCurrentRound().getDecisionDeadline().startsAt();
			gameService.skipUpgrade(lobby.getGameId(),
					round.getCurrentBuyer().get().getUser().getUsername());
		}
	}

	private void run(Game round, List<CommandInstruction> registers) {
		for (Player player : round.getPlayersInGame()) {
			load(player, registers);
		}
		gameService.activateRound(round);
	}

	private static void load(Player player,
			List<CommandInstruction> registers) {
		for (int i = 0; i < registers.size(); i++) {
			player.getPlayerMat().getRegisters().get(i)
					.setCard(new ProgrammingCard(registers.get(i)));
		}
	}

	/** Swaps the player's nine cards in hand for turns. */
	private static Player turnsOnly(Player player) {
		List<ProgrammableCard> turns = new ArrayList<>();
		for (int i = 0; i < 9; i++) {
			turns.add(new ProgrammingCard(i % 2 == 0
					? CommandInstruction.RIGHT_TURN
					: CommandInstruction.LEFT_TURN));
		}
		List<ProgrammableCard> registers = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			registers.add(null);
		}
		player.getPlayerMat().restore(player.getPlayerMat().getDrawPile(),
				turns, List.of(), registers, false);
		return player;
	}

	private static List<CommandInstruction> fromHand(Player player) {
		List<CommandInstruction> hand = new ArrayList<>();
		for (ProgrammableCard card : player.getPlayerMat().getHand()) {
			hand.add(((ProgrammingCard) card).getInstruction());
		}
		hand.sort(Comparator.comparing(
				instruction -> instruction == CommandInstruction.AGAIN));
		return hand.subList(0, 5);
	}

	private static Game game(Board board, Player... players) {
		return new Game("round", board, new HashSet<>(List.of(players)));
	}

	private static Board board(Space... spaces) {
		Map<Vector2D, Space> tiles = new HashMap<>();
		for (Space space : spaces) {
			tiles.put(space.getPosition(), space);
		}
		return new Board(tiles);
	}

	private static Space space(int x, int y, BoardElement... elements) {
		Space space = new Space(new Vector2D(x, y));
		for (BoardElement element : elements) {
			space.addBoardElement(element);
		}
		return space;
	}

	private static Player player(String username, int x, int y,
			Direction facing, PlayerColor color) {
		return new Player(username, new User(username), color,
				new Robot(new Vector2D(x, y), facing));
	}

	private static List<CommandInstruction> five(
			CommandInstruction instruction) {
		return List.of(instruction, instruction, instruction, instruction,
				instruction);
	}

	private static Player named(Game round, String username) {
		return round.getPlayersInGame().stream().filter(
				player -> player.getUser().getUsername().equals(username))
				.findFirst().orElseThrow();
	}

	private static Map<String, Direction> facings(Game round) {
		Map<String, Direction> facings = new HashMap<>();
		for (Player player : round.getPlayersInGame()) {
			facings.put(player.getUser().getUsername(),
					player.getRobot().getOrientation());
		}
		return facings;
	}

	private static List<String> names(List<CommandInstruction> instructions) {
		return instructions.stream().map(CommandInstruction::name).toList();
	}
}
