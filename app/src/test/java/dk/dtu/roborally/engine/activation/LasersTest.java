package dk.dtu.roborally.engine.activation;

import dk.dtu.roborally.enums.ChoiceType;
import dk.dtu.roborally.enums.CommandInstruction;
import dk.dtu.roborally.enums.Direction;
import dk.dtu.roborally.enums.PlayerColor;
import dk.dtu.roborally.enums.UpgradeType;
import dk.dtu.roborally.models.User;
import dk.dtu.roborally.models.board.Board;
import dk.dtu.roborally.models.board.Space;
import dk.dtu.roborally.models.board.Vector2D;
import dk.dtu.roborally.models.board.elements.BoardElement;
import dk.dtu.roborally.models.board.elements.LaserEmitter;
import dk.dtu.roborally.models.board.elements.PriorityAntenna;
import dk.dtu.roborally.models.board.elements.PushPanel;
import dk.dtu.roborally.models.board.elements.Wall;
import dk.dtu.roborally.models.cards.ProgrammingCard;
import dk.dtu.roborally.models.game.AnimationCue;
import dk.dtu.roborally.models.game.Game;
import dk.dtu.roborally.models.player.Player;
import dk.dtu.roborally.models.player.Robot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
/**
 * @author Sebastian, Elias, Matthias
 */

class LasersTest {

	private final Map<Vector2D, Space> spaces = new HashMap<>();

	@BeforeEach
	void buildRow() {
		for (int x = 0; x < 6; x++) {
			spaces.put(new Vector2D(x, 0), new Space(new Vector2D(x, 0)));
		}
	}

	@Test
	void aBoardLaserHitsOnlyTheFirstRobotWithEveryBeam() {
		put(0, new LaserEmitter(new Vector2D(0, 0), Direction.EAST, 2));
		Player first = player("first", 2, Direction.NORTH);
		Player behind = player("behind", 4, Direction.NORTH);

		fire(game(first, behind));

		assertEquals(2, spam(first));
		assertEquals(0, spam(behind));
	}

	@Test
	void aRobotOnTheEmitterGetsHit() {
		put(0, new LaserEmitter(new Vector2D(0, 0), Direction.EAST, 1));
		Player ada = player("ada", 0, Direction.NORTH);

		fire(game(ada));

		assertEquals(1, spam(ada));
	}

	@Test
	void wallsAndTheAntennaStopBoardLasers() {
		put(0, new LaserEmitter(new Vector2D(0, 0), Direction.EAST, 1));
		put(1, new Wall(new Vector2D(1, 0), Direction.EAST));
		put(3, new LaserEmitter(new Vector2D(3, 0), Direction.EAST, 1));
		put(4, new PriorityAntenna());
		Player behindWall = player("wall", 2, Direction.NORTH);
		Player behindAntenna = player("antenna", 5, Direction.NORTH);

		fire(game(behindWall, behindAntenna));

		assertEquals(0, spam(behindWall));
		assertEquals(0, spam(behindAntenna));
	}

	@Test
	void aPushPanelStopsLasersLikeAWall() {
		put(0, new LaserEmitter(new Vector2D(0, 0), Direction.EAST, 1));
		put(1, new PushPanel(new Vector2D(1, 0), Direction.EAST, Set.of(1)));
		Player behind = player("behind", 2, Direction.NORTH);

		fire(game(behind));

		assertEquals(0, spam(behind));
	}

	@Test
	void robotsShootTheFirstRobotTheyFace() {
		Player shooter = player("shooter", 0, Direction.EAST);
		Player target = player("target", 2, Direction.NORTH);
		Player behind = player("behind", 3, Direction.NORTH);

		fire(game(shooter, target, behind));

		assertEquals(1, spam(target));
		assertEquals(0, spam(behind));
		assertEquals(0, spam(shooter));
	}

