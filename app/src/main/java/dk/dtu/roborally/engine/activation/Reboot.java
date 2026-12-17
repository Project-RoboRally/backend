package dk.dtu.roborally.engine.activation;

import dk.dtu.roborally.enums.DamageInstruction;
import dk.dtu.roborally.enums.Direction;
import dk.dtu.roborally.enums.UpgradeType;
import dk.dtu.roborally.models.board.Vector2D;
import dk.dtu.roborally.models.board.elements.Pit;
import dk.dtu.roborally.models.board.elements.RebootPoint;
import dk.dtu.roborally.models.board.elements.StartingPoint;
import dk.dtu.roborally.models.game.AnimationCue.Type;
import dk.dtu.roborally.models.game.Game;
import dk.dtu.roborally.models.player.Player;
import dk.dtu.roborally.models.player.Register;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Brings back robots that fell off the board or into a pit, or played a worm.
 *
 * @author Sebastian, Elias, Matthias
 */
public final class Reboot {

	private static final int DAMAGE = 2;

	private Reboot() {
	}

	/**
	 * Reboots the robot like the rulebook says: take 2 SPAM (unless it was the
	 * Reboot upgrade or the robot has a Firewall), the rest of the program is
	 * cancelled, and the robot goes on the reboot token covering the space it
	 * fell from. Off the start board it goes back to its start space instead. A
	 * robot already standing there gets pushed in the token's direction. If the
	 * token stays occupied, the incoming robot reboots on a nearby free space.
	 * The player picks a facing afterwards.
	 */
	public static void reboot(Game game, Player player, boolean takeDamage,
			Vector2D fellFrom) {
		if (takeDamage && !player.getUpgrades().has(UpgradeType.FIREWALL)) {
			Damage.take(game, player, DamageInstruction.SPAM, DAMAGE);
		}
		cancelProgram(game, player);

		Optional<RebootPoint> token = game.getBoard()
				.getElements(RebootPoint.class).stream()
				.filter(point -> point.covers(fellFrom)).findFirst();
		Vector2D target = token.map(RebootPoint::getPosition)
				.orElse(player.getRobot().getStartSpace());
		Direction push = token.map(RebootPoint::getDirection)
				.orElseGet(() -> startFacing(game, target));

		Optional<Player> onToken = game.getPlayersInGame().stream()
				.filter(other -> other != player
						&& target.equals(other.getRobot().getCurrentSpace()))
				.findFirst();
		onToken.ifPresent(other -> Movement.step(game, other, push));
		Set<Vector2D> occupied = game.getPlayersInGame().stream()
				.filter(other -> other != player)
				.map(other -> other.getRobot().getCurrentSpace())
				.collect(Collectors.toSet());
		Vector2D destination = occupied.contains(target)
				? fallbackSpace(game, target, token, occupied)
				: target;
		player.getRobot().reboot(destination);
		player.getRobot().face(push);
		if (game.getCurrentRound().isActivating()) {
			game.getCurrentRound().addRebootToFace(player.getId());
			AnimationEffects.move(game, Type.REBOOT, null, List.of(player));
		}
	}

	/** The rulebook gives no alternate destination for a blocked reboot. */
	private static Vector2D fallbackSpace(Game game, Vector2D target,
			Optional<RebootPoint> token, Set<Vector2D> occupied) {
		return game.getBoard().getSpaceMap().entrySet().stream()
				.filter(entry -> !occupied.contains(entry.getKey()))
				.filter(entry -> !Movement.hasAntenna(entry.getValue()))
				.filter(entry -> entry.getValue().getBoardElements().stream()
						.noneMatch(Pit.class::isInstance))
				.map(entry -> entry
						.getKey())
				.min(Comparator
						.comparing((Vector2D space) -> token
								.map(point -> !point.covers(space))
								.orElse(false))
						.thenComparingInt(target::distanceTo)
						.thenComparingInt(Vector2D::y)
						.thenComparingInt(Vector2D::x))
				.orElseThrow(() -> new IllegalStateException(
						"No free space for robot reboot at " + target));
	}

	/**
	 * Remaining registers and the hand are discarded, cards and all, so the
	 * robot does nothing more this round.
	 */
	private static void cancelProgram(Game game, Player player) {
		int from = game.getCurrentRound().getCurrentRegisterIndex().orElse(0);
		for (Register register : player.getPlayerMat().getRegisters()) {
			if (register.getIndex() >= from && register.getCard() != null) {
				player.getPlayerMat().addToDiscardPile(register.getCard());
				register.setCard(null);
			}
		}
		player.getPlayerMat().discardHand();
	}

	private static Direction startFacing(Game game, Vector2D start) {
		return game.getBoard().getElements(StartingPoint.class).stream()
				.filter(point -> point.getPosition().equals(start))
				.map(StartingPoint::getOrientation).findFirst()
				.orElse(Direction.NORTH);
	}
}
