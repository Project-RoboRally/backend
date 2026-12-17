package dk.dtu.roborally.models.game;

import dk.dtu.roborally.models.cards.ProgrammableCard;
import dk.dtu.roborally.models.player.RobotView;

import java.util.List;

/**
 * What happened in an activated round: the robot frames to animate, and the
 * cards played in each register.
 *
 * @author Sebastian, Matthias
 */
public record RoundResult(List<List<RobotView>> steps,
		List<RegisterReveal> registers, List<RegisterReveal> playbackRegisters,
		List<AnimationCue> animation, Long playbackEndsAt) {

	public static final RoundResult NONE = new RoundResult(List.of(), List.of(),
			List.of(), List.of());

	public RoundResult(List<List<RobotView>> steps,
			List<RegisterReveal> registers) {
		this(steps, registers, registers, List.of());
	}

	public RoundResult(List<List<RobotView>> steps,
			List<RegisterReveal> registers,
			List<RegisterReveal> playbackRegisters,
			List<AnimationCue> animation) {
		this(steps, registers, playbackRegisters, animation, null);
	}

	public RoundResult endingPlaybackAt(long endsAt) {
		return new RoundResult(steps, registers, playbackRegisters, animation,
				endsAt);
	}

	/** The cards of one register, in the order they activated. */
	public record RegisterReveal(int register, List<PlayedCard> cards) {
	}

	/** One player's card and the frames in steps it produced. */
	public record PlayedCard(String username, ProgrammableCard card,
			int firstStep, int stepCount, int firstCue, int cueCount) {
		public PlayedCard(String username, ProgrammableCard card, int firstStep,
				int stepCount) {
			this(username, card, firstStep, stepCount, 0, 0);
		}
	}
}
