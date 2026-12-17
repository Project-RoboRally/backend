package dk.dtu.roborally.engine.activation;

import dk.dtu.roborally.models.board.Vector2D;
import dk.dtu.roborally.models.game.AnimationCue.Type;
import dk.dtu.roborally.models.game.Game;
import dk.dtu.roborally.models.game.Round;
import dk.dtu.roborally.models.player.Player;
import java.util.List;

/**
 * Records visual cues for client playback during register activation.
 *
 * @author Matthias
 */
final class AnimationEffects {

	private AnimationEffects() {
	}

	static void mark(Game game, Type type, Vector2D origin,
			List<Player> robots) {
		Round round = game.getCurrentRound();
		round.getCurrentRegisterIndex()
				.ifPresent(register -> round.getLog()
						.addCue(type, register, origin, robots.stream()
								.map(player -> player.getUser().getUsername())
								.toList()));
	}

	static void move(Game game, Type type, Vector2D origin,
			List<Player> robots) {
		if (game.getCurrentRound().isActivating()) {
			game.getCurrentRound().getLog()
					.addStep(BoardElements.snapshot(game));
			mark(game, type, origin, robots);
		}
	}
}
