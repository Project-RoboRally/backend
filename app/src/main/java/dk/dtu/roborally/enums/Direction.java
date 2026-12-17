package dk.dtu.roborally.enums;

import java.util.List;

import dk.dtu.roborally.models.board.Vector2D;

/**
 * Represents a direction for a robot. Declared in clockwise order, which the
 * turns rely on.
 *
 * @author August, Matthias, Sebastian, Victor
 */
public enum Direction {
	NORTH(0, -1), EAST(1, 0), SOUTH(0, 1), WEST(-1, 0), NONE(0, 0);

	private final Vector2D step;

	Direction(int dx, int dy) {
		this.step = new Vector2D(dx, dy);
	}
	/** The four ways a robot can face; NONE is not one of them. */
	public static List<Direction> compass() {
		return List.of(NORTH, EAST, SOUTH, WEST);
	}

	public Vector2D step() {
		return step;
	}

	public Direction turnRight() {
		return rotate(1);
	}

	public Direction turnLeft() {
		return rotate(3);
	}

	public Direction uTurn() {
		return rotate(2);
	}

	private Direction rotate(int quarterTurns) {
		if (this == NONE) {
			return NONE;
		}
		Direction[] directions = {NORTH, EAST, SOUTH, WEST};
		return directions[(ordinal() + quarterTurns) % directions.length];
	}
}
