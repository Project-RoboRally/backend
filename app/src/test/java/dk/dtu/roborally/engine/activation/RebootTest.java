package dk.dtu.roborally.engine.activation;

import dk.dtu.roborally.engine.publishers.GameEventPublisher;
import dk.dtu.roborally.enums.ChoiceType;
import dk.dtu.roborally.enums.CommandInstruction;
import dk.dtu.roborally.enums.DamageInstruction;
import dk.dtu.roborally.enums.Direction;
import dk.dtu.roborally.enums.PlayerColor;
import dk.dtu.roborally.enums.UpgradeType;
import dk.dtu.roborally.models.User;
import dk.dtu.roborally.models.board.Board;
import dk.dtu.roborally.models.board.Space;
import dk.dtu.roborally.models.board.Vector2D;
import dk.dtu.roborally.models.board.elements.Pit;
import dk.dtu.roborally.models.board.elements.PriorityAntenna;
import dk.dtu.roborally.models.board.elements.RebootPoint;
import dk.dtu.roborally.models.board.elements.Wall;
import dk.dtu.roborally.models.cards.DamageCard;
import dk.dtu.roborally.models.cards.ProgrammingCard;
import dk.dtu.roborally.models.game.AnimationCue;
import dk.dtu.roborally.models.game.AnimationCue.Type;
import dk.dtu.roborally.models.game.Game;
import dk.dtu.roborally.models.game.RoundResult;
import dk.dtu.roborally.models.player.Player;
import dk.dtu.roborally.models.player.Robot;
import dk.dtu.roborally.models.player.RobotView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
/**
 * @author Sebastian, Elias, Matthias, August
 */

class RebootTest {

	private final Map<Vector2D, Space> spaces = new HashMap<>();

	@Test
	void rebootingTakesTwoSpamAndGoesToTheTokenCoveringTheSpace() {
		Player ada = player("ada", 1, 1, new Vector2D(0, 4));

		Reboot.reboot(game(ada), ada, true, new Vector2D(2, 2));

		assertEquals(new Vector2D(3, 0), ada.getRobot().getCurrentSpace());
		assertTrue(ada.getRobot().isRebootedThisRound());
		assertEquals(List.of("SPAM", "SPAM"),
				ada.getPlayerMat().getDiscardPile().stream()
						.map(card -> card.getName()).toList());
	}

	@Test
	void aFirewallMeansNoSpamWhenRebooting() {
		Player ada = player("ada", 1, 1, new Vector2D(0, 4));
		ada.getUpgrades().install(UpgradeType.FIREWALL, null);

		Reboot.reboot(game(ada), ada, true, new Vector2D(2, 2));

		assertTrue(ada.getPlayerMat().getDiscardPile().isEmpty());
	}

	@Test
	void fallingFromTheStartBoardGoesBackToTheStartSpace() {
		Player ada = player("ada", 0, 4, new Vector2D(0, 4));

		Reboot.reboot(game(ada), ada, true, new Vector2D(0, 4));

		assertEquals(new Vector2D(0, 4), ada.getRobot().getCurrentSpace());
	}

	@Test
	void aFallPublishesTheEdgePoseBeforeTheRebootPose() {
		Player ada = player("ada", 1, 0, new Vector2D(0, 4));
		Game game = game(ada);
		game.getCurrentRound().startRegister(0, List.of(ada.getId()));

		Movement.step(game, ada, Direction.NORTH);

		RoundResult result = game.getCurrentRound().takeLog().toResult();
		assertEquals(List.of(Type.FALL, Type.DAMAGE, Type.DAMAGE, Type.REBOOT),
				result.animation().stream().map(AnimationCue::type).toList());
		RobotView fallen = result.steps().get(0).getFirst();
		assertEquals(1, fallen.x());
		assertEquals(-1, fallen.y());
		RobotView rebooted = result.steps().get(1).getFirst();
		assertEquals(3, rebooted.x());
		assertEquals(0, rebooted.y());
		assertTrue(game.getCurrentRound().takeLog().toResult().animation()
				.isEmpty());
	}

	@Test
	void aRobotOnTheTokenIsPushedTheWayTheTokenPoints() {
		Player ada = player("ada", 1, 1, new Vector2D(0, 4));
		Player bob = player("bob", 3, 0, new Vector2D(1, 4));
		Game both = game(ada, bob);

		Reboot.reboot(both, ada, true, new Vector2D(1, 1));

		assertEquals(new Vector2D(3, 0), ada.getRobot().getCurrentSpace());
		assertEquals(new Vector2D(3, 1), bob.getRobot().getCurrentSpace());
	}