	@Test
	void aRobotBeamWaitsForTheWeaponChoice() {
		put(5, new LaserEmitter(new Vector2D(5, 0), Direction.EAST, 1));
		Player shooter = player("shooter", 0, Direction.EAST);
		shooter.getUpgrades().install(UpgradeType.MINI_HOWITZER, null);
		Player target = player("target", 2, Direction.NORTH);
		Game game = game(shooter, target);
		var round = game.getCurrentRound();
		round.startRegister(0, List.of(shooter.getId(), target.getId()));

		assertFalse(Lasers.fire(game));
		assertEquals(ChoiceType.WEAPON_UPGRADE,
				round.getPendingChoice().orElseThrow().type());
		assertEquals(List.of(AnimationCue.Type.BOARD_LASERS),
				round.takeLog().toResult().animation().stream()
						.map(AnimationCue::type).toList());
		assertEquals(0, spam(target));

		round.answer(shooter.getId(), Lasers.NONE);
		assertTrue(Lasers.fire(game));
		var resumed = round.takeLog().toResult().animation();
		assertFalse(resumed.stream()
				.anyMatch(cue -> cue.type() == AnimationCue.Type.BOARD_LASERS));
		assertEquals(List.of(List.of("shooter"), List.of("target")),
				resumed.stream().filter(
						cue -> cue.type() == AnimationCue.Type.ROBOT_LASERS)
						.map(AnimationCue::robots).toList());
		assertEquals(1, spam(target));
	}

	@Test
	void robotsFacingEachOtherBothGetHit() {
		Player ada = player("ada", 1, Direction.EAST);
		Player bob = player("bob", 4, Direction.WEST);

		fire(game(ada, bob));

		assertEquals(1, spam(ada));
		assertEquals(1, spam(bob));
	}

	@Test
	void wallsStopRobotLasers() {
		put(1, new Wall(new Vector2D(1, 0), Direction.EAST));
		Player shooter = player("shooter", 0, Direction.EAST);
		Player target = player("target", 3, Direction.NORTH);

		fire(game(shooter, target));

		assertEquals(0, spam(target));
	}

	@Test
	void aRebootedRobotCanNotShoot() {
		Player shooter = player("shooter", 0, Direction.EAST);
		Player target = player("target", 2, Direction.NORTH);
		shooter.getRobot().reboot(new Vector2D(0, 0));

		fire(game(shooter, target));

		assertEquals(0, spam(target));
	}

	@Test
	void aDoubleBarrelLaserDealsTwoSpam() {
		Player shooter = player("shooter", 0, Direction.EAST);
		shooter.getUpgrades().install(UpgradeType.DOUBLE_BARREL_LASER, null);
		Player target = player("target", 2, Direction.NORTH);

		fire(game(shooter, target));

		assertEquals(2, spam(target));
	}

	@Test
	void aRailGunHitsEveryRobotInLineThroughWalls() {
		put(1, new Wall(new Vector2D(1, 0), Direction.EAST));
		Player shooter = player("shooter", 0, Direction.EAST);
		shooter.getUpgrades().install(UpgradeType.RAIL_GUN, null);
		Player first = player("first", 2, Direction.NORTH);
		Player second = player("second", 4, Direction.NORTH);

		fire(game(shooter, first, second));

		assertEquals(1, spam(first));
		assertEquals(1, spam(second));
	}

	@Test
	void aRearLaserShootsBackwardsToo() {
		Player shooter = player("shooter", 2, Direction.EAST);
		shooter.getUpgrades().install(UpgradeType.REAR_LASER, null);
		Player ahead = player("ahead", 4, Direction.NORTH);
		Player behind = player("behind", 0, Direction.NORTH);

		fire(game(shooter, ahead, behind));

		assertEquals(1, spam(ahead));
		assertEquals(1, spam(behind));
	}

	@Test
	void aMiniHowitzerCostsEnergyForMoreSpamAndAPush() {
		Player shooter = player("shooter", 0, Direction.EAST);
		shooter.getUpgrades().install(UpgradeType.MINI_HOWITZER, null);
		Player target = player("target", 2, Direction.NORTH);
		Game game = game(shooter, target);
		int energy = shooter.getEnergy();

		pick(game, "shooter", "MINI_HOWITZER");

		assertEquals(3, spam(target));
		assertEquals(new Vector2D(3, 0), target.getRobot().getCurrentSpace());
		assertEquals(energy - 1, shooter.getEnergy());
	}

