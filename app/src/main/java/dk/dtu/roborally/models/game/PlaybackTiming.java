package dk.dtu.roborally.models.game;

import java.util.List;

/**
 * Measures an activation batch so decisions open after its frontend playback.
 * The durations and frame rules mirror frontend/lib/registerPlayback.ts.
 *
 * @author Matthias
 */
public final class PlaybackTiming {
	private static final int ACTION_MS = 1000;

	private final List<AnimationCue> cues;
	private final int stepCount;
	private int nextStep;
	private int nextCue;
	private double elapsed;

	private PlaybackTiming(RoundResult result) {
		cues = result.animation();
		stepCount = result.steps().size();
	}

	public static long durationMillis(RoundResult result) {
		var timeline = new PlaybackTiming(result);
		for (var register : result.playbackRegisters()) {
			for (var card : register.cards()) {
				timeline.playUntil(card.firstStep(), card.firstCue(),
						ACTION_MS);
				double beforeCard = timeline.elapsed;
				double stepMs = card.stepCount() == 0
						? ACTION_MS
						: (double) ACTION_MS / card.stepCount();
				timeline.playUntil(card.firstStep() + card.stepCount(),
						card.firstCue() + card.cueCount(), stepMs);
				if (timeline.elapsed == beforeCard) {
					timeline.elapsed += ACTION_MS;
				}
			}
		}
		timeline.playUntil(timeline.stepCount, timeline.cues.size(), ACTION_MS);
		return (long) Math.ceil(timeline.elapsed);
	}

	private void playUntil(int endStep, int endCue, double stepMs) {
		int stepLimit = Math.min(endStep, stepCount);
		int cueLimit = Math.min(endCue, cues.size());
		while (nextStep < stepLimit || nextCue < cueLimit) {
			AnimationCue cue = nextCue < cueLimit ? cues.get(nextCue) : null;
			if (cue != null
					&& (cue.afterStep() <= nextStep || nextStep >= stepLimit)) {
				playCue(cue, cueLimit);
			} else {
				nextStep++;
				if (cue != null && cue.afterStep() == nextStep
						&& changesPose(cue)) {
					playCue(cue, cueLimit);
				} else {
					elapsed += stepMs;
				}
			}
		}
	}

	private void playCue(AnimationCue cue, int cueLimit) {
		nextCue++;
		elapsed += switch (cue.type()) {
			case FALL, TELEPORT, ROBOT_LASERS -> 450;
			case REBOOT, VIRUS -> 500;
			case PUSH -> 180;
			case DAMAGE -> 300;
			case LASERS, BOARD_LASERS -> ACTION_MS;
		};
		if (cue.type() == AnimationCue.Type.DAMAGE) {
			while (nextCue < cueLimit) {
				AnimationCue next = cues.get(nextCue);
				if (next.type() != cue.type()
						|| next.afterStep() != cue.afterStep()
						|| next.register() != cue.register()) {
					break;
				}
				nextCue++;
			}
		}
	}

	private static boolean changesPose(AnimationCue cue) {
		return switch (cue.type()) {
			case FALL, REBOOT, TELEPORT -> true;
			default -> false;
		};
	}
}