	@Test
	void aBlockedPushKeepsBothRobotsAndUsesTheNearestSafeSpace() {
		var token = new Vector2D(3, 0);
		var next = new Vector2D(3, 1);
		var pit = new Vector2D(2, 0);
		spaces.get(next).addBoardElement(new Wall(next, Direction.SOUTH));
		spaces.get(pit).addBoardElement(new Pit(pit));
		spaces.get(new Vector2D(2, 1)).addBoardElement(new PriorityAntenna());
		Player ada = player("ada", 1, 1, new Vector2D(0, 4));
		Player bob = player("bob", 3, 0, new Vector2D(1, 4));
		Player cy = player("cy", 3, 1, new Vector2D(2, 4));
		Game game = game(ada, bob, cy);
		game.getCurrentRound().startRegister(0, List.of(ada.getId()));

		Reboot.reboot(game, ada, true, new Vector2D(1, 1));

		assertEquals(new Vector2D(1, 0), ada.getRobot().getCurrentSpace());
		assertEquals(token, bob.getRobot().getCurrentSpace());
		assertEquals(next, cy.getRobot().getCurrentSpace());
		assertTrue(ada.getRobot().isRebootedThisRound());
		var animation = game.getCurrentRound().takeLog().toResult();
		assertTrue(animation.animation().stream()
				.anyMatch(cue -> cue.type() == Type.REBOOT));
		assertEquals(3L,
				animation.steps().getLast().stream()
						.map(robot -> new Vector2D(robot.x(), robot.y()))
						.distinct().count());
	}

	@Test
	void aRobotPushedIntoAPitCanRebootOnTheTokenFirst() {
		var pit = new Vector2D(3, 1);
		spaces.get(pit).addBoardElement(new Pit(pit));
		Player ada = player("ada", 1, 1, new Vector2D(0, 4));
		Player bob = player("bob", 3, 0, new Vector2D(1, 4));

		Reboot.reboot(game(ada, bob), ada, true, new Vector2D(1, 1));

		assertEquals(new Vector2D(2, 0), ada.getRobot().getCurrentSpace());
		assertEquals(new Vector2D(3, 0), bob.getRobot().getCurrentSpace());
		assertTrue(bob.getRobot().isRebootedThisRound());
	}

	@Test
	void theRestOfTheProgramAndTheHandAreDiscarded() {
		Game game = game(player("ada", 1, 1, new Vector2D(0, 4)));
		Player ada = game.getPlayersInGame().iterator().next();
		for (int i = 0; i < 5; i++) {
			ada.getPlayerMat().getRegisters().get(i)
					.setCard(new ProgrammingCard(CommandInstruction.MOVE_1));
		}
		ada.getPlayerMat()
				.addToHand(new ProgrammingCard(CommandInstruction.U_TURN));
		game.getCurrentRound().startRegister(2, List.of(ada.getId()));

		Reboot.reboot(game, ada, true, new Vector2D(1, 1));

		assertEquals("MOVE_1",
				ada.getPlayerMat().getRegisters().get(1).getCard().getName());
		assertNull(ada.getPlayerMat().getRegisters().get(2).getCard());
		assertNull(ada.getPlayerMat().getRegisters().get(4).getCard());
		assertTrue(ada.getPlayerMat().getHand().isEmpty());
		assertEquals(1, ada.getPlayerMat().getDiscardPile().stream()
				.filter(card -> card.getName().equals("U_TURN")).count());
	}

	@Test
	void aWormRebootsAndThePlayerPicksTheFacing() {
		Game game = game(player("ada", 1, 1, new Vector2D(0, 4)));
		Player ada = game.getPlayersInGame().iterator().next();
		ada.getPlayerMat().getRegisters().get(0)
				.setCard(new DamageCard(DamageInstruction.WORM));
		for (int i = 1; i < 5; i++) {
			ada.getPlayerMat().getRegisters().get(i)
					.setCard(new ProgrammingCard(CommandInstruction.MOVE_1));
		}
		RoundActivator activator = new RoundActivator(
				mock(GameEventPublisher.class));

		activator.activate(game);

		assertEquals(ChoiceType.REBOOT_FACING,
				game.getCurrentRound().getPendingChoice().orElseThrow().type());
		// Only the four real directions: facing NONE froze the server
		assertEquals(List.of("NORTH", "EAST", "SOUTH", "WEST"), game
				.getCurrentRound().getPendingChoice().orElseThrow().options());
		assertEquals(new Vector2D(3, 0), ada.getRobot().getCurrentSpace());

		game.getCurrentRound().answer("ada", "WEST");
		activator.activate(game);

		// Facing west, but the Move 1 cards were cancelled
		assertEquals(Direction.WEST, ada.getRobot().getOrientation());
		assertEquals(new Vector2D(3, 0), ada.getRobot().getCurrentSpace());
		assertTrue(game.getCurrentRound().getPendingChoice().isEmpty());
	}

	/**
	 * A 4x4 main board with a reboot token at 3,0 pointing south, and a start
	 * row below it at y 4 that the token does not cover.
	 */
	@BeforeEach
	void buildBoard() {
		for (int x = 0; x < 4; x++) {
			for (int y = 0; y < 5; y++) {
				spaces.put(new Vector2D(x, y), new Space(new Vector2D(x, y)));
			}
		}
		spaces.get(new Vector2D(3, 0)).addBoardElement(
				new RebootPoint(new Vector2D(3, 0), Direction.SOUTH,
						new Vector2D(0, 0), new Vector2D(3, 3)));
	}

	private Game game(Player... players) {
		return new Game("game", new Board(spaces), Set.of(players));
	}

	private static Player player(String name, int x, int y, Vector2D start) {
		return new Player(name, new User(name), PlayerColor.RED,
				new Robot(new Vector2D(x, y), Direction.NORTH, start));
	}
}