	@Test
	void pressorAndTractorBeamsMoveTheTarget() {
		Player pusher = player("pusher", 0, Direction.EAST);
		pusher.getUpgrades().install(UpgradeType.PRESSOR_BEAM, null);
		Player pushed = player("pushed", 2, Direction.NORTH);
		Game pushing = game(pusher, pushed);

		pick(pushing, "pusher", "PRESSOR_BEAM");

		assertEquals(new Vector2D(3, 0), pushed.getRobot().getCurrentSpace());

		spaces.clear();
		buildRow();
		Player puller = player("puller", 0, Direction.EAST);
		puller.getUpgrades().install(UpgradeType.TRACTOR_BEAM, null);
		Player pulled = player("pulled", 3, Direction.NORTH);
		Game pulling = game(puller, pulled);

		pick(pulling, "puller", "TRACTOR_BEAM");

		assertEquals(new Vector2D(2, 0), pulled.getRobot().getCurrentSpace());
	}

	@Test
	void aTrojanNeedlerDealsATrojanHorseInstead() {
		Player shooter = player("shooter", 0, Direction.EAST);
		shooter.getUpgrades().install(UpgradeType.TROJAN_NEEDLER, null);
		Player target = player("target", 2, Direction.NORTH);

		fire(game(shooter, target));

		assertEquals(List.of("TROJAN_HORSE"),
				target.getPlayerMat().getDiscardPile().stream()
						.map(card -> card.getName()).toList());
	}

	@Test
	void blueScreenOfDeathGivesAnAdjacentRobotAWorm() {
		Player shooter = player("shooter", 0, Direction.EAST);
		shooter.getUpgrades().install(UpgradeType.BLUE_SCREEN_OF_DEATH, null);
		Player target = player("target", 1, Direction.NORTH);

		pick(game(shooter, target), "shooter", "BLUE_SCREEN_OF_DEATH");

		assertEquals(List.of("WORM"), target.getPlayerMat().getDiscardPile()
				.stream().map(card -> card.getName()).toList());
	}

	@Test
	void corruptionWavePutsTheSpamOnTopOfTheirDeck() {
		Player shooter = player("shooter", 0, Direction.EAST);
		shooter.getUpgrades().install(UpgradeType.CORRUPTION_WAVE, null);
		Player target = player("target", 2, Direction.NORTH);

		pick(game(shooter, target), "shooter", "CORRUPTION_WAVE");

		assertEquals(0, spam(target));
		assertEquals("SPAM",
				target.getPlayerMat().drawTop().orElseThrow().getName());
	}

	@Test
	void aScramblerSwapsTheTargetsNextCard() {
		Player shooter = player("shooter", 0, Direction.EAST);
		shooter.getUpgrades().install(UpgradeType.SCRAMBLER, null);
		Player target = player("target", 2, Direction.NORTH);
		target.getPlayerMat().getRegisters().get(1)
				.setCard(new ProgrammingCard(CommandInstruction.MOVE_3));
		Game game = game(shooter, target);
		game.getCurrentRound().startRegister(0, List.of());

		fire(game);

		assertEquals(1, target.getPlayerMat().getDiscardPile().stream()
				.filter(card -> card.getName().equals("MOVE_3")).count());
		assertNotNull(target.getPlayerMat().getRegisters().get(1).getCard());
	}

	/** Fires with the shooter picking one weapon upgrade. */
	private static void pick(Game game, String shooter, String upgrade) {
		game.getCurrentRound().setActivationOrder(game.getPlayersInGame()
				.stream().map(Player::getId).sorted().toList());
		Lasers.fire(game);
		game.getCurrentRound().answer(shooter, upgrade);
		Lasers.fire(game);
		// Only asked again if there is anything left to pick
		if (game.getCurrentRound().getPendingChoice().isPresent()) {
			game.getCurrentRound().answer(shooter, "NONE");
			Lasers.fire(game);
		}
	}

	/** Fires the lasers with everyone in the register's order. */
	private static void fire(Game game) {
		game.getCurrentRound().setActivationOrder(game.getPlayersInGame()
				.stream().map(Player::getId).sorted().toList());
		Lasers.fire(game);
	}

	private void put(int x, BoardElement element) {
		spaces.get(new Vector2D(x, 0)).addBoardElement(element);
	}

	private Game game(Player... players) {
		return new Game("game", new Board(spaces), Set.of(players));
	}

	static long spam(Player player) {
		return player.getPlayerMat().getDiscardPile().stream()
				.filter(card -> card.getName().equals("SPAM")).count();
	}

	static Player player(String name, int x, Direction facing) {
		return new Player(name, new User(name), PlayerColor.RED,
				new Robot(new Vector2D(x, 0), facing));
	}
}
