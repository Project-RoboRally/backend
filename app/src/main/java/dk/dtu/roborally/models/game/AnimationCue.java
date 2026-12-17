package dk.dtu.roborally.models.game;

import dk.dtu.roborally.models.board.Vector2D;
import java.util.List;

/**
 * A visual event at a boundary between activation poses.
 *
 * @author Matthias
 */
public record AnimationCue(Type type, int afterStep, int register,
		Vector2D origin, List<String> robots) {

	public enum Type {
		FALL, REBOOT, TELEPORT, PUSH, VIRUS, DAMAGE, LASERS, BOARD_LASERS, ROBOT_LASERS
	}
}
