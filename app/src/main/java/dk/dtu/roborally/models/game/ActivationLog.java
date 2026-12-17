package dk.dtu.roborally.models.game;

import dk.dtu.roborally.models.board.Vector2D;
import dk.dtu.roborally.models.game.RoundResult.PlayedCard;
import dk.dtu.roborally.models.game.RoundResult.RegisterReveal;
import dk.dtu.roborally.models.player.RobotView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What has happened so far in the activation phase: the robot poses to animate
 * and the cards played in each register.
 *
 * @author Sebastian, Elias, Matthias
 */
public class ActivationLog {

	private final List<List<RobotView>> steps = new ArrayList<>();
	private final Map<Integer, List<PlayedCard>> cards = new TreeMap<>();
	private final Map<Integer, List<PlayedCard>> playbackCards = new TreeMap<>();
	private final List<AnimationCue> animation = new ArrayList<>();

	public int stepCount() {
		return steps.size();
	}

	public void addStep(List<RobotView> step) {
		steps.add(List.copyOf(step));
	}

	public int cueCount() {
		return animation.size();
	}

	public void addCue(AnimationCue.Type type, int register, Vector2D origin,
			List<String> robots) {
		animation.add(new AnimationCue(type, stepCount(), register, origin,
				List.copyOf(robots)));
	}

	public void addCard(int register, PlayedCard card) {
		cards.computeIfAbsent(register, ignored -> new ArrayList<>()).add(card);
		playbackCards.computeIfAbsent(register, ignored -> new ArrayList<>())
				.add(card);
	}

	/**
	 * Drops animation frames that have already been published, but keeps the
	 * revealed cards so later pauses still show every register so far.
	 */
	public void clearSteps() {
		steps.clear();
		playbackCards.clear();
		animation.clear();
	}

	public RoundResult toResult() {
		return new RoundResult(List.copyOf(steps), reveals(cards),
				reveals(playbackCards), List.copyOf(animation));
	}

	private static List<RegisterReveal> reveals(
			Map<Integer, List<PlayedCard>> entries) {
		return entries.entrySet().stream()
				.map(entry -> new RegisterReveal(entry.getKey(),
						List.copyOf(entry.getValue())))
				.toList();
	}

	/** Snapshot of the current log, so the live log can clear steps safely. */
	public ActivationLog copy() {
		ActivationLog copy = new ActivationLog();
		copy.steps.addAll(steps);
		cards.forEach((register, played) -> copy.cards.put(register,
				new ArrayList<>(played)));
		playbackCards.forEach((register, played) -> copy.playbackCards
				.put(register, new ArrayList<>(played)));
		copy.animation.addAll(animation);
		return copy;
	}
}
